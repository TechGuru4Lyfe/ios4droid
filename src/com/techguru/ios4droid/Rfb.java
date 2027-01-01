package com.techguru.ios4droid;

import android.graphics.Bitmap;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** The emulator's screen: a small RFB (VNC) client on a private socket file. */
final class Rfb {
    interface Listener { void frame(Bitmap b); void closed(); }

    private final LocalSocket sock = new LocalSocket();
    private DataInputStream in;
    private OutputStream out;
    private volatile boolean closed;

    void run(String path, Process p, Listener l) {
        try {
            for (int i = 0; ; i++) {
                try { sock.connect(new LocalSocketAddress(path, LocalSocketAddress.Namespace.FILESYSTEM)); break; }
                catch (IOException e) {
                    if (closed || !p.isAlive() || i > 200) throw e;
                    Thread.sleep(100);
                }
            }
            in = new DataInputStream(new BufferedInputStream(sock.getInputStream(), 1 << 16));
            out = sock.getOutputStream();
            in.readFully(new byte[12]);
            out.write("RFB 003.008\n".getBytes("US-ASCII"));
            in.readFully(new byte[in.readUnsignedByte()]);
            out.write(1);                                  // no authentication: the socket is this app's alone
            if (in.readInt() != 0) throw new IOException("refused");
            out.write(1);
            int w = in.readUnsignedShort(), h = in.readUnsignedShort();
            in.readFully(new byte[16]);
            in.readFully(new byte[in.readInt()]);
            // 32 bits, little endian, red in the low byte: a Bitmap's ARGB_8888 bytes
            out.write(new byte[] { 0, 0, 0, 0, 32, 24, 0, 1, 0, (byte) 255, 0, (byte) 255, 0, (byte) 255, 0, 8, 16, 0, 0, 0 });
            ByteBuffer enc = ByteBuffer.allocate(16);
            enc.put((byte) 2).put((byte) 0).putShort((short) 3).putInt(0).putInt(-223).putInt(-257);
            out.write(enc.array());
            int[] px = new int[w * h];
            request(false, w, h);
            byte[] row = new byte[0];
            while (!closed) {
                int t = in.readUnsignedByte();
                if (t == 0) {
                    in.readUnsignedByte();
                    for (int n = in.readUnsignedShort(); n > 0; n--) {
                        int x = in.readUnsignedShort(), y = in.readUnsignedShort(), rw = in.readUnsignedShort(), rh = in.readUnsignedShort();
                        int e = in.readInt();
                        if (e == 0) {
                            if (row.length < rw * 4) row = new byte[rw * 4];
                            ByteBuffer b = ByteBuffer.wrap(row).order(ByteOrder.LITTLE_ENDIAN);
                            for (int j = 0; j < rh; j++) {
                                in.readFully(row, 0, rw * 4);
                                for (int i = 0; i < rw; i++) {
                                    int c = b.getInt(i * 4);       // 0x00BBGGRR
                                    px[(y + j) * w + x + i] = 0xFF000000 | (c & 255) << 16 | c & 0xFF00 | c >> 16 & 255;
                                }
                            }
                        } else if (e == -223) {
                            w = rw; h = rh; px = new int[w * h];
                        }
                    }
                    l.frame(Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888));
                    request(true, w, h);
                } else if (t == 2) {
                    continue;
                } else if (t == 3) {
                    in.readFully(new byte[3]);
                    in.readFully(new byte[in.readInt()]);
                } else throw new IOException("message " + t);
            }
        } catch (IOException | InterruptedException | RuntimeException e) {
            // the process ended or stop() closed the socket
        } finally {
            close();
            l.closed();
        }
    }

    private void request(boolean incremental, int w, int h) throws IOException {
        byte[] m = { 3, (byte) (incremental ? 1 : 0), 0, 0, 0, 0, (byte) (w >> 8), (byte) w, (byte) (h >> 8), (byte) h };
        synchronized (this) { out.write(m); }
    }

    void close() {
        closed = true;
        try { sock.close(); } catch (IOException e) { /* already */ }
    }
}
