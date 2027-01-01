package com.techguru.ios4droid;

import android.content.Context;
import android.graphics.*;
import android.view.*;

/** An original handset around the 640x960 screen: its keys are real keys, its glass takes up to five fingers. */
final class PhoneView extends View {
    static final int HOME = 0, POWER = 1, UP = 2, DOWN = 3, MUTE = 4, KEYS = 5;
    interface Keys { void key(int key, boolean down); void mute(boolean silent); void finger(String type, int slot, float x, float y); }

    private volatile Bitmap frame;
    private volatile String note;
    private final Keys out;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF body = new RectF(), glass = new RectF(), screen = new RectF(), r = new RectF();
    private final RectF[] key = new RectF[KEYS], hit = new RectF[KEYS];
    private static final int WAITS = -2;
    private final int[] owner = new int[16];          // pointer id -> -1 free, 0..4 a key, 100 + slot a finger, WAITS on the frame
    private final float[] fromX = new float[16], fromY = new float[16];      // where a WAITS finger went down; brought to the screen's edge, its first touch
    private final boolean[] pressed = new boolean[KEYS], slot = new boolean[5];
    private boolean silent;
    private Bitmap shell;
    private float u;

    PhoneView(Context c, Keys k) {
        super(c);
        out = k;
        for (int i = 0; i < KEYS; i++) { key[i] = new RectF(); hit[i] = new RectF(); }
        java.util.Arrays.fill(owner, -1);
        setKeepScreenOn(true);
    }
    void show(Bitmap b) { frame = b; postInvalidateOnAnimation(); }
    void note(String s) { note = s; postInvalidateOnAnimation(); }
    boolean silent() { return silent; }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        // in units of the screen's width: body 1.17 wide, bezels above and below
        float bw = 1.17f, side = 0.035f, top = 0.27f, bottom = 0.36f, tall = 1.5f + top + bottom;
        u = Math.min(w / (bw + 2 * side), h / (tall + 0.04f));
        top += Math.max(0, Math.min(0.12f, (h / u - tall - 0.04f) * 0.45f));
        bottom += Math.max(0, Math.min(0.14f, (h / u - tall - 0.04f) * 0.5f));
        tall = 1.5f + top + bottom;
        float x = (w - bw * u) / 2, y = (h - tall * u) / 2;
        body.set(x, y, x + bw * u, y + tall * u);
        glass.set(body);
        glass.inset(0.022f * u, 0.022f * u);
        screen.set(body.centerX() - u / 2, body.top + top * u, body.centerX() + u / 2, body.top + (top + 1.5f) * u);
        float d = side * u, mid = (screen.bottom + body.bottom) / 2;
        key[HOME].set(body.centerX() - 0.19f * u, mid - 0.055f * u, body.centerX() + 0.19f * u, mid + 0.055f * u);
        key[POWER].set(body.right - d * 0.4f, screen.top + 0.10f * u, body.right + d * 0.55f, screen.top + 0.32f * u);
        key[MUTE].set(body.left - d * 0.55f, screen.top + 0.02f * u, body.left + d * 0.4f, screen.top + 0.13f * u);
        key[UP].set(body.left - d * 0.55f, screen.top + 0.22f * u, body.left + d * 0.4f, screen.top + 0.40f * u);
        key[DOWN].set(body.left - d * 0.55f, screen.top + 0.44f * u, body.left + d * 0.4f, screen.top + 0.62f * u);
        for (int i = 0; i < KEYS; i++) {
            hit[i].set(key[i]);
            if (i == HOME) hit[i].inset(-0.12f * u, -0.05f * u);
            else { hit[i].top -= 0.03f * u; hit[i].bottom += 0.03f * u; if (i == POWER) { hit[i].left = screen.right + 1; hit[i].right = w; } else { hit[i].left = 0; hit[i].right = screen.left - 1; } }
        }
        java.util.List<Rect> edges = new java.util.ArrayList<>();      // Android's Back swipe stays off the side keys
        for (int i = POWER; i < KEYS; i++) { Rect q = new Rect(); hit[i].roundOut(q); edges.add(q); }
        setSystemGestureExclusionRects(edges);
        draw(w, h);
    }

    private void tab(Canvas c, RectF k, boolean left) {
        p.setShader(new LinearGradient(k.left, 0, k.right, 0, left ? 0xFF6B4A35 : 0xFFE8B48C, left ? 0xFFE8B48C : 0xFF6B4A35, Shader.TileMode.CLAMP));
        c.drawRoundRect(k, 0.012f * u, 0.012f * u, p);
        p.setShader(null);
    }
    /** The still parts, drawn once. */
    private void draw(int w, int h) {
        shell = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(shell);
        p.setStyle(Paint.Style.FILL);
        for (int i : new int[] { POWER, UP, DOWN }) tab(c, key[i], i != POWER);
        float big = 0.10f * u;
        p.setShader(new LinearGradient(body.left, body.top, body.right, body.bottom, new int[] { 0xFFF3C9A5, 0xFF8A5A3C, 0xFFD79A6E, 0xFF6B4127, 0xFFE9B48C }, null, Shader.TileMode.CLAMP));
        c.drawRoundRect(body, big, big, p);                                         // copper rim
        p.setShader(new LinearGradient(0, body.top, 0, body.bottom, new int[] { 0xFF23272E, 0xFF0B0D10, 0xFF0B0D10, 0xFF1A1D23 }, new float[] { 0, .2f, .8f, 1 }, Shader.TileMode.CLAMP));
        c.drawRoundRect(glass, big * .82f, big * .82f, p);
        c.save();                                                                   // a soft band of light over the glass
        Path clip = new Path();
        clip.addRoundRect(glass, big * .82f, big * .82f, Path.Direction.CW);
        c.clipPath(clip);
        p.setShader(new LinearGradient(glass.left, glass.top, glass.left + 0.8f * u, glass.top + 0.5f * u, 0x26FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawRect(glass, p);
        c.restore();
        p.setShader(null);
        float sy = body.top + (screen.top - body.top) * 0.52f, dot = 0.008f * u;     // speaker: three rows of holes
        p.setColor(0xFF000000);
        for (int row = -1; row <= 1; row++) for (int i = -6 + Math.abs(row); i <= 6 - Math.abs(row); i++) c.drawCircle(body.centerX() + i * 0.027f * u, sy + row * 0.024f * u, dot, p);
        p.setColor(0x33E8B48C);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1, 0.0025f * u));
        for (int row = -1; row <= 1; row++) for (int i = -6 + Math.abs(row); i <= 6 - Math.abs(row); i++) c.drawCircle(body.centerX() + i * 0.027f * u, sy + row * 0.024f * u, dot, p);
        r.set(screen);
        r.inset(-0.006f * u, -0.006f * u);
        p.setColor(0xFF000000);
        p.setStyle(Paint.Style.FILL);
        c.drawRect(r, p);
    }

    @Override protected void onDraw(Canvas c) {
        c.drawColor(0xFF15110E);
        if (shell != null) c.drawBitmap(shell, 0, 0, null);
        // the ring switch: a slider that shows its colour when silent
        tab(c, key[MUTE], true);
        r.set(key[MUTE]);
        r.inset(r.width() * .2f, r.height() * .12f);
        if (silent) r.top = r.centerY() + r.height() * .04f; else r.bottom = r.centerY();
        p.setColor(silent ? 0xFFE0523A : 0xFF2B1D14);
        c.drawRoundRect(r, r.width() / 3, r.width() / 3, p);
        p.setColor(0x66000000);
        for (int i : new int[] { POWER, UP, DOWN }) if (pressed[i]) c.drawRoundRect(key[i], 0.012f * u, 0.012f * u, p);
        // Home: a wide key with a bar of light
        RectF k = key[HOME];
        float rad = k.height() / 2;
        p.setShader(new LinearGradient(0, k.top, 0, k.bottom, pressed[HOME] ? 0xFF07080A : 0xFF2B3038, pressed[HOME] ? 0xFF1A1D23 : 0xFF0E1013, Shader.TileMode.CLAMP));
        c.drawRoundRect(k, rad, rad, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1, 0.005f * u));
        p.setColor(0xFF8A5A3C);
        c.drawRoundRect(k, rad, rad, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(pressed[HOME] ? 0xFFFFE2C8 : 0xFFE8B48C);
        r.set(k.centerX() - 0.055f * u, k.centerY() - 0.006f * u, k.centerX() + 0.055f * u, k.centerY() + 0.006f * u);
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, p);
        Bitmap b = frame;
        if (b != null) c.drawBitmap(b, null, screen, p);
        String s = note;
        if (s != null) {
            p.setColor(0xFFC9BDB2);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(0.042f * u);
            c.drawText(s, screen.centerX(), screen.bottom - 0.09f * u, p);
        }
    }

    private float nx(float x) { return Math.max(0, Math.min(1, (x - screen.left) / screen.width())); }
    private float ny(float y) { return Math.max(0, Math.min(1, (y - screen.top) / screen.height())); }

    private void press(int k, boolean down) {
        pressed[k] = down;
        if (k == MUTE) { if (down) { silent = !silent; out.mute(silent); } } else out.key(k, down);
        performHapticFeedback(down ? HapticFeedbackConstants.VIRTUAL_KEY : HapticFeedbackConstants.VIRTUAL_KEY_RELEASE);
        invalidate();
    }
    private void up(MotionEvent e, int i) {
        int id = e.getPointerId(i);
        if (id >= owner.length) return;
        if (owner[id] < 0) { owner[id] = -1; return; }
        if (owner[id] >= 100) { int s = owner[id] - 100; out.finger("end", s, nx(e.getX(i)), ny(e.getY(i))); slot[s] = false; }
        else press(owner[id], false);
        owner[id] = -1;
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        int i = e.getActionIndex(), id = e.getPointerId(i);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: case MotionEvent.ACTION_POINTER_DOWN:
                if (id >= owner.length) break;
                float x = e.getX(i), y = e.getY(i);
                if (screen.contains(x, y)) {
                    for (int s = 0; s < slot.length; s++) if (!slot[s]) { slot[s] = true; owner[id] = 100 + s; out.finger("begin", s, nx(x), ny(y)); break; }
                } else {
                    owner[id] = WAITS;
                    fromX[id] = x;
                    fromY[id] = y;
                    for (int k = 0; k < KEYS; k++) if (hit[k].contains(x, y) && !pressed[k]) { owner[id] = k; press(k, true); break; }
                }
                break;
            case MotionEvent.ACTION_MOVE:
                for (int n = 0; n < e.getPointerCount(); n++) {
                    int o = e.getPointerId(n) < owner.length ? owner[e.getPointerId(n)] : -1;
                    if (o == WAITS && screen.contains(e.getX(n), e.getY(n)))     // in from the frame: iOS's own edge gestures start so
                        for (int s = 0; s < slot.length; s++) if (!slot[s]) { slot[s] = true; owner[e.getPointerId(n)] = 100 + s; out.finger("begin", s, nx(fromX[e.getPointerId(n)]), ny(fromY[e.getPointerId(n)])); break; }
                    if (o >= 100) out.finger("update", o - 100, nx(e.getX(n)), ny(e.getY(n)));
                }
                break;
            case MotionEvent.ACTION_UP: case MotionEvent.ACTION_POINTER_UP: up(e, i); break;
            case MotionEvent.ACTION_CANCEL: for (int n = 0; n < e.getPointerCount(); n++) up(e, n); break;
        }
        return true;
    }
}
