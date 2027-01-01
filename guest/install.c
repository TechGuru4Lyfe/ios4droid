/* Asks iOS's own installer for an app: install PATH.ipa | uninstall BUNDLE-ID. iOS4Droid puts it here and runs it as root. */
typedef unsigned u32; typedef const void *P;
#define IMP(r, n, a) __attribute__((section(".imp"), used)) r (*imp_##n) a = 0
IMP(void *, dlopen, (const char *, int)); IMP(void *, dlsym, (void *, const char *)); IMP(void, _exit, (int)); IMP(int, write, (int, P, u32)); IMP(u32, strlen, (const char *));
IMP(int, open, (const char *, int, ...)); IMP(int, close, (int)); IMP(int, unlink, (const char *)); IMP(int, strcmp, (const char *, const char *)); IMP(int, snprintf, (char *, u32, const char *, ...));
static P (*Str)(P, const char *, u32); static P (*Get)(P, P); static unsigned char (*CStr)(P, char *, int, u32); static P (*Desc)(P);
static void say(const char *s) { imp_write(1, s, imp_strlen(s)); }
static void show(P s) { char b[600]; if (s && CStr(s, b, sizeof b, 0x8000100)) { say(b); say("\n"); } }
static void step(P info, void *x) { if (!info) return; P e = Get(info, Str(0, "Error", 0x8000100)), s = Get(info, Str(0, "Status", 0x8000100)); if (e) { say("error "); show(Desc(e)); } else if (s) show(Desc(s)); }
__attribute__((used)) static void run(u32 *sp) {
    int argc = sp[0]; char **argv = (char **)(sp + 1); int r;
    void *cf = imp_dlopen("/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation", 2), *mi = imp_dlopen("/System/Library/PrivateFrameworks/MobileInstallation.framework/MobileInstallation", 2);
    if (argc != 3 || !cf || !mi) { say("cannot start\n"); imp__exit(2); }
    Str = imp_dlsym(cf, "CFStringCreateWithCString"); Get = imp_dlsym(cf, "CFDictionaryGetValue"); CStr = imp_dlsym(cf, "CFStringGetCString"); Desc = imp_dlsym(cf, "CFCopyDescription");
    P (*Make)(P, int, P, P) = imp_dlsym(cf, "CFDictionaryCreateMutable"); void (*Set)(P, P, P) = imp_dlsym(cf, "CFDictionarySetValue");
    int in = !imp_strcmp(argv[1], "install"); int (*Do)(P, P, void *, void *) = imp_dlsym(mi, in ? "MobileInstallationInstall" : "MobileInstallationUninstall");
    if (!Do) { say("no installer\n"); imp__exit(2); }
    P o = Make(0, 0, imp_dlsym(cf, "kCFTypeDictionaryKeyCallBacks"), imp_dlsym(cf, "kCFTypeDictionaryValueCallBacks"));
    Set(o, Str(0, "ApplicationType", 0x8000100), Str(0, "User", 0x8000100));
    if (in) { int f = imp_open("/var/mobile/tdmtanf", 0x201, 0644); if (f >= 0) imp_close(f); }     /* installd's own way past the signature, for this install only */
    r = Do(Str(0, argv[2], 0x8000100), o, step, 0);
    if (in) imp_unlink("/var/mobile/tdmtanf");
    char b[40]; imp_snprintf(b, sizeof b, "result %d\n", r); say(b);
    imp__exit(r ? 1 : 0);
}
__attribute__((naked, used)) void entry(void) { __asm__ volatile("mov r0, sp\n bic sp, sp, #7\n bl run\n"); }
