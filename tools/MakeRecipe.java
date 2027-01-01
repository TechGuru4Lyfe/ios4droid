package com.techguru.ios4droid;
import java.io.*; import java.nio.file.*; import java.util.*; import java.util.zip.*;
/** MakeRecipe V4|V5 DEV NAND.pre NAND.post IPSW OUT: a recipe from a device FirmwareKit prepared. */
public class MakeRecipe {
    static final int PS = 4096;
    static byte[] meta; static final HashMap<Long, Integer> mix = new HashMap<>(); static long litTotal; static final StringBuilder big2 = new StringBuilder();
    static long k16(byte[] b, int o) { long x = 0, y = 0; for (int i = 0; i < 8; i++) { x = x << 8 | b[o + i] & 255; y = y << 8 | b[o + 8 + i] & 255; } return x * 0x9E3779B97F4A7C15L ^ y; }
    static byte[] delta(byte[] d) throws IOException {
        List<int[]> ops = new ArrayList<>(); int lit = 0;
        for (int i = 0; i < PS; ) {
            Integer m = i + 16 <= PS ? mix.get(k16(d, i)) : null; int n = 0;
            if (m != null) while (i + n < PS && m + n < meta.length && d[i + n] == meta[m + n]) n++;
            if (n < 16) { i++; continue; }
            int s = m, b = 0; while (i - b > lit && s - b > 0 && d[i - b - 1] == meta[s - b - 1]) b++;
            if (i - b > lit) ops.add(new int[] { -1, i - b - lit, lit }); ops.add(new int[] { s - b, n + b, 0 }); i += n; lit = i;
        }
        if (lit < PS) ops.add(new int[] { -1, PS - lit, lit });
        ByteArrayOutputStream y = new ByteArrayOutputStream(); DataOutputStream o = new DataOutputStream(y); o.writeShort(ops.size());
        for (int[] p : ops) { o.writeInt(p[0]); o.writeShort(p[1]); if (p[0] < 0) { o.write(d, p[2], p[1]); litTotal += p[1]; } }
        return y.toByteArray();
    }
    static long h(byte[] b, int o) { long x = 1125899906842597L; for (int i = o; i < o + PS; i++) x = 31 * x + b[i]; return x; }
    static boolean eq(byte[] a, int o, byte[] b) { for (int i = 0; i < PS; i++) if (a[o + i] != b[i]) return false; return true; }
    static void blob(DataOutputStream o, byte[] b) throws IOException { o.writeInt(b.length); o.write(b); }
    public static void main(String[] a) throws Exception {
        Ios ver = Ios.valueOf(a[0]); a = Arrays.copyOfRange(a, 1, a.length); String dev = a[0]; DataOutputStream o = new DataOutputStream(new GZIPOutputStream(new FileOutputStream(a[4])) {{ def.setLevel(9); }});
        // kboot
        byte[] src, dst = Files.readAllBytes(Paths.get(dev, "kboot.bin"));
        try (ZipFile z = new ZipFile(a[3])) { src = Builder.bootSource(z, ver); }
        int W = 32; HashMap<String, Integer> ix = new HashMap<>();
        for (int i = 0; i + W <= src.length; i += 16) ix.putIfAbsent(new String(src, i, W, "ISO-8859-1"), i);
        List<int[]> ops = new ArrayList<>(); int lit = 0, litBytes = 0;
        for (int i = 0; i < dst.length; ) {
            Integer m = i + W <= dst.length ? ix.get(new String(dst, i, W, "ISO-8859-1")) : null;
            int[] last = ops.isEmpty() ? null : ops.get(ops.size() - 1);
            if (last != null && last[0] >= 0 && last[0] + last[1] < src.length && i + W <= dst.length) {   // prefer going on where we were after a short literal
            }
            if (m == null) { i++; continue; }
            int s = m, b = 0; while (i - b > lit && s - b > 0 && dst[i - b - 1] == src[s - b - 1]) b++;
            int n = W; while (i + n < dst.length && s + n < src.length && dst[i + n] == src[s + n]) n++;
            if (i - b > lit) { ops.add(new int[] { -1, i - b - lit, lit }); litBytes += i - b - lit; }
            ops.add(new int[] { s - b, n + b, 0 }); i += n; lit = i;
        }
        if (lit < dst.length) { ops.add(new int[] { -1, dst.length - lit, lit }); litBytes += dst.length - lit; }
        o.writeInt(ops.size()); for (int[] p : ops) { o.writeInt(p[0]); o.writeInt(p[1]); if (p[0] < 0) o.write(dst, p[2], p[1]); }
        System.out.println("kboot ops " + ops.size() + " literal " + litBytes);
        blob(o, Files.readAllBytes(Paths.get(dev, "nor.bin"))); blob(o, Files.readAllBytes(Paths.get(dev, "identity.json")));
        // head: the MBR as the store has it, given by LPN 0..62 of the pre store: rebuilt by MakeRecipe's caller
        byte[] head = Files.readAllBytes(Paths.get(dev, "head.bin")); blob(o, head); blob(o, Files.readAllBytes(Paths.get(dev, "version.bin")));
        byte[] root = new byte[0]; RandomAccessFile rf = new RandomAccessFile(dev + "/rootfs.hfs", "r"), sf = new RandomAccessFile(dev + "/system.img", "r"), df = new RandomAccessFile(dev + "/data.img", "r");
        int rp = (int) (rf.length() / PS), sp = (int) (sf.length() / PS); HashMap<Long, Integer> pages = new HashMap<>(); byte[] big = new byte[PS * 256], d = new byte[PS], x = new byte[PS];
        for (int i = 0; i < rp; i += 256) { int n = rf.read(big); for (int k = 0; k < n / PS; k++) pages.putIfAbsent(h(big, k * PS), i + k); }
        List<int[]> want = new ArrayList<>(); for (int i = 0; i < sp; i++) want.add(new int[] { 63 + i, i, 0 });
        int p2 = Integer.parseInt(new String(Files.readAllBytes(Paths.get(dev, "p2.txt"))).trim());
        for (String l : Files.readAllLines(Paths.get(dev, "written.txt"))) { int n = Integer.parseInt(l); want.add(new int[] { p2 + n, n, 1 }); }
        List<Object[]> runs = new ArrayList<>(); int[] c = new int[5]; long nz = 0; int lastSrc = -1;
        // sources.txt: the old volume's B-trees, which the new ones are cut from ("first count" in pages), and packed file pieces ("-1-byte packed size")
        ByteArrayOutputStream sb = new ByteArrayOutputStream(); DataOutputStream so = new DataOutputStream(sb); List<String> sl = Files.readAllLines(Paths.get(dev, "sources.txt")); so.writeInt(sl.size());
        for (String l : sl) for (String t : l.split(" ")) so.writeInt(Integer.parseInt(t));
        o.write(sb.toByteArray()); meta = Builder.sources(new DataInputStream(new ByteArrayInputStream(sb.toByteArray())), rf);
        for (int i = 0; i + 16 <= meta.length; i += 2) mix.putIfAbsent(k16(meta, i), i);
        for (int[] w : want) {
            RandomAccessFile f = w[2] == 0 ? sf : df; f.seek((long) w[1] * PS); int g = f.read(d); if (g < PS) Arrays.fill(d, Math.max(g, 0), PS, (byte) 0);
            boolean zero = true; for (byte b : d) if (b != 0) { zero = false; break; }
            int op, s = 0; byte[] l = null;
            boolean same = false; if (w[2] == 0 && w[1] < rp) { rf.seek((long) w[1] * PS); rf.readFully(x); same = eq(d, 0, x); }
            int near = 0, prev = lastSrc + 1; if (w[2] == 0 && w[1] < rp) for (int i = 0; i < PS; i++) if (d[i] != x[i]) near++;
            Integer m = zero || same ? null : pages.get(h(d, 0)); if (m != null) { rf.seek((long) m * PS); rf.readFully(x); if (!eq(d, 0, x)) m = null; }
            if (same) { op = 0; s = w[1]; } else if (zero) op = 1; else if (m != null) { op = 0; s = m; }
            else if (w[2] == 0 && w[1] < rp && near < 300) { op = 2; s = w[1]; } else {
                op = 4; int best = PS; if (lastSrc >= 0 && prev < rp) { rf.seek((long) prev * PS); rf.readFully(x); best = 0; for (int i = 0; i < PS; i++) if (d[i] != x[i]) best++; }
                if (best < 1200) { op = 2; s = prev; } }
            if (op == 2) { rf.seek((long) s * PS); rf.readFully(x); l = new byte[PS]; for (int i = 0; i < PS; i++) { l[i] = (byte) (d[i] ^ x[i]); if (l[i] != 0) nz++; } }
            if (op == 4) { long was = litTotal; l = delta(d); s = 0; if (litTotal - was > 200) big2.append(w[0] + " " + (litTotal - was) + "\n"); }
            lastSrc = op == 0 || op == 2 ? s : -1;
            c[op]++; Object[] r = runs.isEmpty() ? null : runs.get(runs.size() - 1);
            int[] q = r == null ? null : (int[]) r[0];
            if (q == null || q[0] + q[1] != w[0] || q[2] != op || (op == 0 || op == 2) && q[3] + q[1] != s) { q = new int[] { w[0], 0, op, s }; runs.add(new Object[] { q, new ArrayList<byte[]>() }); r = runs.get(runs.size() - 1); }
            q[1]++; if (l != null) ((List<byte[]>) r[1]).add(l);
        }
        System.out.println("pages same/zero/xor/-/btree " + Arrays.toString(c) + " xor bytes " + nz + " btree literal " + litTotal + " runs " + runs.size());
        Files.write(Paths.get(dev, "literal.txt"), big2.toString().getBytes());
        o.writeInt(want.size()); o.writeInt(runs.size());
        for (Object[] r : runs) { int[] q = (int[]) r[0]; o.writeInt(q[0]); o.writeInt(q[1]); o.writeByte(q[2]); o.writeInt(q[3]); for (byte[] l : (List<byte[]>) r[1]) o.write(l); }
        ByteArrayOutputStream e = new ByteArrayOutputStream(); int n = 0;
        for (int cs = 0; cs < 8; cs++) { String nm = "/bus" + cs / 4 + "-ce" + cs % 4 + ".pages"; RandomAccessFile f = new RandomAccessFile(a[1] + nm, "r"), g = new RandomAccessFile(a[2] + nm, "r"); byte[] u = new byte[4224 * 256], v = new byte[4224 * 256];
            for (int i = 0; i < 4096 * 128; i += 256) { f.readFully(u); g.readFully(v); if (Arrays.equals(u, v)) continue; for (int k = 0; k < 256; k++) { if (Arrays.equals(Arrays.copyOfRange(u, k * 4224, k * 4224 + 4224), Arrays.copyOfRange(v, k * 4224, k * 4224 + 4224))) continue; e.write(cs); e.write(new byte[] { (byte) (i + k >> 24), (byte) (i + k >> 16), (byte) (i + k >> 8), (byte) (i + k) }); e.write(v, k * 4224, 4224); n++; } } }
        System.out.println("keybag records " + n); o.writeInt(n); e.writeTo(o); blob(o, Files.readAllBytes(Paths.get(a[2], "geometry.json"))); o.close();
        System.out.println("recipe " + new File(a[4]).length());
    }
}
