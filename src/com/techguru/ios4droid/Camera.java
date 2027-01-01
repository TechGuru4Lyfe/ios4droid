package com.techguru.ios4droid;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.ImageFormat;
import android.hardware.camera2.*;
import android.media.*;
import android.os.*;
import android.util.Size;
import java.io.*;
import java.lang.invoke.VarHandle;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.util.Collections;

/** The phone's cameras into the file the emulator's sensors look at (hw/misc/ios_bridge.c has its layout). */
final class Camera {
    static final int MAX = 1600 * 1200 * 3 / 2, SIZE = 64 + 2 * MAX;
    private final Context c;
    private final File file;
    private final HandlerThread thread = new HandlerThread("camera");
    private final Handler h;
    private MappedByteBuffer map;
    private CameraDevice device;
    private ImageReader reader;
    private String now = "off";
    private int serial;

    Camera(Context c, File file) { this.c = c; this.file = file; thread.start(); h = new Handler(thread.getLooper()); }

    /** off, back or front. */
    void use(String side) { h.post(() -> { if (!side.equals(now)) { stop(); now = side; if (!side.equals("off")) open(side.equals("front")); } }); }
    void close() { h.post(this::stop); thread.quitSafely(); }

    private void stop() {
        serial++;
        if (device != null) device.close();
        if (reader != null) reader.close();
        device = null; reader = null;
        if (map != null) map.putInt(0, 0);
    }
    @SuppressLint("MissingPermission") private void open(boolean front) {
        int mine = serial;
        try {
            if (map == null) try (RandomAccessFile f = new RandomAccessFile(file, "rw")) { map = f.getChannel().map(FileChannel.MapMode.READ_WRITE, 0, SIZE); map.order(ByteOrder.LITTLE_ENDIAN); }
            CameraManager m = c.getSystemService(CameraManager.class);
            for (String id : m.getCameraIdList()) {
                CameraCharacteristics k = m.getCameraCharacteristics(id);
                Integer facing = k.get(CameraCharacteristics.LENS_FACING), turned = k.get(CameraCharacteristics.SENSOR_ORIENTATION);
                if (facing == null || facing != (front ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK)) continue;
                Size best = null;
                for (Size s : k.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP).getOutputSizes(ImageFormat.YUV_420_888)) {
                    int w = s.getWidth(), t = s.getHeight();
                    if (w * 3 != t * 4 || w > 1280 || (w | t) % 2 != 0) continue;
                    if (best == null || w > best.getWidth()) best = s;
                }
                if (best == null) best = new Size(640, 480);
                // both of iOS's sensors lie as Android's do at 90 degrees
                boolean over = turned != null && (turned + 270) % 360 == 180;
                reader = ImageReader.newInstance(best.getWidth(), best.getHeight(), ImageFormat.YUV_420_888, 3);
                reader.setOnImageAvailableListener(r -> { try (Image i = r.acquireLatestImage()) { if (i != null && mine == serial) put(i, front, over); } catch (IllegalStateException e) { /* closing */ } }, h);
                m.openCamera(id, new CameraDevice.StateCallback() {
                    @Override public void onOpened(CameraDevice d) { if (mine != serial) { d.close(); return; } device = d; stream(d, mine); }
                    @Override public void onDisconnected(CameraDevice d) { d.close(); }
                    @Override public void onError(CameraDevice d, int e) { d.close(); }
                }, h);
                return;
            }
        } catch (CameraAccessException | IOException | RuntimeException e) { /* black, as with a covered lens */ }
    }
    @SuppressWarnings("deprecation") private void stream(CameraDevice d, int mine) {
        try {
            CaptureRequest.Builder b = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            b.addTarget(reader.getSurface());
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            d.createCaptureSession(Collections.singletonList(reader.getSurface()), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) { if (mine == serial) try { s.setRepeatingRequest(b.build(), null, h); } catch (CameraAccessException | IllegalStateException e) { /* gone */ } }
                @Override public void onConfigureFailed(CameraCaptureSession s) { }
            }, h);
        } catch (CameraAccessException | IllegalStateException e) { /* gone */ }
    }

    private byte[] out = new byte[0], u = new byte[0], v = new byte[0];
    private void put(Image i, boolean front, boolean over) {
        int w = i.getWidth(), t = i.getHeight(), n = w * t;
        if (n * 3 / 2 > MAX) return;
        if (out.length != n * 3 / 2) out = new byte[n * 3 / 2];
        Image.Plane[] p = i.getPlanes();
        ByteBuffer y = p[0].getBuffer();
        for (int r = 0; r < t; r++) { y.position(r * p[0].getRowStride()); y.get(out, r * w, w); }
        ByteBuffer a = p[1].getBuffer(), b = p[2].getBuffer();
        int row = p[1].getRowStride(), step = p[1].getPixelStride(), need = (w / 2 - 1) * step + 1;
        if (u.length != need) { u = new byte[need]; v = new byte[need]; }
        for (int r = 0, o = n; r < t / 2; r++) {
            a.position(r * row); a.get(u, 0, need);
            b.position(r * row); b.get(v, 0, need);
            for (int x = 0, k = 0; x < w / 2; x++, k += step) { out[o++] = u[k]; out[o++] = v[k]; }
        }
        if (over) {
            for (int x = 0, z = n - 1; x < z; x++, z--) { byte q = out[x]; out[x] = out[z]; out[z] = q; }
            for (int x = n, z = out.length - 2; x < z; x += 2, z -= 2) { byte q = out[x], s = out[x + 1]; out[x] = out[z]; out[x + 1] = out[z + 1]; out[z] = q; out[z + 1] = s; }
        }
        int slot = map.getInt(0) == 1 ? 1 : 0;
        map.putInt(4 + 4 * slot, w).putInt(12 + 4 * slot, t).putInt(20 + 4 * slot, front ? 1 : 0);
        map.position(64 + slot * MAX);
        map.put(out);
        VarHandle.releaseFence();
        map.putInt(0, slot + 1);
    }
}
