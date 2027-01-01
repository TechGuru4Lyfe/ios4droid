package com.techguru.ios4droid;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.*;
import android.net.*;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.system.Os;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class MainActivity extends Activity implements PhoneView.Keys, Link.Asker {
    private static final int PICK = 1, PICK_IPA = 2;
    private final Handler ui = new Handler(Looper.getMainLooper());
    /** The version shown, or running. */
    private Ios ios = Ios.V4;
    private File device, state, run;
    private FrameLayout root;
    private TextView status;
    private Button main, reset, remove;
    private ProgressBar bar;
    private PhoneView phone;
    private Process qemu;
    private Rfb rfb;
    private Qmp qmp;
    private Sound sound;
    private Link link;
    private Guest guest;
    private boolean working;
    private boolean front;
    private boolean busy, stopping, safe;
    private long started;
    private String report;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        run = new File(getCacheDir(), "run");
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF15110E);
        root.setOnApplyWindowInsetsListener((v, i) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets x = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(x.left, x.top, x.right, x.bottom);
            } else v.setPadding(i.getSystemWindowInsetLeft(), i.getSystemWindowInsetTop(), i.getSystemWindowInsetRight(), i.getSystemWindowInsetBottom());
            return i;
        });
        setContentView(root);
        delete(new File(getCacheDir(), "work"));
        String last = getPreferences(0).getString("ios", Ios.V4.name);
        for (Ios v : Ios.values()) if (v.name.equals(last)) ios = v;
        pick(ios);
        setup(null);
    }
    private void pick(Ios v) {
        ios = v;
        device = v.device(getFilesDir());
        state = v.state(getFilesDir());
        getPreferences(0).edit().putString("ios", v.name).apply();
    }

    static void delete(File f) {
        File[] l = f.listFiles();
        if (l != null && !Files.isSymbolicLink(f.toPath())) for (File x : l) delete(x);
        f.delete();
    }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private boolean ready() { return ios.ready(getFilesDir()); }
    private Button button(int text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }
    private void ask(int text, int yes, Runnable r) {
        new AlertDialog.Builder(this).setMessage(getString(text, ios.name)).setPositiveButton(yes, (d, w) -> r.run()).setNegativeButton(R.string.cancel, null).show();
    }

    // ---- setup

    private void setup(String message) {
        phone = null;
        root.removeAllViews();
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(28), dp(28), dp(28), dp(28));
        TextView t = new TextView(this);
        t.setText(R.string.app_name);
        t.setTextSize(32);
        t.setTextColor(0xFFE8B48C);
        t.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        c.addView(t);
        for (int k = 0; k < Ios.values().length; k += 2) {        // two in a row
            LinearLayout both = new LinearLayout(this);
            both.setPadding(0, dp(k == 0 ? 18 : 12), 0, 0);
            for (int m = k; m < k + 2; m++) {
                LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, -2, 1);
                l.setMargins(m == k ? 0 : dp(6), 0, m == k ? dp(6) : 0, 0);
                both.addView(m < Ios.values().length ? version(Ios.values()[m]) : new View(this), l);
            }
            c.addView(both, new LinearLayout.LayoutParams(-1, -2));
        }
        status = new TextView(this);
        status.setTextColor(0xFFD8CFC7);
        status.setTextSize(15);
        status.setPadding(0, dp(18), 0, dp(18));
        status.setText(message != null ? message : ready() ? getString(R.string.ready, ios.name) + (ios != Ios.V4 && !state.exists() ? "\n\n" + getString(ios == Ios.V7 ? R.string.first7 : R.string.first5, ios.name) : "")
            : getString(new int[] { R.string.intro, R.string.intro5, R.string.intro6, R.string.intro7 }[ios.ordinal()]) + "\n\n" + getString(R.string.needs, ios.name, ios.build, ios.mb / 1000f));
        c.addView(status, new LinearLayout.LayoutParams(-1, -2));
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setVisibility(View.GONE);
        c.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        main = button(ready() ? R.string.start : R.string.choose, v -> { safe = false; if (ready()) start(); else choose(); });
        c.addView(main, new LinearLayout.LayoutParams(-1, dp(56)));
        if (report != null) {
            c.addView(button(R.string.report, v -> report()), new LinearLayout.LayoutParams(-1, dp(56)));
            c.addView(button(R.string.safe, v -> { safe = true; start(); }), new LinearLayout.LayoutParams(-1, dp(56)));
        }
        if (ready()) {
            reset = button(R.string.reset, v -> ask(R.string.reset_ask, R.string.reset, () -> { delete(state); setup(null); }));
            remove = button(R.string.remove, v -> ask(R.string.remove_ask, R.string.remove, () -> { delete(state); delete(device); setup(null); }));
            c.addView(reset, new LinearLayout.LayoutParams(-1, dp(56)));
            c.addView(remove, new LinearLayout.LayoutParams(-1, dp(56)));
        }
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.addView(c);
        root.addView(s);
    }

    /** One of the tiles that say which iOS the buttons below are about. */
    private View version(Ios v) {
        boolean on = v == ios;
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(14), dp(12), dp(14), dp(12));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(dp(12));
        g.setColor(on ? 0xFF3A2A20 : 0xFF1E1915);
        g.setStroke(dp(on ? 2 : 1), on ? 0xFFE8B48C : 0xFF4A4038);
        t.setBackground(g);
        TextView name = new TextView(this), sub = new TextView(this);
        name.setText(getString(R.string.version, v.name));
        name.setTextSize(20);
        name.setTextColor(on ? 0xFFF6E3D4 : 0xFFB8ACA2);
        sub.setText(v.ready(getFilesDir()) ? R.string.version_ready : R.string.version_none);
        sub.setTextSize(13);
        sub.setTextColor(0xFFA89A8E);
        t.addView(name);
        t.addView(sub);
        t.setSelected(on);
        t.setClickable(true);
        t.setFocusable(true);
        t.setContentDescription(name.getText() + ", " + sub.getText());
        t.setOnClickListener(x -> { if (!busy && v != ios) { report = null; pick(v); setup(null); } });
        return t;
    }

    private void choose() {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK);
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request == PICK_IPA && result == RESULT_OK && data != null && data.getData() != null) { ipa(data.getData()); return; }
        if (request == PICK && result == RESULT_OK && data != null && data.getData() != null && !busy) prepare(data.getData());
    }

    private void working() {
        main.setEnabled(false);
        bar.setVisibility(View.VISIBLE);
        bar.setIndeterminate(true);
        status.setText(R.string.copying);
    }
    private void prepare(Uri ipsw) {
        if (getFilesDir().getUsableSpace() < (long) ios.mb << 20) { status.setText(getString(R.string.space, ios.mb / 1000f)); return; }
        busy = true;
        working();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(() -> {
            File work = new File(getCacheDir(), "work");
            String error = null;
            boolean mine = false;
            try {
                work.mkdirs();
                File copy = new File(work, "fw.ipsw");
                try (InputStream in = getContentResolver().openInputStream(ipsw)) {
                    if (in == null) throw new IOException("cannot open it");
                    Files.copy(in, copy.toPath());
                }
                Ios v = Builder.which(copy);
                if (v == null) throw new Builder.BadIpsw("iPhone3,1 8A293, 9A334, 10A403, 11A465");
                if (v != ios) {                                // the other version's file: that one, then
                    if (v.ready(getFilesDir())) throw new Builder.BadIpsw("iOS " + v.name);
                    java.util.concurrent.CountDownLatch l = new java.util.concurrent.CountDownLatch(1);
                    ui.post(() -> { pick(v); if (!isDestroyed()) { setup(null); working(); } l.countDown(); });
                    l.await();
                }
                mine = true;
                delete(device);
                try (InputStream recipe = getAssets().open(v.recipe)) {
                    Builder.build(copy, v, recipe, device, work, n -> ui.post(() -> {
                        bar.setIndeterminate(false);
                        bar.setProgress(n);
                        status.setText(getString(R.string.preparing, n, v.name));
                    }));
                }
                delete(state);
            } catch (Builder.BadIpsw | java.util.zip.ZipException e) {
                error = getString(R.string.bad, ios.name, ios.build, String.valueOf(e.getMessage()));
            } catch (IOException | InterruptedException | RuntimeException | OutOfMemoryError e) {
                error = getString(R.string.failed, String.valueOf(e.getMessage()));
            }
            delete(work);
            if (error != null && mine) delete(device);
            String m = error;
            ui.post(() -> { busy = false; getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); if (!isDestroyed()) setup(m); });
        }, "prepare").start();
    }

    // ---- running

    /** Android has no resolv.conf; the emulator's network reads this one. */
    private void dns(File f) throws IOException {
        StringBuilder s = new StringBuilder();
        ConnectivityManager c = getSystemService(ConnectivityManager.class);
        LinkProperties l = c.getLinkProperties(c.getActiveNetwork());
        if (l != null) for (InetAddress a : l.getDnsServers()) if (a instanceof Inet4Address) s.append("nameserver ").append(a.getHostAddress()).append('\n');
        if (s.length() == 0) s.append("nameserver 1.1.1.1\n");
        Files.write(f.toPath(), s.toString().getBytes(StandardCharsets.US_ASCII));
    }

    private void start() {
        if (qemu != null) return;
        stopping = false;
        report = null;
        started = System.currentTimeMillis();
        delete(run);
        run.mkdirs();
        String vnc = run + "/v", ctl = run + "/q", d = device.getPath();
        try {
            File ov = new File(state, "ov"), nor = new File(state, "nor.bin"), maps = new File(run, "keymaps"), pipe = new File(run, "snd");
            ov.mkdirs();
            if (!nor.exists()) Files.copy(new File(device, "nor.bin").toPath(), nor.toPath());
            maps.mkdirs();
            try (InputStream in = getAssets().open("keymaps/en-us")) { Files.copy(in, new File(maps, "en-us").toPath()); }
            boolean hand = false;
            try { hand = Builder.agent(device, ios, asset("guest/agent")); } catch (IOException | java.security.GeneralSecurityException e) { /* without apps and jailbreak */ }
            dns(new File(run, "resolv.conf"));
            String audio = "driver=none";
            boolean linked = false;
            if (!safe) try { Link.prepare(run); if (ios == Ios.V4) Builder.locationServer(device); linked = true; } catch (android.system.ErrnoException | IOException e) { /* without the phone's hardware */ }
            Intent battery = Link.battery(this);
            String power = ",battery-level=" + Link.level(battery) + ",usb-brick=on,usb-charger=on,usb-cable=" + (Link.plugged(battery) ? "on" : "off");
            if (!safe) try { Os.mkfifo(pipe.getPath(), 0600); audio = "driver=wav,path=" + pipe; } catch (android.system.ErrnoException e) { /* silent */ }
            java.util.List<String> args = new java.util.ArrayList<>();
            java.util.Collections.addAll(args, getApplicationInfo().nativeLibraryDir + "/libqemu_ios4.so", "-L", run.getPath(),
                "-accel", safe ? "tcg,thread=single,tb-size=256" : "tcg,tb-size=256",
                "-M", "iPhone-4,kboot=" + d + "/kboot.bin,nor-rw=" + nor + ",nand=" + d + "/nand,nand-overlay=" + ov + ",die-id=0xf2463b86:0x5ae52661" + power + (safe ? ",wifi=off" : ",baseband=on" + (linked ? ",camera=on" : "")));
            if (!safe) java.util.Collections.addAll(args, "-global", "ios-baseband.imei=000000001384098", "-global", "ios-baseband.nitz=on",
                "-global", "ios-baseband.mcc-mnc=" + ios.mccMnc, "-global", "ios-baseband.imsi=" + ios.imsi,     // a network in a country, or iOS calls its data roaming
                "-netdev", "user,id=wifi0,lan=off" + (linked ? ",guestfwd=tcp:10.0.2.100:8080-unix-connect:" + run + "/loc" : ""),
                "-netdev", "user,id=cell0,lan=off" + (linked ? ",guestfwd=tcp:10.0.2.100:8080-unix-connect:" + run + "/loc" : ""));
            if (ios == Ios.V7) java.util.Collections.addAll(args, "-global", "driver=ipodtouch.multitouch,property=edge-paths,value=on");     // Control Center
            java.util.Collections.addAll(args,
                "-display", "none", "-audio", audio, "-monitor", "none", "-qmp", "unix:" + ctl + ",server=on,wait=off", "-vnc", "unix:" + vnc,
                "-serial", "file:" + run + "/serial.log", "-no-reboot");
            ProcessBuilder pb = new ProcessBuilder(args);
            pb.environment().put("QEMU_RESOLV_CONF", run + "/resolv.conf");
            if (linked) {
                pb.environment().put("IOS_BRIDGE_EVENTS", run + "/ev");
                pb.environment().put("IOS_BRIDGE_MIC", run + "/mic");
                pb.environment().put("IOS_BRIDGE_CAMERA", run + "/cam");
                pb.environment().put("IT_WIFI_SSID", Link.ssid(this));
            }
            pb.environment().put("IOS_BRIDGE_SPOOL", run + "/spool");
            pb.environment().put("TMPDIR", run.getPath());
            pb.environment().put("HOME", run.getPath());
            pb.directory(run);
            pb.redirectErrorStream(true).redirectOutput(new File(run, "qemu.log"));
            if (!audio.equals("driver=none")) (sound = new Sound(pipe)).start();
            qemu = pb.start();
            qmp = new Qmp(ctl, qemu);
            guest = hand ? new Guest(qmp, new File(run, "spool")) : null;
            if (linked) {
                (link = new Link(this, run, qmp, this)).start();
                Link l = link;
                ui.postDelayed(() -> { if (link == l && front) l.active(true); }, 3000);
                if (!Link.may(this, android.Manifest.permission.ACCESS_COARSE_LOCATION) && !getPreferences(0).getBoolean("asked", false)) {
                    getPreferences(0).edit().putBoolean("asked", true).apply();
                    requestPermissions(new String[] { android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION }, 1);
                }
            }
        } catch (IOException e) {
            setup(getString(R.string.ended, e.getMessage()));
            return;
        }
        Process p = qemu;
        Rfb r = rfb = new Rfb();
        root.removeAllViews();
        PhoneView v = phone = new PhoneView(this, this);
        root.addView(v, new FrameLayout.LayoutParams(-1, -1));
        v.note(getString(R.string.booting));
        ui.postDelayed(() -> v.note(null), 25000);
        new Thread(() -> r.run(vnc, p, new Rfb.Listener() {
            public void frame(Bitmap b) { v.show(b); }
            public void closed() { ui.post(() -> ended(p)); }
        }), "screen").start();
    }

    @Override public void key(int k, boolean down) {
        Qmp q = qmp;
        if (q == null) return;
        if (k == PhoneView.HOME) q.set("button-home", down);
        else if (k == PhoneView.POWER) q.set("button-hold", down);
        else q.volume(k == PhoneView.UP, down);
    }
    @Override public void mute(boolean silent) { if (qmp != null) qmp.set("ring-switch", silent); }
    @Override public void finger(String type, int slot, float x, float y) { if (qmp != null) qmp.finger(type, slot, x, y); }

    /** The phone's own volume keys turn iOS's volume. */
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (qemu != null && (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (e.getRepeatCount() == 0) key(k == KeyEvent.KEYCODE_VOLUME_UP ? PhoneView.UP : PhoneView.DOWN, e.getAction() == KeyEvent.ACTION_DOWN);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private static String tail(File f, int max) {
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            byte[] b = new byte[(int) Math.min(max, r.length())];
            r.seek(r.length() - b.length);
            r.readFully(b);
            return new String(b, StandardCharsets.ISO_8859_1).replace("\r", "").trim();
        } catch (IOException e) { return ""; }
    }

    private void stop() {
        Process p = qemu;
        if (p == null) return;
        stopping = true;
        qmp.run("quit");                                   // saves the storage first
        ui.postDelayed(p::destroyForcibly, 4000);
    }
    /** What the system wrote about this app's own processes: a crash's signal and stack are in it. */
    private static String crash() {
        try {
            Process l = new ProcessBuilder("/system/bin/logcat", "-d", "-v", "time", "-b", "main,crash,system", "-t", "1500").redirectErrorStream(true).start();
            StringBuilder o = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(l.getInputStream(), StandardCharsets.UTF_8))) {
                for (String x; (x = r.readLine()) != null; )
                    if (x.contains("DEBUG") || x.contains("libc") || x.contains("crash_dump") || x.contains("scudo") || x.contains("fdsan") || x.contains("avc:") || x.contains("qemu")) o.append(x).append('\n');
            }
            return o.length() > 14000 ? o.substring(o.length() - 14000) : o.toString();
        } catch (IOException e) { return "logcat: " + e.getMessage(); }
    }
    private void ended(Process p) {
        if (qemu != p) return;
        long ran = (System.currentTimeMillis() - started) / 1000;
        boolean mine = stopping, calm = safe;
        qemu = null;
        if (link != null) link.close();
        link = null;
        guest = null;
        if (qmp != null) qmp.close();
        if (sound != null) sound.done = true;
        qmp = null; rfb = null; sound = null;
        new Thread(() -> {
            String how;
            try {
                if (p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) { int x = p.exitValue(); how = x > 128 ? "signal " + (x - 128) : "exit " + x; }
                else { how = "still running, screen connection lost"; p.destroyForcibly(); }
                Thread.sleep(1500);                            // the crash report takes a moment
            } catch (InterruptedException e) { how = "?"; }
            String q = tail(new File(run, "qemu.log"), 3000), iOS = tail(new File(run, "serial.log"), 3500);
            boolean fine = mine || q.contains("NAND synced");     // stopped here, or iOS powered itself off
            String h = how, t = fine ? null : "iOS4Droid 0.5.0, iOS " + ios.name + (calm ? " (safe)" : "") + "\n" + Build.MODEL + ", Android " + Build.VERSION.RELEASE + ", " + Build.DISPLAY
                + "\n" + how + " after " + ran + " s\n\n== emulator\n" + q + "\n\n== system\n" + crash() + "\n\n== iOS\n" + iOS;
            ui.post(() -> { if (isDestroyed()) return; report = t; setup(fine ? null : getString(R.string.ended, h + ", " + ran + " s")); });
        }, "ended").start();
    }
    private void report() {
        TextView t = new TextView(this);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextSize(9);
        t.setTextIsSelectable(true);
        t.setPadding(dp(12), dp(12), dp(12), dp(12));
        t.setText(report);
        ScrollView s = new ScrollView(this);
        s.addView(t);
        new AlertDialog.Builder(this).setView(s).setNegativeButton(R.string.back, null).setPositiveButton(R.string.copy, (d, w) ->
            getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("iOS4Droid", report))).show();
    }

    @Override public void onBackPressed() {
        if (qemu == null) { super.onBackPressed(); return; }
        if (working) return;
        new AlertDialog.Builder(this).setItems(new String[] { getString(R.string.back), getString(R.string.ipa), getString(R.string.jailbreak), getString(R.string.log), getString(R.string.stop) }, (d, w) -> {
            if (w == 1) { if (guest == null) tell(R.string.no_hand); else startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_IPA); }
            else if (w == 2) { if (guest == null) tell(R.string.no_hand); else ask(R.string.jailbreak_ask, R.string.jailbreak_yes, this::jailbreak); }
            else if (w == 3) {
                TextView t = new TextView(this);
                t.setTypeface(Typeface.MONOSPACE);
                t.setTextSize(9);
                t.setTextIsSelectable(true);
                t.setPadding(dp(12), dp(12), dp(12), dp(12));
                t.setText(tail(new File(run, "qemu.log"), 1500) + "\n\n" + tail(new File(run, "serial.log"), 8000));
                ScrollView s = new ScrollView(this);
                s.addView(t);
                new AlertDialog.Builder(this).setView(s).setPositiveButton(R.string.back, null).show();
            } else if (w == 4) stop();
        }).show();
    }
    // Out of sight the device pauses (which also writes its storage out); back, it goes on.
    @Override protected void onStop() { super.onStop(); front = false; if (guest != null) guest.paused = true; if (link != null) link.active(false); if (qmp != null) qmp.run("stop"); }
    @Override protected void onStart() { super.onStart(); front = true; if (qmp != null) qmp.run("cont"); if (guest != null) guest.paused = false; if (link != null) link.active(true); }

    // ---- apps and the jailbreak (Guest)
    private interface Work { String run(Guest g, Guest.Progress p) throws IOException; }
    private byte[] asset(String name) throws IOException {
        try (InputStream in = getAssets().open(name)) { ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[8192]; for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n); return o.toByteArray(); }
    }
    private void tell(int text) { tell(getString(text)); }
    private void tell(String text) { if (!isDestroyed()) new AlertDialog.Builder(this).setMessage(text).setPositiveButton(R.string.ok, null).show(); }
    private void work(int title, Work w) {
        Guest g = guest;
        if (g == null || working) return;
        working = true;
        LinearLayout c = new LinearLayout(this);
        c.setPadding(dp(24), dp(20), dp(24), dp(20));
        ProgressBar b = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        b.setIndeterminate(true);
        c.addView(b, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog d = new AlertDialog.Builder(this).setTitle(title).setView(c).setCancelable(false).show();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(() -> {
            String say;
            try { g.wait(180); say = w.run(g, n -> ui.post(() -> { b.setIndeterminate(false); b.setProgress(n); })); }
            catch (Ipa.Bad e) { say = getString(e.p == Ipa.Problem.ENCRYPTED ? R.string.ipa_encrypted : e.p == Ipa.Problem.ARCH ? R.string.ipa_arch : e.p == Ipa.Problem.NEWER ? R.string.ipa_newer : R.string.ipa_bad, e.detail, ios.name); }
            catch (Guest.Refused e) { say = getString(R.string.ipa_refused, e.getMessage()); }
            catch (IOException | RuntimeException e) { say = getString(R.string.work_failed, String.valueOf(e.getMessage())); }
            String m = say;
            ui.post(() -> { working = false; getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); if (!isDestroyed()) { d.dismiss(); tell(m); } });
        }, "work").start();
    }
    private void ipa(Uri u) {
        work(R.string.ipa, (g, p) -> {
            File f = new File(getCacheDir(), "app.ipa");
            try {
                try (InputStream in = getContentResolver().openInputStream(u)) { if (in == null) throw new IOException("cannot open it"); Files.copy(in, f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
                Ipa a = Ipa.check(f, ios);
                g.install(f, asset("guest/install"), p);
                return getString(R.string.ipa_done, a.name);
            } finally { f.delete(); }
        });
    }
    private void jailbreak() {
        work(R.string.jailbreak, (g, p) -> {
            if (g.jailbroken()) return getString(R.string.jailbreak_already);
            new File(getFilesDir(), "Cydia.tar").delete();             // what 0.4.0 used
            File f = new File(getFilesDir(), "Cydia.tar.gz");
            if (!Guest.is(f, Guest.CYDIA_SHA256)) {
                File t = new File(getCacheDir(), "Cydia.part");
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(Guest.CYDIA).openConnection();
                c.setConnectTimeout(20000);
                c.setReadTimeout(30000);
                try {
                    if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
                    long all = Math.max(1, c.getContentLengthLong()), have = 0;
                    try (InputStream in = c.getInputStream(); OutputStream o = new FileOutputStream(t)) {
                        byte[] b = new byte[1 << 16];
                        for (int n; (n = in.read(b)) > 0; ) { o.write(b, 0, n); if ((have += n) > 64 << 20) throw new IOException("size"); p.at((int) Math.min(30, 30 * have / all)); }
                    }
                    if (!Guest.is(t, Guest.CYDIA_SHA256)) throw new IOException("checksum");
                    Files.move(t.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } finally { c.disconnect(); t.delete(); }
            }
            g.jailbreak(f, n -> p.at(30 + n * 70 / 100));
            return getString(R.string.jailbreak_done);
        });
    }

    // ---- the phone's hardware (Link)
    private final java.util.Set<String> refused = new java.util.HashSet<>();
    @Override public void ask(String permission) { if (!refused.contains(permission)) requestPermissions(new String[] { permission }, 2); }
    @Override public void network() { if (qemu != null) try { dns(new File(run, "resolv.conf")); } catch (IOException e) { /* the old one stands */ } }
    @Override public void onRequestPermissionsResult(int code, String[] asked, int[] given) {
        for (int i = 0; i < asked.length; i++) if (i < given.length && given[i] != android.content.pm.PackageManager.PERMISSION_GRANTED) refused.add(asked[i]);
        if (link != null) link.allowed();
    }
    @Override protected void onDestroy() {
        Process p = qemu;
        if (link != null) link.close();
        if (p != null) { qmp.run("quit"); new Thread(() -> { try { Thread.sleep(1500); } catch (InterruptedException e) { /* now */ } p.destroyForcibly(); }).start(); }
        super.onDestroy();
    }
}
