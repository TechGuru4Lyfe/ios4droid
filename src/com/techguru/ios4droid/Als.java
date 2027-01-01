package com.techguru.ios4droid;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

/** Apple's location service as iOS 4's locationd asks it: where are these access points and cells? All are here. */
final class Als {
    private final byte[] b;
    private int at;
    private final int end;
    private Als(byte[] b, int at, int end) { this.b = b; this.at = at; this.end = end; }

    private long varint() {
        long v = 0;
        for (int s = 0; s < 64; s += 7) { byte x = b[at++]; v |= (long) (x & 127) << s; if (x >= 0) return v; }
        throw new IllegalArgumentException("varint");
    }
    private static void varint(ByteArrayOutputStream o, long v) {
        for (; (v & ~127L) != 0; v >>>= 7) o.write((int) (v & 127 | 128));
        o.write((int) v);
    }
    private static void field(ByteArrayOutputStream o, int n, byte[] v, int from, int len) { varint(o, n << 3 | 2); varint(o, len); o.write(v, from, len); }

    /** Request: u16 version, three u16-counted strings, u32 type, u32 length, the message {1: cell, 2: access point {1: its address}}. */
    static byte[] answer(byte[] q, boolean known, double lat, double lon, double accuracy) {
        ByteBuffer r = ByteBuffer.wrap(q);
        r.getShort();
        for (int i = 0; i < 3; i++) { int n = r.getShort() & 0xffff; r.position(r.position() + n); }
        r.getInt();
        int n = r.getInt();
        if (n < 0 || n > r.remaining()) throw new IllegalArgumentException("length");
        ByteArrayOutputStream here = new ByteArrayOutputStream(), m = new ByteArrayOutputStream();
        varint(here, 8); varint(here, Math.round(lat * 1e8));
        varint(here, 16); varint(here, Math.round(lon * 1e8));
        varint(here, 24); varint(here, Math.max(5, Math.round(accuracy)));
        byte[] loc = here.toByteArray();
        Als a = new Als(q, r.position(), r.position() + n);
        while (known && a.at < a.end) {
            long k = a.varint();
            if ((k & 7) == 0) { a.varint(); continue; }
            if ((k & 7) != 2) throw new IllegalArgumentException("wire");
            int len = (int) a.varint(), from = a.at, f = (int) (k >> 3);
            if (len < 0 || len > a.end - from) throw new IllegalArgumentException("field");
            a.at += len;
            if (f != 1 && f != 2) continue;
            ByteArrayOutputStream e = new ByteArrayOutputStream();
            e.write(q, from, len);
            field(e, f == 1 ? 5 : 2, loc, 0, loc.length);
            field(m, f, e.toByteArray(), 0, e.size());
        }
        return ByteBuffer.allocate(10 + m.size()).putShort((short) 1).putInt(1).putInt(m.size()).put(m.toByteArray()).array();
    }
}
