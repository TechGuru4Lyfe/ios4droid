package com.techguru.ios4droid;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Base64;

/** Files and commands inside the running iOS, through the app's agent there (guest/agent.c). Not on the UI thread. */
final class Guest {
    interface Progress { void at(int percent); }
    static final class Refused extends IOException { Refused(String m) { super(m); } }

    private static final int BATCH = 150000;
    private final Qmp q;
    private final ByteArrayOutputStream batch = new ByteArrayOutputStream();
    private static long number = System.currentTimeMillis();
    volatile boolean paused;
    /** What the last command wrote. */
    String said = "";

    private final File spool;
    /** spool: the file the emulator takes long orders from (IOS_BRIDGE_SPOOL). */
    Guest(Qmp q, File spool) { this.q = q; this.spool = spool; }

    /** Waits until iOS is up far enough to answer. */
    void wait(int seconds) throws IOException {
        for (int t = 0; ; t++) {
            String s = q.property("agent-status", null);
            if (s.equals("alive")) return;
            if (s.equals("stale") && t % 10 == 5) { q.set("button-home", true); nap(150); q.set("button-home", false); }      // asleep
            if (!paused && t > seconds) throw new IOException("iOS doesn't answer");
            if (paused) t--;
            nap(1000);
        }
    }
    private static void nap(int ms) throws IOException { try { Thread.sleep(ms); } catch (InterruptedException e) { throw new InterruptedIOException(); } }

    private synchronized int call(String op, byte[] body, int seconds) throws IOException {
        String id = "j" + ++number;
        try (OutputStream o = new FileOutputStream(spool)) { o.write(body); }
        q.property("agent-request", id + " " + op + "\n@");
        for (long left = seconds * 1000L; left > 0; ) {
            String r = q.property("agent-result", null);
            if (r.startsWith(id + " ")) {
                int nl = r.indexOf('\n');
                said = new String(Base64.getDecoder().decode(r.substring(nl + 1)), StandardCharsets.UTF_8);
                return Integer.parseInt(r.substring(id.length() + 1, nl).trim());
            }
            int step = left > seconds * 1000L - 2000 ? 5 : 50;
            nap(step);
            if (!paused) left -= step;
        }
        try { q.property("agent-cancel", id); } catch (IOException e) { /* gone */ }
        throw new IOException("iOS took too long");
    }
    /** Runs a program as root; its exit status. */
    int run(int seconds, String... argv) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (String a : argv) { b.write(a.getBytes(StandardCharsets.UTF_8)); b.write(0); }
        return call("spawn " + seconds, b.toByteArray(), seconds + 30);
    }
    private void record(char type, String path, int mode, int uid, int gid, byte[] d, int off, int len) throws IOException {
        byte[] p = path.getBytes(StandardCharsets.UTF_8);
        if (batch.size() + p.length + len + 14 > 190000) flush();
        batch.write(ByteBuffer.allocate(14).order(ByteOrder.LITTLE_ENDIAN).put((byte) type).put((byte) 0).putShort((short) mode).putShort((short) uid).putShort((short) gid)
            .putShort((short) p.length).putInt(len).array());
        batch.write(p);
        batch.write(d, off, len);
    }
    private void flush() throws IOException {
        if (batch.size() == 0) return;
        byte[] b = batch.toByteArray();
        batch.reset();
        int r = call("files", b, 60);
        if (r != 0) throw new IOException(r == -28 ? "iOS has no space left" : "iOS: error " + -r + " at " + said);
    }
    private void file(String path, InputStream in, long size, int mode, int uid, int gid, Progress p) throws IOException {
        byte[] b = new byte[(int) Math.min(BATCH, Math.max(size, 1))];
        long done = 0;
        do {
            int n = (int) Math.min(b.length, size - done);
            new DataInputStream(in).readFully(b, 0, n);
            record(done == 0 ? 'f' : 'a', path, mode, uid, gid, b, 0, n);
            done += n;
            if (p != null) { flush(); p.at((int) (100 * done / Math.max(size, 1))); }
        } while (done < size);
    }
    private void file(String path, byte[] d, int mode, int uid, int gid) throws IOException { file(path, new ByteArrayInputStream(d), d.length, mode, uid, gid, null); }

    // ---- apps

    /** Through iOS's own installer, as iTunes would. tool: guest/install.c, built. */
    void install(File ipa, byte[] tool, Progress p) throws IOException {
        String at = "/var/mobile/Media/ios4droid.ipa", run = "/var/root/ios4droid-install";
        file(run, tool, 0755, 0, 0);
        flush();
        try {
            try (InputStream in = new BufferedInputStream(new FileInputStream(ipa))) { file(at, in, ipa.length(), 0644, 501, 501, n -> p.at(n * 80 / 100)); }
            int r = run(900, run, "install", at);
            p.at(100);
            if (r != 0) {
                String why = "";
                for (String l : said.split("\n")) if (l.startsWith("error ")) { int a = l.indexOf("contents = \""); why = a < 0 ? l.substring(6) : l.substring(a + 12, Math.max(a + 12, l.lastIndexOf('"'))); }
                throw new Refused(why.isEmpty() ? "status " + r : why);
            }
        } finally {
            try { record('x', at, 0, 0, 0, new byte[0], 0, 0); record('x', run, 0, 0, 0, new byte[0], 0, 0); flush(); call("sync", new byte[0], 60); } catch (IOException e) { batch.reset(); }
        }
    }

    // ---- jailbreak

    /** The Cydia bootstrap, at a fixed revision: saurik's freeze.tar, from Legacy iOS Kit. Its Cydia can leave the system's folders
     *  in place: once those are on the data volume, Safari and Mail fall foul of their sandbox and never open again. */
    static final String CYDIA = "https://raw.githubusercontent.com/LukeZGD/Legacy-iOS-Kit/4b0a582f4d53e105be373b495734c8ed639fd634/resources/jailbreak/freeze.tar.gz";
    static final String CYDIA_SHA256 = "15ed578226ffe74371ff7c3d2665a99f181c5597ed1aee5d95a9ef5da17a836f";

    static boolean is(File f, String sha256) throws IOException {
        if (!f.exists()) return false;
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest m = MessageDigest.getInstance("SHA-256");
            byte[] b = new byte[1 << 16];
            for (int n; (n = in.read(b)) > 0; ) m.update(b, 0, n);
            StringBuilder s = new StringBuilder();
            for (byte x : m.digest()) s.append(String.format("%02x", x));
            return s.toString().equals(sha256);
        } catch (GeneralSecurityException e) { throw new IOException(e); }
    }
    /** Up to 0.4.0 the mark said 1, and Cydia had moved the folders: such a system is jailbroken once more, which mends it. */
    boolean jailbroken() throws IOException { return call("get 0 16 /var/lib/cydia-ios4droid", new byte[0], 30) == 0 && said.startsWith("2"); }

    /** Brings back what an older Cydia moved (each folder whole before the link to it goes), and keeps the package list. */
    private static final String MEND = "for d in /Applications /Library/Ringtones /Library/Wallpaper /usr/include /usr/lib/pam /usr/share /usr/libexec; do\n"
        + "  [ -h $d ] || continue; t=$(readlink $d); case $t in /var/stash/*) ;; *) continue;; esac\n"
        + "  rm -rf $d.new; cp -a $t $d.new && rm $d && mv $d.new $d && rm -rf $t || exit 1\n"
        + "done\nif [ -f /var/lib/dpkg/status ]; then cp /var/lib/dpkg/status /var/lib/dpkg/status.before; fi\nsync\n";
    /** The packages added since, behind the new list. */
    private static final String MERGE = "cd /var/lib/dpkg; [ -f status.before ] || exit 0; k=0\n"
        + "while IFS= read -r l; do\n"
        + "  case $l in 'Package: '*) if grep -q -x -F \"$l\" status; then k=0; else k=1; fi;; esac\n"
        + "  if [ $k = 1 ]; then printf '%s\\n' \"$l\"; fi\n"
        + "done < status.before > status.more; cat status.more >> status; rm status.more status.before\n";
    /** As Legacy iOS Kit's restores put it in: without the archive's trust store, without Patcyh (for 8.3 and later), and with the
     *  mark that keeps Cydia from moving folders. */
    void jailbreak(File gz, Progress p) throws IOException {
        boolean again = call("get 0 16 /var/lib/cydia-ios4droid", new byte[0], 30) == 0;
        if (again && run(600, "/bin/bash", "-c", MEND) != 0) throw new IOException("folders: " + said);
        File tar = new File(gz.getPath() + ".tar");
        try {
            try (InputStream in = new java.util.zip.GZIPInputStream(new FileInputStream(gz), 1 << 16); OutputStream o = new FileOutputStream(tar)) {
                byte[] b = new byte[1 << 16];
                for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            }
            file("/.cydia_no_stash", new byte[0], 0644, 0, 0);
            untar(tar, p);
            StringBuilder s = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<plist version=\"1.0\"><dict><key>Version</key><integer>1</integer><key>Sources</key><dict>");
            for (String u : new String[] { "http://apt.thebigboss.org/repofiles/cydia/", "http://modmyi.saurik.com/", "http://zodttd.saurik.com/repo/cydia/" })
                s.append("<key>deb:").append(u).append(":stable</key><dict><key>Type</key><string>deb</string><key>URI</key><string>").append(u)
                    .append("</string><key>Distribution</key><string>stable</string><key>Sections</key><array><string>main</string></array></dict>");
            file("/var/lib/cydia/metadata.plist", s.append("</dict></dict></plist>\n").toString().getBytes(StandardCharsets.US_ASCII), 0644, 0, 0);
            flush();
            if (again) run(120, "/bin/bash", "-c", MERGE);
            run(60, "/bin/bash", "/usr/libexec/cydia/firmware.sh");
            file("/var/lib/cydia-ios4droid", "2\n".getBytes(StandardCharsets.US_ASCII), 0644, 0, 0);
            flush();
            for (int i = 0; i < 2; i++) run(120, "/bin/su", "mobile", "-c", "/usr/bin/uicache");     // 7.0's Home screen sees only the second
            call("sync", new byte[0], 60);
            p.at(100);
        } finally { tar.delete(); }
    }
    /** What of that archive stays out. */
    private static boolean out(String path) {
        return path.startsWith("/private/var/Keychains") || path.contains("patcyh") || path.equals("/private/var/mobile/Library/Preferences/com.apple.springboard.plist");
    }
    private void untar(File tar, Progress p) throws IOException {
        long size = tar.length(), at = 0;
        try (RandomAccessFile r = new RandomAccessFile(tar, "r")) {
            byte[] h = new byte[512];
            java.util.Map<String, long[]> files = new java.util.HashMap<>();
            while (at + 512 <= size) {
                r.seek(at);
                r.readFully(h);
                if (h[0] == 0) break;
                String name = text(h, 0, 100), link = text(h, 157, 100);
                int mode = (int) octal(h, 100, 8) & 07777, uid = (int) octal(h, 108, 8), gid = (int) octal(h, 116, 8);
                long n = octal(h, 124, 12), from = at + 512;
                at = from + (n + 511) / 512 * 512;
                while (name.startsWith("./") || name.startsWith("/")) name = name.substring(name.startsWith("/") ? 1 : 2);
                while (name.endsWith("/")) name = name.substring(0, name.length() - 1);
                if (name.isEmpty() || name.equals(".")) continue;
                if (("/" + name + "/").contains("/../")) throw new IOException("archive: " + name);
                if (link.startsWith("./")) link = link.substring(2);
                String path = "/" + name;
                if (out(path)) continue;
                if (path.equals("/private/var/lib/dpkg/status") || path.equals("/private/var/lib/dpkg/available")) {
                    byte[] b = new byte[(int) n];
                    r.readFully(b);
                    StringBuilder s = new StringBuilder();
                    for (String x : new String(b, StandardCharsets.UTF_8).split("\n\n")) if (!x.startsWith("Package: com.saurik.patcyh\n")) s.append(x).append("\n\n");
                    file(path, s.toString().getBytes(StandardCharsets.UTF_8), mode, uid, gid);
                    continue;
                }
                switch (h[156]) {
                    case '5': record('d', path, mode, uid, gid, new byte[0], 0, 0); break;
                    case '2': { byte[] t = link.getBytes(StandardCharsets.UTF_8); record('l', path, 0755, uid, gid, t, 0, t.length); break; }
                    case '1': { long[] o = files.get(link); if (o == null) throw new IOException("archive: " + name); r.seek(o[0]); copy(r, path, o[1], mode, uid, gid); break; }
                    case '0': case 0: files.put(name, new long[] { from, n }); r.seek(from); copy(r, path, n, mode, uid, gid); break;
                    default: throw new IOException("archive: type " + h[156]);
                }
                p.at((int) (95 * at / size));
            }
        }
    }
    private void copy(RandomAccessFile r, String path, long n, int mode, int uid, int gid) throws IOException {
        file(path, new InputStream() {
            @Override public int read() throws IOException { return r.read(); }
            @Override public int read(byte[] b, int o, int l) throws IOException { return r.read(b, o, l); }
        }, n, mode, uid, gid, null);
    }
    private static String text(byte[] b, int off, int max) { int n = 0; while (n < max && b[off + n] != 0) n++; return new String(b, off, n, StandardCharsets.UTF_8); }
    private static long octal(byte[] b, int off, int max) { String s = text(b, off, max).trim(); return s.isEmpty() ? 0 : Long.parseLong(s, 8); }
}
