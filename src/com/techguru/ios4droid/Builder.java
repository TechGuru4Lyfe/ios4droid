package com.techguru.ios4droid;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.*;

/**
 * Turns the user's own iPhone3,1_4.0_8A293_Restore.ipsw into the files the emulator boots. Everything of Apple's comes
 * out of that IPSW; assets/recipe.bin only says which blocks go where and what changes in them.
 * The NAND layout follows FirmwareKit's K48NAND (LightTouchMac, GPL-2.0-or-later).
 */
public final class Builder {
    public interface Progress { void at(int percent); }
    public static final class BadIpsw extends IOException { BadIpsw(String m) { super(m); } }
    static final int PS = 4096, REC = PS + 128, PAGES = 128, BLOCKS = 4096, CS = 8, BANKS = 16, SUB = PAGES * BANKS;

    // Published firmware keys for this build (theapplewiki.com, 8A293 iPhone3,1).
    static final String ROOT = "018-6303-385.dmg", ROOT_KEY = "8b2915719d9f90ba5521faad1eadbb3d942991bd55e5a0709f26e9db3931517e054afa50";
    static final String FLASH = "Firmware/all_flash/all_flash.n90ap.production/";
    static final String[] KERNEL = { "kernelcache.release.n90", "8e4c493706b43f9fd92021126bebfeda", "f241daee7e32a7caf99d55fa0ab17e41501d03d69fe2e02b57688d0b1781e659" };
    static final String[] TREE = { FLASH + "DeviceTree.n90ap.img3", "3fbb3880298f43dfb7d1bd258b58163d", "713f68ac63cc25ab91d8d1eab951b2d32dd3e7a4be3a9cab13f2d71c7017225e" };
    static final String[] LOGO = { FLASH + "applelogo-640x960.s5l8930x.img3", "eab39b46e705b57f820beeea28ea051e", "0feb8e5306e2a529e4f7b39e24fc49e90669c15c218d29c55ac734f7516c5519" };

    static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }
    static ByteBuffer le(byte[] b) { return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); }
    static byte[] all(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[1 << 16];
        for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
        return o.toByteArray();
    }

    // ---- IPSW parts

    static byte[] member(ZipFile z, String n) throws IOException {
        ZipEntry e = z.getEntry(n);
        if (e == null) throw new BadIpsw("no " + n);
        try (InputStream in = z.getInputStream(e)) { return all(in); }
    }
    static byte[] img3(ZipFile z, String[] k) throws IOException, GeneralSecurityException {
        byte[] d = member(z, k[0]);
        ByteBuffer b = le(d);
        for (int at = 20; at + 12 <= d.length; ) {
            int magic = b.getInt(at), total = b.getInt(at + 4), len = b.getInt(at + 8);
            if (magic == 0x44415441) {                       // DATA
                Cipher c = Cipher.getInstance("AES/CBC/NoPadding");
                c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(hex(k[2]), "AES"), new IvParameterSpec(hex(k[1])));
                return Arrays.copyOf(c.doFinal(d, at + 12, (len + 15) & ~15), len);
            }
            if (total < 12) break;
            at += total;
        }
        throw new BadIpsw(k[0]);
    }
    static byte[] lzss(byte[] s, int at, int end, int size, int fill) {
        byte[] ring = new byte[4096], out = new byte[size];
        Arrays.fill(ring, (byte) fill);
        int r = 4096 - 18, flags = 0, n = 0;
        while (at < end && n < size) {
            if (((flags >>= 1) & 0x100) == 0) flags = s[at++] & 0xff | 0xff00;
            if (at >= end) break;
            if ((flags & 1) != 0) { out[n++] = ring[r] = s[at++]; r = r + 1 & 0xfff; }
            else {
                if (at + 1 >= end) break;
                int pos = s[at] & 0xff | (s[at + 1] & 0xf0) << 4, c = (s[at + 1] & 15) + 3;
                at += 2;
                for (int k = 0; k < c && n < size; k++) { out[n++] = ring[r] = ring[pos + k & 0xfff]; r = r + 1 & 0xfff; }
            }
        }
        return out;
    }
    static byte[] kernel(byte[] p) throws IOException {
        if (!new String(p, 0, 8, StandardCharsets.ISO_8859_1).equals("complzss")) throw new BadIpsw("kernelcache");
        ByteBuffer b = ByteBuffer.wrap(p);
        byte[] out = lzss(p, 0x180, 0x180 + b.getInt(16), b.getInt(12), 0x20);
        Adler32 a = new Adler32();
        a.update(out, 0, out.length);
        if ((int) a.getValue() != b.getInt(8)) throw new BadIpsw("kernelcache");
        return out;
    }
    /** The IPSW's boot logo as rows of the 640-wide screen. */
    static byte[] logo(byte[] b) {
        int w = b[20] & 0xff | (b[21] & 0xff) << 8, h = b[22] & 0xff | (b[23] & 0xff) << 8, x0 = (640 - w) / 2;
        byte[] px = lzss(b, 0x40, b.length, w * h * 2, 0), o = new byte[640 * 4 * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int g = px[(y * w + x) * 2] & 0xff, c = px[(y * w + x) * 2 + 1] & 0xff, at = (y * 640 + x0 + x) * 4;
            o[at] = o[at + 1] = o[at + 2] = (byte) (g * (255 - c) / 255);
            o[at + 3] = -1;
        }
        return o;
    }
    static byte[] bootSource(ZipFile z) throws IOException, GeneralSecurityException {
        byte[] k = kernel(img3(z, KERNEL)), t = img3(z, TREE), l = logo(img3(z, LOGO));
        byte[] o = Arrays.copyOf(k, k.length + t.length + l.length);
        System.arraycopy(t, 0, o, k.length, t.length);
        System.arraycopy(l, 0, o, k.length + t.length, l.length);
        return o;
    }

    /** encrcdsa: AES-128-CBC per 4 KiB chunk, its IV the HMAC-SHA1 of the chunk's number. */
    static void decryptRoot(ZipFile z, File out, Progress p) throws IOException, GeneralSecurityException {
        ZipEntry e = z.getEntry(ROOT);
        if (e == null) throw new BadIpsw("no " + ROOT);
        byte[] key = hex(ROOT_KEY);
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec(key, 16, 20, "HmacSHA1"));
        SecretKeySpec aes = new SecretKeySpec(key, 0, 16, "AES");
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(z.getInputStream(e), 1 << 16));
             OutputStream o = new BufferedOutputStream(new FileOutputStream(out), 1 << 18)) {
            byte[] h = new byte[256];
            in.readFully(h);
            ByteBuffer b = ByteBuffer.wrap(h);
            if (!new String(h, 0, 8, StandardCharsets.ISO_8859_1).equals("encrcdsa")) throw new BadIpsw(ROOT);
            int bs = b.getInt(52);
            long left = b.getLong(56), size = left, skip = b.getLong(64) - 256;
            if (bs != 4096 || skip < 0) throw new BadIpsw(ROOT);
            while (skip > 0) skip -= in.skipBytes((int) Math.min(skip, 1 << 20));
            byte[] c = new byte[bs], n = new byte[4];
            for (int i = 0; left > 0; i++) {
                int got = 0;
                for (int r; got < bs && (r = in.read(c, got, bs - got)) > 0; ) got += r;
                if (got == 0) throw new BadIpsw(ROOT + " is short");
                ByteBuffer.wrap(n).putInt(i);
                Cipher a = Cipher.getInstance("AES/CBC/NoPadding");
                a.init(Cipher.DECRYPT_MODE, aes, new IvParameterSpec(mac.doFinal(n), 0, 16));
                byte[] d = a.doFinal(c, 0, got & ~15);
                o.write(d, 0, (int) Math.min(left, d.length));
                left -= d.length;
                if ((i & 1023) == 0) p.at((int) (100 * (size - left) / size));
            }
        }
    }

    static byte[] at(RandomAccessFile f, long at, int n) throws IOException {
        byte[] b = new byte[n];
        f.seek(at);
        f.readFully(b);
        return b;
    }
    /** The HFS+ volume out of the decrypted disk image (UDIF, zlib and raw runs). */
    static void rootVolume(File dmg, File out, Progress p) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(dmg, "r"); RandomAccessFile o = new RandomAccessFile(out, "rw")) {
            ByteBuffer koly = ByteBuffer.wrap(at(f, f.length() - 512, 512));
            if (koly.getInt(0) != 0x6b6f6c79) throw new BadIpsw("disk image");
            long fork = koly.getLong(0x18), disk = koly.getLong(0x1EC) * 512;
            String xml = new String(at(f, koly.getLong(0xD8), (int) koly.getLong(0xE0)), StandardCharsets.ISO_8859_1);
            List<ByteBuffer> tables = new ArrayList<>();
            Matcher m = Pattern.compile("<data>([^<]*)</data>").matcher(xml);
            while (m.find()) {
                byte[] t = Base64.getMimeDecoder().decode(m.group(1).trim());
                if (t.length > 204 && t[0] == 'm' && t[1] == 'i' && t[2] == 's' && t[3] == 'h') tables.add(ByteBuffer.wrap(t));
            }
            // the partition holding the volume: the table with the most sectors
            ByteBuffer t = Collections.max(tables, (a, b) -> Long.compare(a.getLong(16), b.getLong(16)));
            long size = t.getLong(16) * 512, base = fork + t.getLong(24);
            o.setLength(size);
            Inflater z = new Inflater();
            int runs = t.getInt(200);
            for (int i = 0; i < runs; i++) {
                int r = 204 + 40 * i, type = t.getInt(r), n = (int) (t.getLong(r + 16) * 512);
                if (type != 1 && type != 0x80000005) { if (type == 0x80000004 || type == 0x80000006) throw new BadIpsw("disk image run"); continue; }
                byte[] in = at(f, base + t.getLong(r + 24), (int) t.getLong(r + 32)), d = in;
                if (type != 1) {
                    d = new byte[n];
                    z.reset();
                    z.setInput(in);
                    try { for (int g = 0, k; g < n; g += k) if ((k = z.inflate(d, g, n - g)) == 0) throw new BadIpsw("disk image data"); }
                    catch (DataFormatException e) { throw new BadIpsw("disk image data"); }
                }
                o.seek(t.getLong(r + 8) * 512);
                o.write(d, 0, n);
                if ((i & 63) == 0) p.at(100 * i / runs);
            }
            z.end();
        }
    }

    // ---- the NAND store: eight sparse files, a 4096 + 128 byte record a page, every byte inverted

    static final int[] LCG = new int[256];
    static { int v = 0x50F4546A; for (int i = 0; i < 256; i++) { for (int k = 0; k < 763; k++) v = v * 0x19660D + 0x3C6EF35F; LCG[i] = v; } }
    static final int USABLE = 0x7A0 / 1, POOL = 2048 - USABLE, TOC = 2, DATA = SUB - TOC, ENTRIES = 1024, TOP = BLOCKS - 1;

    static final class Store implements Closeable {
        final RandomAccessFile[] f = new RandomAccessFile[CS];
        final byte[][] buf = new byte[CS][REC * 256];
        final long[] start = new long[CS];
        final int[] fill = new int[CS];
        Store(File dir) throws IOException {
            dir.mkdirs();
            for (int i = 0; i < CS; i++) {
                f[i] = new RandomAccessFile(new File(dir, "bus" + i / 4 + "-ce" + i % 4 + ".pages"), "rw");
                f[i].setLength((long) BLOCKS * PAGES * REC);
                start[i] = -1;
            }
        }
        void flush(int cs) throws IOException {
            if (fill[cs] > 0) { f[cs].seek(start[cs]); f[cs].write(buf[cs], 0, fill[cs]); }
            fill[cs] = 0;
        }
        void put(int cs, long at, byte[] rec, int off) throws IOException {
            if (fill[cs] == buf[cs].length || fill[cs] > 0 && start[cs] + fill[cs] != at) flush(cs);
            if (fill[cs] == 0) start[cs] = at;
            System.arraycopy(rec, off, buf[cs], fill[cs], REC);
            fill[cs] += REC;
        }
        final byte[] rec = new byte[REC];
        void page(int cs, int pp, byte[] d, int off, int m0, int m1, int m2, boolean raw) throws IOException {
            for (int i = 0; i < PS; i++) rec[i] = (byte) ~d[off + i];
            Arrays.fill(rec, PS, REC, (byte) -1);
            if (!raw) { m0 ^= LCG[pp % 256]; m1 ^= LCG[(1 + pp) % 256]; m2 ^= LCG[(2 + pp) % 256]; }
            m2 &= 0xffff;
            le(rec).putInt(PS, ~m0).putInt(PS + 4, ~m1).putInt(PS + 8, ~m2);
            put(cs, (long) pp * REC, rec, 0);
        }
        public void close() throws IOException { for (int i = 0; i < CS; i++) if (f[i] != null) { flush(i); f[i].close(); } }
    }

    static final class Ftl {
        final Store s;
        int vb = 3, j = 0, usn = 1, last;
        byte[] btoc;
        final TreeMap<Integer, byte[]> toc = new TreeMap<>();
        Ftl(Store s) { this.s = s; }
        static int phys(int pblock, int page) {
            if (pblock <= 4) { int bank = pblock % 2, slot = pblock / 2; pblock = 2 * (USABLE + slot) + bank; }   // VFL's own blocks
            return pblock * PAGES + page;
        }
        void at(int vpn, byte[] d, int off, int lpn, int typ) throws IOException {
            int k = vpn % SUB, bank = k % BANKS;
            s.page(bank % CS, phys(2 * (vpn / SUB) + bank / CS, k / BANKS), d, off, lpn, usn, typ << 8, false);
        }
        int put(int lpn, byte[] d, int off, int typ) throws IOException {
            if (j == 0) { btoc = new byte[TOC * PS]; Arrays.fill(btoc, (byte) -1); }
            int vpn = vb * SUB + j;
            at(vpn, d, off, lpn, typ);
            le(btoc).putInt(4 * j, lpn);
            if (++j == DATA) {
                for (int i = 0; i < TOC; i++) at(vb * SUB + j + i, btoc, i * PS, -1, typ == 4 ? 12 : 8);
                next();
            }
            return vpn;
        }
        void next() { if (j != 0) { vb++; usn++; j = 0; } }
        void user(int lpn, byte[] d, int off) throws IOException {
            int vpn = put(lpn, d, off, 16);
            byte[] t = toc.get(lpn / ENTRIES);
            if (t == null) { t = new byte[PS]; Arrays.fill(t, (byte) -1); toc.put(lpn / ENTRIES, t); }
            le(t).putInt(4 * (lpn % ENTRIES), vpn);
        }
        void index() throws IOException {
            next();
            for (Map.Entry<Integer, byte[]> e : toc.entrySet()) put(e.getKey(), e.getValue(), 0, 4);
            next();
        }
    }

    static void special(Store s, int cs, int blk, String magic, int ver, int[] cand, byte[] payload) throws IOException {
        byte[] p = new byte[PS];
        ByteBuffer b = le(p);
        b.put(magic.getBytes(StandardCharsets.ISO_8859_1));
        b.putInt(16, ver);
        for (int i = 0; i < 8; i++) b.putInt(20 + 4 * i, i < cand.length ? cand[i] : -1);
        b.putInt(0x34, payload.length);
        System.arraycopy(payload, 0, p, 0x38, payload.length);
        for (int i = 0; i < PAGES; i++) s.page(cs, blk * PAGES + i, p, 0, 0xA5A5A5A5, 0xA5A5A5A5, 0xA5A5, true);
    }
    static void metadata(Store s, byte[] kernelVersion) throws IOException {
        for (int cs = 0; cs < CS; cs++) {
            int[] cand = new int[cs == 0 ? 5 : 2];
            byte[] bbt = new byte[BLOCKS / 8];
            Arrays.fill(bbt, (byte) -1);
            bbt[0] &= ~1;
            for (int i = 0; i < cand.length; i++) { cand[i] = TOP - i; bbt[cand[i] / 8] &= ~(1 << cand[i] % 8); }
            for (int i = 0; i < 2; i++) special(s, cs, cand[i], "DEVICEINFOBBT", 4, cand, bbt);
            byte[] c = new byte[PS];
            ByteBuffer b = le(c);
            b.putInt(0, cs + 1).putInt(4, -1).putInt(8, 2);
            b.putShort(14, (short) 8).putShort(0x10, (short) (1 + cand.length)).putShort(0x16, (short) 3).putShort(0x18, (short) 2);
            for (int i = 0; i < 2 * POOL; i++) b.putShort(0x26 + 2 * i, (short) 0xFFF0);
            for (int x : cand) b.putShort(0x26 + 2 * (x % 2 * POOL + x / 2 - USABLE), (short) -1);
            for (int x = 0; x <= 4; x++) b.putShort(0x26 + 2 * (x % 2 * POOL + x / 2), (short) x);
            for (int i = 0; i < 4; i++) b.putShort(0x68e + 2 * i, (short) (i + 1));
            b.putShort(0x696, (short) USABLE).putShort(0x698, (short) USABLE);
            for (int i = 0; i < 3; i++) b.putShort(0x69a + 2 * i, (short) i);
            b.putInt(0x6da, 0x100014).putInt(0x7f4, 2);
            int sum = 0, x = 0;
            for (int i = 0; i < 0x7f8; i += 4) { sum += b.getInt(i); x ^= b.getInt(i); }
            b.putInt(0x7f8, sum + 0xAABBCCDD).putInt(0x7fc, x ^ 0xAABBCCDD);
            for (int i = 0; i < 8; i++) s.page(cs, PAGES + i, c, 0, -1, -1, 0xFFFF8000, false);
        }
        byte[] p = new byte[0x108];
        le(p).putInt(0, 0x43313131).putInt(4, 0x10005);
        System.arraycopy(kernelVersion, 0, p, 8, kernelVersion.length);
        special(s, 0, TOP - 4, "NANDDRIVERSIGN", 0, new int[8], p);
    }

    /** iOS's location service asks this address instead of Apple's (gone since): the app answers there (Link.Places). Same
     *  length, in the volume's locationd; the store keeps every byte inverted. Done once; older devices get it too. */
    static void locationServer(File device) throws IOException {
        byte[] old = "https://iphone-services.apple.com/clls/wloc".getBytes(StandardCharsets.US_ASCII), own = "http://10.0.2.100:8080/xxxxxxxxxx/clls/wloc".getBytes(StandardCharsets.US_ASCII), now = new byte[old.length];
        try (RandomAccessFile f = new RandomAccessFile(new File(device, "nand/bus0-ce2.pages"), "rw")) {
            f.seek(84610668);
            f.readFully(now);
            for (int i = 0; i < now.length; i++) { now[i] = (byte) ~now[i]; own[i] = (byte) ~own[i]; }
            if (Arrays.equals(now, old)) { f.seek(84610668); f.write(own); }
        }
    }

    private static final String[] AGENT_FILE = { "bus1-ce3", "bus0-ce0", "bus1-ce3", "bus0-ce0", "bus0-ce1" };
    private static final long[] AGENT_AT = { 84741888, 85282560, 85282560, 84746112, 84746112 };
    private static final String[] AGENT_OLD = { "23c5fc8c2553a682", "c7bd46e69ed02fc9", "68e774407df9efe3", "45b59c01f42b2838", "ab0fe4d764fe9e27" };
    /** Puts the app's hand inside iOS (guest/agent.c) where CrashHousekeeping lies, which only tidies crash logs and which
     *  iOS starts as root. Older devices get it too, newer ones of it replace it. False where neither is found. */
    static boolean agent(File device, byte[] agent) throws IOException, GeneralSecurityException {
        if (agent.length > 17488) throw new IOException("agent");
        byte[] mark = "iOS4Droid guest".getBytes(StandardCharsets.US_ASCII);
        byte[][] now = new byte[5][PS];
        RandomAccessFile[] f = new RandomAccessFile[5];
        try {
            boolean ours = false, apples = true;
            for (int i = 0; i < 5; i++) {
                f[i] = new RandomAccessFile(new File(device, "nand/" + AGENT_FILE[i] + ".pages"), "rw");
                f[i].seek(AGENT_AT[i]);
                f[i].readFully(now[i]);
                for (int k = 0; k < PS; k++) now[i][k] = (byte) ~now[i][k];
                StringBuilder h = new StringBuilder();
                for (byte x : java.security.MessageDigest.getInstance("SHA-256").digest(now[i])) h.append(String.format("%02x", x));
                apples &= h.toString().startsWith(AGENT_OLD[i]);
                if (i == 0) ours = Arrays.equals(Arrays.copyOfRange(now[0], 0x7f0, 0x7ff), mark);
            }
            if (!ours && !apples) return false;
            for (int i = 4; i >= 0; i--) {
                byte[] p = new byte[PS];
                int n = Math.min(PS, agent.length - i * PS);
                if (n > 0) System.arraycopy(agent, i * PS, p, 0, n);
                if (Arrays.equals(p, now[i])) continue;
                for (int k = 0; k < PS; k++) p[k] = (byte) ~p[k];
                f[i].seek(AGENT_AT[i]);
                f[i].write(p);
            }
            return true;
        } finally { for (RandomAccessFile x : f) if (x != null) x.close(); }
    }

    // ---- recipe.bin (gzip): written by tools/MakeRecipe

    static byte[] blob(DataInputStream in) throws IOException { byte[] b = new byte[in.readInt()]; in.readFully(b); return b; }

    /** ops: 0 copy the volume's page n (n = src), 1 zero, 2 source page xor the bytes given, 3 the bytes given,
     *  4 pieces of the volume's old B-trees and what goes between. */
    static void page(DataInputStream r, byte[] trees, RandomAccessFile root, long rootPages, int op, int src, byte[] d) throws IOException {
        if (op == 1) { Arrays.fill(d, (byte) 0); return; }
        if (op == 3) { r.readFully(d); return; }
        if (op == 4) {
            int at = 0;
            for (int n = r.readUnsignedShort(); n > 0; n--) {
                int from = r.readInt(), len = r.readUnsignedShort();
                if (from >= 0) System.arraycopy(trees, from, d, at, len); else r.readFully(d, at, len);
                at += len;
            }
            return;
        }
        if (src >= rootPages) throw new IOException("recipe");
        root.seek((long) src * PS);
        root.readFully(d);
        if (op == 2) { byte[] x = new byte[PS]; r.readFully(x); for (int i = 0; i < PS; i++) d[i] ^= x[i]; }
    }

    public static void build(File ipsw, InputStream recipe, File device, File work, Progress p) throws IOException {
        File dmg = new File(work, "root.dmg"), vol = new File(work, "root.hfs");
        try (ZipFile z = new ZipFile(ipsw); DataInputStream r = new DataInputStream(new BufferedInputStream(new GZIPInputStream(recipe), 1 << 16))) {
            byte[] plist = member(z, "Restore.plist");
            String s = new String(plist, StandardCharsets.UTF_8);
            if (!s.contains("8A293") || !s.contains("iPhone3,1")) throw new BadIpsw("not iPhone 4, iOS 4.0 (8A293)");
            device.mkdirs();
            byte[] boot = bootSource(z);
            p.at(2);
            // kboot.bin: copies out of the kernel, the device tree and the logo, and what goes between
            try (OutputStream o = new BufferedOutputStream(new FileOutputStream(new File(device, "kboot.bin")))) {
                for (int n = r.readInt(); n > 0; n--) {
                    int from = r.readInt(), len = r.readInt();
                    if (from >= 0) o.write(boot, from, len); else { byte[] b = new byte[len]; r.readFully(b); o.write(b); }
                }
            }
            boot = null;
            Files(new File(device, "nor.bin"), blob(r));
            Files(new File(device, "identity.json"), blob(r));
            byte[] head = blob(r), version = blob(r);
            decryptRoot(z, dmg, q -> p.at(2 + q * 38 / 100));
            rootVolume(dmg, vol, q -> p.at(40 + q * 25 / 100));
            dmg.delete();
            File nand = new File(device, "nand");
            try (Store st = new Store(nand); RandomAccessFile root = new RandomAccessFile(vol, "r")) {
                metadata(st, version);
                Ftl ftl = new Ftl(st);
                for (int i = 0; i < head.length / PS; i++) ftl.user(i, head, i * PS);
                byte[] d = new byte[PS];
                long rp = root.length() / PS;
                int[][] g = new int[r.readInt()][];
                int size = 0, k = 0;
                for (int i = 0; i < g.length; i++) { g[i] = new int[] { r.readInt(), r.readInt() * PS }; size += g[i][1]; }
                byte[] trees = new byte[size];
                for (int[] x : g) { root.seek((long) x[0] * PS); root.readFully(trees, k, x[1]); k += x[1]; }
                int total = r.readInt(), done = 0;
                for (int n = r.readInt(); n > 0; n--) {      // runs: first LPN, count, op, first source page
                    int lpn = r.readInt(), count = r.readInt(), op = r.readByte(), src = r.readInt();
                    for (int i = 0; i < count; i++) {
                        page(r, trees, root, rp, op, src + i, d);
                        ftl.user(lpn + i, d, 0);
                        if ((++done & 4095) == 0) p.at(65 + (int) (33L * done / total));
                    }
                }
                ftl.index();
                byte[] rec = new byte[REC];                    // the keybag boot's writes
                for (int n = r.readInt(); n > 0; n--) { int cs = r.readByte(); long pp = r.readInt(); r.readFully(rec); st.put(cs, pp * REC, rec, 0); }
            }
            Files(new File(nand, "geometry.json"), blob(r));
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        } finally { dmg.delete(); vol.delete(); }
        Files(new File(device, "ready"), new byte[1]);
        p.at(100);
    }
    static void Files(File f, byte[] b) throws IOException { try (FileOutputStream o = new FileOutputStream(f)) { o.write(b); } }
}
