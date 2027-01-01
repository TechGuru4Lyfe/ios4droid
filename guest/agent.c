/* iOS4Droid's hand inside iOS: runs as root in the place of CrashHousekeeping and takes orders from the emulator alone
 * (qemu-ios's agent channel, a coprocessor instruction; no socket). Same wire as contrib/it-agent, GPL-2.0.
 *   ping | files (records: type, mode, uid, gid, path length, data length; path; data) | spawn (NUL-separated argv)
 *   get OFFSET LENGTH PATH | sync */
typedef unsigned u32; typedef unsigned long long u64; typedef long long i64; typedef unsigned char u8; typedef unsigned short u16;
#define IMP(r, n, a) __attribute__((section(".imp"), used)) r (*imp_##n) a = 0
IMP(int, open, (const char *, int, ...)); IMP(int, close, (int)); IMP(int, read, (int, void *, u32)); IMP(int, write, (int, const void *, u32));
IMP(int, usleep, (u32)); IMP(void, sync, (void)); IMP(int *, __error, (void)); IMP(void *, malloc, (u32)); IMP(int, unlink, (const char *));
IMP(int, rmdir, (const char *)); IMP(int, mkdir, (const char *, int)); IMP(int, chmod, (const char *, int)); IMP(int, lchown, (const char *, int, int)); IMP(int, symlink, (const char *, const char *));
IMP(int, rename, (const char *, const char *)); IMP(int, pipe, (int *)); IMP(int, fork, (void)); IMP(int, execve, (const char *, char **, char **)); IMP(int, dup2, (int, int));
IMP(int, waitpid, (int, int *, int)); IMP(void, _exit, (int)); IMP(int, strcmp, (const char *, const char *)); IMP(u32, strtoul, (const char *, char **, int));
IMP(void *, memcpy, (void *, const void *, u32)); IMP(int, setsid, (void)); IMP(int, fcntl, (int, int, ...)); IMP(int, snprintf, (char *, u32, const char *, ...)); IMP(int, kill, (int, int));
typedef struct __attribute__((packed)) { u32 call; u32 buffer, offset, length; u64 token; u8 pad[12]; i64 retval, error; } Call;
typedef char call_is_52[sizeof(Call) == 52 ? 1 : -1];
#define MAXREQ (256 * 1024)
#define MAXOUT (1024 * 1024)
static u64 token; static u8 *in, *out; static u32 outn; static int parent_left;
static i64 qc(u32 op, void *b, u32 off, u32 len) {
    static Call q; q.call = op; q.buffer = (u32)b; q.offset = off; q.length = len; q.token = token; for (int i = 0; i < 12; i++) q.pad[i] = 0;
    /* the host reads and writes guest memory only where it is mapped in */
    if (b) for (u32 i = 0; i < len; i += 2048) { volatile u8 *p = (u8 *)b + i; *p = *p; }
    q.retval = q.error = -1;
    __asm__ volatile("mcr p15, 3, %0, c15, c15, 0" : : "r"(&q) : "memory");
    return *(volatile i64 *)&q.retval;
}
static int err(int r) { return r < 0 ? -*imp___error() : 0; }
/* each directory above a path, as root's 0755 */
static void parents(char *p) { for (char *s = p + 1; *s; s++) if (*s == '/') { *s = 0; imp_mkdir(p, 0755); *s = '/'; } }
static u32 u16at(const u8 *b) { return b[0] | b[1] << 8; }
static u32 u32at(const u8 *b) { return u16at(b) | u16at(b + 2) << 16; }
static int files(const u8 *b, u32 n) {
    static char path[1100], to[1100];
    while (n) {
        if (n < 14) return -22;
        u32 type = b[0], mode = u16at(b + 2), uid = u16at(b + 4), gid = u16at(b + 6), pl = u16at(b + 8), dl = u32at(b + 10); int r = 0;
        if (pl == 0 || pl > 1024 || pl + 14 > n || dl > n - 14 - pl || b[14] != '/') return -22;
        imp_memcpy(path, b + 14, pl); path[pl] = 0;
        const u8 *d = b + 14 + pl; b = d + dl; n -= 14 + pl + dl;
        switch (type) {
        /* what is there already, directory or link, stays as it is */
        case 'd': parents(path); r = imp_mkdir(path, mode); if (r < 0 && *imp___error() == 17) { r = 0; break; } if (!r) { r = imp_lchown(path, uid, gid); if (!r) r = imp_chmod(path, mode); } break;
        case 'l': if (dl > 1024) return -22; parents(path); imp_memcpy(to, d, dl); to[dl] = 0; r = imp_symlink(to, path); if (r < 0 && *imp___error() == 17) { r = 0; break; } if (!r) r = imp_lchown(path, uid, gid); break;
        case 'f': case 'a': {        /* a new file, or more of it */
            if (type == 'f') { parents(path); imp_unlink(path); }
            int fd = imp_open(path, type == 'f' ? 0xe01 : 0x9, 0600); if (fd < 0) return err(fd);
            for (u32 at = 0; at < dl;) { int k = imp_write(fd, d + at, dl - at); if (k <= 0) { r = err(-1); imp_close(fd); return r ? r : -5; } at += k; }
            imp_close(fd); r = imp_lchown(path, uid, gid); if (!r) r = imp_chmod(path, mode); break; }
        case 'x': r = imp_unlink(path); if (r < 0) r = imp_rmdir(path); if (r < 0 && *imp___error() == 2) r = 0; break;
        case 'm': if (dl > 1024) return -22; imp_memcpy(to, d, dl); to[dl] = 0; parents(to); r = imp_rename(path, to); break;
        default: return -22;
        }
        if (r < 0) { r = err(r); int k = imp_snprintf((char *)out, 1200, "%c %s", type, path); outn = k; return r; }
    }
    return 0;
}
static char *envp[] = { "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin", "HOME=/var/root", "USER=root", 0 };
/* spawn SECONDS: the child's output and exit status; longer than that and it is killed */
static int spawn(const u8 *b, u32 n, u32 secs) {
    static char *argv[64]; int a = 0, p[2], st = 0;
    for (u32 i = 0; i < n && a < 63;) { argv[a++] = (char *)b + i; while (i < n && b[i]) i++; i++; }
    argv[a] = 0;
    if (!a || argv[0][0] != '/' || b[n - 1]) return -22;
    if (imp_pipe(p) < 0) return err(-1);
    int pid = imp_fork();
    if (!pid) { imp_setsid(); int z = imp_open("/dev/null", 0); imp_dup2(z, 0); imp_dup2(p[1], 1); imp_dup2(p[1], 2); for (int i = 3; i < 64; i++) imp_close(i); imp_execve(argv[0], argv, envp); imp__exit(127); }
    imp_close(p[1]); if (pid < 0) { imp_close(p[0]); return err(-1); }
    imp_fcntl(p[0], 4, 4);           /* F_SETFL O_NONBLOCK */
    for (u32 t = 0, gone = 0;;) {
        int k = outn < MAXOUT ? imp_read(p[0], out + outn, MAXOUT - outn) : imp_read(p[0], in, 4096);
        if (k > 0) { if (outn < MAXOUT) outn += k; continue; }
        if (gone) break;
        if (imp_waitpid(pid, &st, 1) == pid) { gone = 1; continue; }
        if (t++ > secs * 50) { imp_kill(-pid, 9); imp_waitpid(pid, &st, 0); st = 9; break; }
        if (t % 50 == 0) qc(0x161, 0, 0, 0);         /* still here */
        imp_usleep(20000);
    }
    imp_close(p[0]);
    return st & 127 ? 128 + (st & 127) : st >> 8 & 255;
}
static int get(char *a) {
    char *e; u32 off = imp_strtoul(a, &e, 10), len = imp_strtoul(e, &e, 10); if (*e++ != ' ' || len > MAXOUT) return -22;
    int fd = imp_open(e, 0); if (fd < 0) return err(fd);
    for (u32 skip = 0; skip < off;) { u32 w = off - skip > 65536 ? 65536 : off - skip; int k = imp_read(fd, out, w); if (k <= 0) break; skip += k; }
    while (outn < len) { int k = imp_read(fd, out + outn, len - outn); if (k <= 0) break; outn += k; }
    imp_close(fd); return 0;
}
static char *word(char **p) { char *s = *p; while (**p && **p != ' ') ++*p; if (**p) *(*p)++ = 0; return s; }
__attribute__((used)) void entry(void) {
    in = imp_malloc(MAXREQ + 1); out = imp_malloc(MAXOUT);
    for (int i = 0; i < MAXREQ; i += 4096) in[i] = 0;
    for (int i = 0; i < MAXOUT; i += 4096) out[i] = 0;
    for (u32 quiet = 0, ticks = 0, up = 0;; ticks++) {
        if (!up) { i64 t = qc(0x160, 0, 1, 0); if (t > 0) token = t, up = 1; else { imp_usleep(500000); continue; } }   /* 1: this boot's channel is this process's alone */
        i64 n = qc(0x161, 0, 0, 0);
        if (n < 0) { up = 0; continue; }
        if (n == 0) { if (ticks % 64 == 0 && quiet > 200) imp_sync(); if (quiet < 300) quiet++; imp_usleep(quiet < 200 ? 10000 : 200000); continue; }
        quiet = 0;
        u32 have = 0; int st = -22; outn = 0;
        while (have < n && n <= MAXREQ) { u32 w = n - have > 1024 ? 1024 : n - have; i64 k = qc(0x162, in + have, have, w); if (k <= 0) break; have += k; }
        if (have == n) {
            in[have] = 0; u32 h = 0; while (h < have && in[h] != '\n') h++; in[h] = 0;
            char *p = (char *)in; word(&p); char *op = word(&p); u8 *body = in + h + 1; u32 bn = h < have ? have - h - 1 : 0;
            if (!imp_strcmp(op, "ping")) { outn = imp_snprintf((char *)out, 64, "ios4droid 1\n"); st = 0; }
            else if (!imp_strcmp(op, "files")) st = files(body, bn);
            else if (!imp_strcmp(op, "spawn")) st = spawn(body, bn, imp_strtoul(p, 0, 10));
            else if (!imp_strcmp(op, "get")) st = get(p);
            else if (!imp_strcmp(op, "sync")) { imp_sync(); st = 0; }
            else st = -78;
        }
        u32 at = 0; while (at < outn) { u32 w = outn - at > 1024 ? 1024 : outn - at; if (qc(0x163, out + at, at, w) < 0) break; at += w; }
        qc(0x164, 0, st, 0);
    }
}
