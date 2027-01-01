/* A test app of our own: a colored window with a label that counts touches. */
typedef unsigned u32; typedef void *id;
#define IMP(r, n, a) __attribute__((section(".imp"), used)) r (*imp_##n) a = 0
IMP(void *, dlopen, (const char *, int)); IMP(void *, dlsym, (void *, const char *)); IMP(void, _exit, (int)); IMP(int, snprintf, (char *, u32, const char *, ...)); IMP(void *, getenv, (const char *)); IMP(void *, fopen, (const char *, const char *)); IMP(int, fprintf, (void *, const char *, ...)); IMP(int, fclose, (void *));
typedef struct { float x, y, w, h; } Rect;
static id (*cls)(const char *); static id (*sel)(const char *); static id (*msg)(id, id, ...); static id win, label; static int n;
#define S(s) msg(cls("NSString"), sel("stringWithUTF8String:"), s)
static void text(void) { char b[200]; imp_snprintf(b, sizeof b, "iOS4Droid test app\ntaps: %d", n); msg(label, sel("setText:"), S(b)); }
static void tapped(id self, id s, id a) { n++; text(); void *f = imp_fopen("/dev/null", "w"); if (f) imp_fclose(f); }
static signed char did(id self, id s, id app, id opt) {
    id bt; union { float f; u32 u; } q; Rect r = {0, 20, 320, 460};
    win = ((id (*)(id, id, Rect))msg)(msg(cls("UIWindow"), sel("alloc")), sel("initWithFrame:"), (Rect){0, 0, 320, 480});
    msg(win, sel("setBackgroundColor:"), msg(cls("UIColor"), sel("orangeColor")));
    label = ((id (*)(id, id, Rect))msg)(msg(cls("UILabel"), sel("alloc")), sel("initWithFrame:"), (Rect){20, 100, 280, 120});
    msg(label, sel("setNumberOfLines:"), 0); text(); msg(win, sel("addSubview:"), label);
    bt = msg(cls("UIButton"), sel("buttonWithType:"), 1); ((id (*)(id, id, Rect))msg)(bt, sel("setFrame:"), (Rect){60, 300, 200, 60});
    msg(bt, sel("setTitle:forState:"), S("Dokun"), 0); msg(bt, sel("addTarget:action:forControlEvents:"), self, sel("tapped:"), 64); msg(win, sel("addSubview:"), bt);
    msg(win, sel("makeKeyAndVisible")); return 1;
}
__attribute__((used)) static void run(u32 *sp) {
    void *o = imp_dlopen("/usr/lib/libobjc.A.dylib", 2), *u = imp_dlopen("/System/Library/Frameworks/UIKit.framework/UIKit", 2);
    cls = imp_dlsym(o, "objc_getClass"); sel = imp_dlsym(o, "sel_registerName"); msg = imp_dlsym(o, "objc_msgSend");
    id (*Pair)(id, const char *, u32) = imp_dlsym(o, "objc_allocateClassPair"); void (*Reg)(id) = imp_dlsym(o, "objc_registerClassPair"); int (*Add)(id, id, void *, const char *) = imp_dlsym(o, "class_addMethod");
    id c = Pair(cls("NSObject"), "TestDelegate", 0); Add(c, sel("application:didFinishLaunchingWithOptions:"), did, "c@:@@"); Add(c, sel("tapped:"), tapped, "v@:@"); Reg(c);
    int (*Main)(int, char **, id, id) = imp_dlsym(u, "UIApplicationMain"); msg(msg(cls("NSAutoreleasePool"), sel("alloc")), sel("init"));
    imp__exit(Main(sp[0], (char **)(sp + 1), 0, S("TestDelegate")));
}
__attribute__((naked, used)) void entry(void) { __asm__ volatile("mov r0, sp\n bic sp, sp, #7\n bl run\n"); }
