package com.techguru.ios4droid;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

/** What an .ipa holds, and whether this iOS on an iPhone 4 can run it. */
final class Ipa {
    enum Problem { NOT_IPA, ENCRYPTED, ARCH, NEWER }
    static final class Bad extends IOException { final Problem p; final String detail; Bad(Problem p, String d) { super(p + " " + d); this.p = p; detail = d; } }
    String name, id, needs;

    static Ipa check(File f, Ios v) throws IOException {
        Ipa a = new Ipa();
        try (ZipFile z = new ZipFile(f)) {
            ZipEntry info = null;
            for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements(); ) { ZipEntry x = e.nextElement(); if (x.getName().matches("Payload/[^/]+\\.app/Info\\.plist")) { info = x; break; } }
            if (info == null) throw new Bad(Problem.NOT_IPA, "");
            String dir = info.getName().substring(0, info.getName().length() - 10), app = dir.substring(8, dir.length() - 5);
            Map<String, String> p = plist(all(z, info, 1 << 20));
            a.id = p.getOrDefault("CFBundleIdentifier", "");
            a.name = p.getOrDefault("CFBundleDisplayName", p.getOrDefault("CFBundleName", app));
            if (a.name.isEmpty() || a.name.contains("$")) a.name = app;
            a.needs = p.getOrDefault("MinimumOSVersion", "");
            ZipEntry exe = z.getEntry(dir + p.getOrDefault("CFBundleExecutable", app));
            if (exe == null) throw new Bad(Problem.NOT_IPA, "");
            try { macho(all(z, exe, 256 << 20)); } catch (BufferUnderflowException | IndexOutOfBoundsException | IllegalArgumentException e) { throw new Bad(Problem.NOT_IPA, ""); }
            if (newer(a.needs, v.name)) throw new Bad(Problem.NEWER, a.needs);
            return a;
        } catch (ZipException e) { throw new Bad(Problem.NOT_IPA, ""); }
    }
    private static boolean newer(String v, String has) {
        Matcher m = Pattern.compile("(\\d{1,4})(?:\\.(\\d{1,4}))?(?:\\.(\\d{1,4}))?.*").matcher(v);
        if (!m.matches()) return false;
        int a = Integer.parseInt(m.group(1)), b = m.group(2) == null ? 0 : Integer.parseInt(m.group(2)), c = m.group(3) == null ? 0 : Integer.parseInt(m.group(3));
        int h = Integer.parseInt(has.substring(0, has.indexOf('.'))), l = Integer.parseInt(has.substring(has.indexOf('.') + 1));
        return a > h || a == h && (b > l || b == l && c > 0);
    }
    private static byte[] all(ZipFile z, ZipEntry e, int max) throws IOException {
        if (e.getSize() > max) throw new Bad(Problem.NOT_IPA, "");
        ByteArrayOutputStream o = new ByteArrayOutputStream((int) Math.max(1024, e.getSize()));
        try (InputStream in = z.getInputStream(e)) { byte[] b = new byte[1 << 16]; for (int n; (n = in.read(b)) > 0; ) { o.write(b, 0, n); if (o.size() > max) throw new Bad(Problem.NOT_IPA, ""); } }
        return o.toByteArray();
    }
    /** The slice the iPhone 4 takes: armv7, else armv6. App Store copies are encrypted for their buyer's own devices. */
    private static void macho(byte[] b) throws IOException {
        ByteBuffer f = ByteBuffer.wrap(b);
        int at = -1, best = 0;
        if (f.getInt(0) == 0xcafebabe) {
            int n = f.getInt(4);
            if (n < 0 || n > 32) throw new Bad(Problem.NOT_IPA, "");
            for (int i = 0; i < n; i++) { int o = 8 + 20 * i, r = rank(f.getInt(o), f.getInt(o + 4)); if (r > best) { best = r; at = f.getInt(o + 8); } }
        } else {
            f.order(ByteOrder.LITTLE_ENDIAN);
            if (f.getInt(0) == 0xfeedfacf) throw new Bad(Problem.ARCH, "");
            if (f.getInt(0) != 0xfeedface) throw new Bad(Problem.NOT_IPA, "");
            if (rank(f.getInt(4), f.getInt(8)) > 0) at = 0;
        }
        if (at < 0) throw new Bad(Problem.ARCH, "");
        f.order(ByteOrder.LITTLE_ENDIAN);
        int n = f.getInt(at + 16), o = at + 28;
        for (int i = 0; i < n; i++) {
            int cmd = f.getInt(o), size = f.getInt(o + 4);
            if (size < 8) throw new Bad(Problem.NOT_IPA, "");
            if (cmd == 0x21 && f.getInt(o + 16) != 0) throw new Bad(Problem.ENCRYPTED, "");
            o += size;
        }
    }
    private static int rank(int type, int sub) { return type != 12 ? 0 : (sub & 0xffffff) == 9 ? 2 : (sub & 0xffffff) == 6 || (sub & 0xffffff) == 0 ? 1 : 0; }

    /** The top level's strings of a property list, XML or binary. */
    static Map<String, String> plist(byte[] b) {
        Map<String, String> m = new HashMap<>();
        if (b.length < 40 || !new String(b, 0, 6, StandardCharsets.US_ASCII).equals("bplist")) {
            Matcher x = Pattern.compile("<key>([^<]*)</key>\\s*<string>([^<]*)</string>").matcher(new String(b, StandardCharsets.UTF_8));
            while (x.find()) m.putIfAbsent(x.group(1).trim(), x.group(2).trim().replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&"));
            return m;
        }
        try {
            ByteBuffer f = ByteBuffer.wrap(b);
            int t = b.length - 32, os = b[t + 6], rs = b[t + 7], top = (int) f.getLong(t + 16), table = (int) f.getLong(t + 24), o = (int) num(b, table + top * os, os);
            if ((b[o] & 0xf0) != 0xd0) return m;
            int[] c = count(b, o);
            for (int i = 0; i < c[0]; i++) {
                String k = string(b, (int) num(b, table + (int) num(b, c[1] + i * rs, rs) * os, os)), v = string(b, (int) num(b, table + (int) num(b, c[1] + (c[0] + i) * rs, rs) * os, os));
                if (k != null && v != null) m.put(k, v);
            }
        } catch (IndexOutOfBoundsException | NegativeArraySizeException e) { /* what was read */ }
        return m;
    }
    private static long num(byte[] b, int at, int n) { long v = 0; for (int i = 0; i < n; i++) v = v << 8 | b[at + i] & 255; return v; }
    private static int[] count(byte[] b, int o) { int n = b[o] & 15; if (n < 15) return new int[] { n, o + 1 }; int k = 1 << (b[o + 1] & 15); return new int[] { (int) num(b, o + 2, k), o + 2 + k }; }
    private static String string(byte[] b, int o) {
        int t = b[o] & 0xf0;
        if (t != 0x50 && t != 0x60) return null;
        int[] c = count(b, o);
        return t == 0x50 ? new String(b, c[1], c[0], StandardCharsets.US_ASCII) : new String(b, c[1], 2 * c[0], StandardCharsets.UTF_16BE);
    }
}
