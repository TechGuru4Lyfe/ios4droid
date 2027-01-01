/* The data-protection step of a restore (after qemu-ios contrib/it-keybag, GPL-2.0), without Apple's SDK:
 * every libSystem call goes through a pointer dyld fills in (mkmacho.py). No 64-bit varargs, no struct stat. */
typedef unsigned u32; typedef unsigned long long u64;
#define IMP(r, n, a) __attribute__((section(".imp"), used)) r (*imp_##n) a = 0
IMP(void *, fopen, (const char *, const char *)); IMP(int, fprintf, (void *, const char *, ...)); IMP(int, fflush, (void *));
IMP(void *, dlopen, (const char *, int)); IMP(void *, dlsym, (void *, const char *));
IMP(int, open, (const char *, int, ...)); IMP(int, close, (int)); IMP(int, read, (int, void *, u32)); IMP(u32, sleep, (u32));
IMP(int, fork, (void)); IMP(int, execl, (const char *, const char *, ...)); IMP(int, waitpid, (int, int *, int));
IMP(void, sync, (void)); IMP(int, unmount, (const char *, int)); IMP(int, reboot, (int)); IMP(void, _exit, (int));
__attribute__((section(".imp"), used)) u32 *imp_mach_task_self_ = 0;
static void *con;
static void halt(const char *r) { imp_fprintf(con, "it_keybag: %s; halting\n", r); imp_fflush(con); imp_sync(); imp_reboot(0x408); for (;;) imp_sleep(1); }
static int there(const char *p) { int fd = imp_open(p, 0); if (fd < 0) return 0; imp_close(fd); return 1; }
__attribute__((used)) void entry(void) {
    con = imp_fopen("/dev/console", "w");
    void *iok = imp_dlopen("/System/Library/Frameworks/IOKit.framework/Versions/A/IOKit", 2);
    void *mkb = imp_dlopen("/System/Library/PrivateFrameworks/MobileKeyBag.framework/MobileKeyBag", 2);
    if (!iok || !mkb) halt("FAILED: frameworks");
    void *(*Matching)(const char *) = imp_dlsym(iok, "IOServiceMatching");
    u32 (*Get)(u32, void *) = imp_dlsym(iok, "IOServiceGetMatchingService");
    int (*Open)(u32, u32, u32, u32 *) = imp_dlsym(iok, "IOServiceOpen");
    int (*Scalar)(u32, u32, const u64 *, u32, u64 *, u32 *) = imp_dlsym(iok, "IOConnectCallScalarMethod");
    int (*Create)(void *, const char *) = imp_dlsym(mkb, "MKBKeyBagCreateSystem");
    if (!Matching || !Get || !Open || !Scalar || !Create) halt("FAILED: symbols");
    u32 svc = 0, conn = 0, n = 1; u64 fmt = 0;
    for (int i = 0; i < 120 && (!there("/dev/disk0s2") || !(svc = Get(0, Matching("AppleEffaceableStorage")))); i++) imp_sleep(1);
    if (!svc) halt("FAILED: no storage");
    int kr = Open(svc, *imp_mach_task_self_, 0, &conn), k3 = kr ? kr : Scalar(conn, 3, 0, 0, &fmt, &n);
    imp_fprintf(con, "it_keybag: open %x isFormatted %x -> %d\n", kr, k3, (int)fmt);
    if (!k3 && !fmt) { n = 0; imp_fprintf(con, "it_keybag: format %x\n", Scalar(conn, 4, 0, 0, 0, &n)); n = 1; k3 = Scalar(conn, 3, 0, 0, &fmt, &n); }
    if (k3 || !fmt) halt("FAILED: not formatted");
    int st = 0, pid = imp_fork();
    if (!pid) { imp_execl("/sbin/mount_hfs", "mount_hfs", "/dev/disk0s2", "/mnt2", (char *)0); imp__exit(127); }
    if (pid < 0 || imp_waitpid(pid, &st, 0) != pid || st) halt("FAILED: mount");
    int r = Create(0, "/mnt2"); char b[4]; int fd = imp_open("/mnt2/keybags/systembag.kb", 0), ok = !r && fd >= 0 && imp_read(fd, b, 4) == 4;
    if (fd >= 0) imp_close(fd);
    imp_fprintf(con, "it_keybag: MKBKeyBagCreateSystem -> %d\n", r); imp_sync(); imp_unmount("/mnt2", 0);
    halt(ok ? "effaceable formatted, system keybag created" : "FAILED: no system keybag");
}
