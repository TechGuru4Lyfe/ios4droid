package com.techguru.ios4droid;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.*;
import android.content.pm.PackageManager;
import android.hardware.*;
import android.location.*;
import android.media.*;
import android.net.*;
import android.net.wifi.WifiManager;
import android.os.*;
import android.system.*;
import android.telephony.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * The phone's own hardware as the iPhone's: battery, radios, motion, position, vibration, microphone and camera.
 * What the phone says goes to the emulator over its control socket; what iOS switches on comes back through a pipe.
 */
final class Link {
    interface Asker { void ask(String permission); void network(); }
    static final String MODEM = "/machine/baseband-modem";

    private final Context c;
    private final Qmp q;
    private final Asker asker;
    private final File run;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Map<String, Object> told = new HashMap<>();
    private final Camera camera;
    private final Places places;
    private volatile boolean on;
    private volatile String wantCamera = "off";
    private volatile boolean wantMic, done;
    private Mic mic;

    Link(Context c, File run, Qmp q, Asker asker) {
        this.c = c; this.run = run; this.q = q; this.asker = asker;
        camera = new Camera(c, new File(run, "cam"));
        places = new Places();
    }

    /** Before the emulator starts: the pipes it opens. */
    static void prepare(File run) throws ErrnoException, IOException {
        Os.mkfifo(run + "/ev", 0600);
        Os.mkfifo(run + "/mic", 0600);
        try (RandomAccessFile f = new RandomAccessFile(new File(run, "cam"), "rw")) { f.setLength(Camera.SIZE); }
    }
    static boolean may(Context c, String p) { return c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    private void tell(String path, String property, Object value) {
        if (!value.equals(told.put(path + property, value))) q.set(path, property, value);
    }

    // ---- battery

    static Intent battery(Context c) { return c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)); }
    static int level(Intent i) {
        int l = i == null ? -1 : i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), s = i == null ? 0 : i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        return l < 0 || s <= 0 ? 80 : Math.max(0, Math.min(100, Math.round(l * 100f / s)));
    }
    static boolean plugged(Intent i) { return i != null && i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0; }
    private final BroadcastReceiver battery = new BroadcastReceiver() {
        @Override public void onReceive(Context x, Intent i) {
            tell("/machine", "battery-level", level(i));
            tell("/machine", "usb-cable", plugged(i));
        }
    };

    // ---- the mobile network: bars, name, service

    private TelephonyManager tel;
    private Object telListener;
    private int bars = -1;
    private boolean service = true;

    /** Android's 0..4 as the level iOS 4.0 draws 1, 2, 3, 4 and 5 bars for. */
    private static final int[] DBM = { -104, -96, -92, -88, -70 };
    private void cell() {
        if (tel == null) return;
        String name = tel.getNetworkOperatorName();
        if (name == null || name.isEmpty()) name = "TechGuru";
        boolean news = false;
        if (bars >= 0) { Integer d = DBM[Math.min(4, bars)]; news = !d.equals(told.get(MODEM + "signal-dbm")); tell(MODEM, "signal-dbm", d); }
        tell(MODEM, "registered", service);
        if (news) told.remove(MODEM + "carrier");             // iOS reads the level again only when the network's name comes anew
        tell(MODEM, "carrier", name);
    }
    private void strength(SignalStrength s) { bars = s.getLevel(); cell(); }
    private void state(ServiceState s) { service = s.getState() == ServiceState.STATE_IN_SERVICE; cell(); }

    private static final class Modern extends TelephonyCallback implements TelephonyCallback.SignalStrengthsListener {
        final Link l;
        Modern(Link l) { this.l = l; }
        @Override public void onSignalStrengthsChanged(SignalStrength s) { l.strength(s); }
    }
    private static final class ModernState extends TelephonyCallback implements TelephonyCallback.ServiceStateListener {
        final Link l;
        ModernState(Link l) { this.l = l; }
        @Override public void onServiceStateChanged(ServiceState s) { l.state(s); }
    }
    private Object telListener2;
    @SuppressWarnings("deprecation") private void listenCell(boolean listen) {
        try {
            if (tel == null) tel = c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEPHONY) ? c.getSystemService(TelephonyManager.class) : null;
            if (tel == null) return;
            if (Build.VERSION.SDK_INT >= 31) {
                if (listen) {
                    tel.registerTelephonyCallback(c.getMainExecutor(), (Modern) (telListener = new Modern(this)));
                    try { tel.registerTelephonyCallback(c.getMainExecutor(), (ModernState) (telListener2 = new ModernState(this))); } catch (SecurityException e) { telListener2 = null; }
                } else {
                    if (telListener != null) tel.unregisterTelephonyCallback((TelephonyCallback) telListener);
                    if (telListener2 != null) tel.unregisterTelephonyCallback((TelephonyCallback) telListener2);
                    telListener = telListener2 = null;
                }
            } else {
                if (telListener == null) telListener = new PhoneStateListener() {
                    @Override public void onSignalStrengthsChanged(SignalStrength s) { strength(s); }
                    @Override public void onServiceStateChanged(ServiceState s) { state(s); }
                };
                tel.listen((PhoneStateListener) telListener, listen ? PhoneStateListener.LISTEN_SIGNAL_STRENGTHS | PhoneStateListener.LISTEN_SERVICE_STATE : PhoneStateListener.LISTEN_NONE);
            }
        } catch (RuntimeException e) { /* no telephony to listen to */ }
    }

    // ---- Wi-Fi: on it, iOS is on it too, as strongly; off it, iOS uses its mobile data

    private ConnectivityManager net;
    private boolean wifi = true;
    private final ConnectivityManager.NetworkCallback netCallback = new ConnectivityManager.NetworkCallback() {
        @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities k) {
            boolean w = k.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || !k.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
            h.post(() -> wifi(w));
        }
        @Override public void onLinkPropertiesChanged(Network n, LinkProperties l) { h.post(asker::network); }
        @Override public void onLost(Network n) { h.post(() -> wifi(false)); }
    };
    private void wifi(boolean w) { wifi = w; if (on) { rssi(); tell("/machine", "wifi-up", w); } }
    @SuppressWarnings("deprecation") private void rssi() {
        try {
            int r = c.getSystemService(WifiManager.class).getConnectionInfo().getRssi();
            if (wifi && r > -127 && r < 0) tell("/machine", "wifi-rssi", r);
        } catch (RuntimeException e) { /* none */ }
    }
    private final Runnable poll = new Runnable() { @Override public void run() { if (on) { rssi(); h.postDelayed(this, 5000); } } };
    /** The network's name, which Android tells only with the location permission. */
    @SuppressWarnings("deprecation") static String ssid(Context c) {
        try {
            String s = c.getSystemService(WifiManager.class).getConnectionInfo().getSSID();
            if (s != null && s.length() > 2 && s.startsWith("\"") && s.endsWith("\"")) {
                s = s.substring(1, s.length() - 1);
                if (s.getBytes(StandardCharsets.UTF_8).length <= 32) return s;
            }
        } catch (RuntimeException e) { /* none */ }
        return "iOS4Droid";
    }

    // ---- motion: Android's axes are iOS's; its accelerometer counts the other way, in m/s2

    private final float[] acc = { 0, 9.8f, 0 }, gyro = new float[3], turn = new float[9];
    private final float[] north = { 0, 0, -1 };
    private long sent;
    private final SensorEventListener motion = new SensorEventListener() {
        @Override public void onAccuracyChanged(Sensor s, int a) { }
        @Override public void onSensorChanged(SensorEvent e) {
            switch (e.sensor.getType()) {
                case Sensor.TYPE_GYROSCOPE: System.arraycopy(e.values, 0, gyro, 0, 3); return;
                case Sensor.TYPE_ROTATION_VECTOR: case Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR:
                    SensorManager.getRotationMatrixFromVector(turn, e.values);
                    System.arraycopy(turn, 3, north, 0, 3);
                    return;
                default: System.arraycopy(e.values, 0, acc, 0, 3);
            }
            if (e.timestamp - sent < 28_000_000) return;
            sent = e.timestamp;
            StringBuilder b = new StringBuilder();
            for (float v : acc) b.append(-v / 9.80665f).append(' ');
            for (float v : gyro) b.append(v).append(' ');
            for (float v : north) b.append(v).append(' ');
            q.motion(b.toString().trim());
        }
    };

    // ---- position: iOS asks its location server, which here is this

    private final class Places implements LocationListener {
        volatile Location now;
        Location given;
        int ap;
        LocalServerSocket server;
        LocalSocket bound;

        void serve() {
            try {
                bound = new LocalSocket();
                bound.bind(new LocalSocketAddress(run + "/loc", LocalSocketAddress.Namespace.FILESYSTEM));
                server = new LocalServerSocket(bound.getFileDescriptor());
            } catch (IOException e) { return; }
            Thread t = new Thread(() -> {
                try { while (!done) { LocalSocket s = server.accept(); Thread x = new Thread(() -> answer(s), "location"); x.setDaemon(true); x.start(); } } catch (IOException e) { /* closed */ }
            }, "places");
            t.setDaemon(true);
            t.start();
        }
        void answer(LocalSocket s) {
            try (LocalSocket k = s) {
                DataInputStream in = new DataInputStream(new BufferedInputStream(k.getInputStream()));
                for (;;) {
                    int n = 0;
                    boolean last = false;                      // iOS 5 waits for the end of the connection
                    for (String l; !(l = line(in).toLowerCase(Locale.ROOT)).isEmpty(); ) {
                        if (l.startsWith("content-length:")) n = Integer.parseInt(l.substring(15).trim());
                        else if (l.startsWith("connection:")) last = l.contains("close");
                    }
                    if (n < 0 || n > 1 << 20) return;
                    byte[] b = new byte[n];
                    in.readFully(b);
                    for (int i = 0; now == null && i < 16; i++) Thread.sleep(500);
                    Location p = now;
                    byte[] a;
                    try { a = Als.answer(b, p != null, p == null ? 0 : p.getLatitude(), p == null ? 0 : p.getLongitude(), p == null ? 0 : p.getAccuracy()); } catch (RuntimeException e) { return; }
                    k.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/x-www-form-urlencoded\r\nContent-Length: " + a.length + (last ? "\r\nConnection: close" : "") + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    k.getOutputStream().write(a);
                    if (p != null) h.post(() -> { if (given == null) given = p; });
                    if (last) return;
                }
            } catch (IOException | InterruptedException | NumberFormatException e) { /* the connection ended */ }
        }
        private String line(DataInputStream in) throws IOException {
            StringBuilder b = new StringBuilder();
            for (int x; (x = in.readUnsignedByte()) != '\n'; ) { if (x != '\r') b.append((char) x); if (b.length() > 8192) throw new IOException("line"); }
            return b.toString();
        }
        @SuppressLint("MissingPermission") void listen(boolean yes) {
            LocationManager m = c.getSystemService(LocationManager.class);
            try {
                m.removeUpdates(this);
                if (!yes || !may(c, Manifest.permission.ACCESS_COARSE_LOCATION)) return;
                List<String> all = m.getAllProviders();
                for (String p : Build.VERSION.SDK_INT >= 31 && all.contains(LocationManager.FUSED_PROVIDER) ? new String[] { LocationManager.FUSED_PROVIDER } : new String[] { LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER }) {
                    if (!all.contains(p)) continue;
                    try {
                        Location l = m.getLastKnownLocation(p);
                        if (l != null && (now == null || l.getTime() > now.getTime())) now = l;
                        m.requestLocationUpdates(p, 10000, 20, this, Looper.getMainLooper());
                    } catch (SecurityException e) { /* only the coarse one is allowed */ }
                }
            } catch (RuntimeException e) { /* no location service */ }
        }
        @Override public void onLocationChanged(Location l) {
            now = l;
            // iOS remembers where an access point is, so a new place needs a new one
            if (given == null || given.distanceTo(l) < Math.max(30, l.getAccuracy())) return;
            given = l;
            ap = (ap + 1) & 0xffff;
            tell("/machine", "wifi-bssid", String.format(Locale.ROOT, "02:%02x:%02x:%02x:%02x:%02x", 0x10 + (int) (Math.random() * 200), (int) (Math.random() * 256), (int) (Math.random() * 256), ap >> 8, ap & 255));
        }
        @Override public void onProviderEnabled(String p) { }
        @Override public void onProviderDisabled(String p) { }
        @Override public void onStatusChanged(String p, int s, Bundle b) { }
        void close() { listen(false); try { if (server != null) server.close(); if (bound != null) bound.close(); } catch (IOException e) { /* closed */ } }
    }

    // ---- what iOS switches on

    private void events() {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(new File(run, "ev")), StandardCharsets.US_ASCII))) {
            for (String l; !done && (l = r.readLine()) != null; ) { String x = l; h.post(() -> event(x)); }
        } catch (IOException e) { /* the emulator ended */ }
    }
    @SuppressLint("MissingPermission") private void event(String l) {
        if (done) return;
        if (l.startsWith("vib ")) {
            try {
                Vibrator v = c.getSystemService(Vibrator.class);
                if (l.endsWith("1") && on) v.vibrate(VibrationEffect.createOneShot(5000, VibrationEffect.DEFAULT_AMPLITUDE)); else v.cancel();
            } catch (RuntimeException e) { /* none */ }
        } else if (l.startsWith("cam ")) {
            wantCamera = l.substring(4);
            if (!wantCamera.equals("off") && !may(c, Manifest.permission.CAMERA)) asker.ask(Manifest.permission.CAMERA);
            use();
        } else if (l.startsWith("mic ")) {
            wantMic = l.endsWith("1");
            if (wantMic && !may(c, Manifest.permission.RECORD_AUDIO)) asker.ask(Manifest.permission.RECORD_AUDIO);
            use();
        }
    }
    /** The camera and the microphone are open only while iOS has them on and the app is in front. */
    private void use() {
        camera.use(on && may(c, Manifest.permission.CAMERA) ? wantCamera : "off");
        boolean m = on && wantMic && may(c, Manifest.permission.RECORD_AUDIO);
        if (m && mic == null) (mic = new Mic(new File(run, "mic"))).start();
        else if (!m && mic != null) { mic.stop = true; mic = null; }
    }
    void allowed() { if (on) { places.listen(true); use(); } }

    private static final class Mic extends Thread {
        final File pipe;
        volatile boolean stop;
        Mic(File pipe) { super("microphone"); this.pipe = pipe; setDaemon(true); }
        @SuppressLint("MissingPermission") @Override public void run() {
            AudioRecord a = null;
            FileDescriptor f = null;
            try {
                f = Os.open(pipe.getPath(), OsConstants.O_RDWR | OsConstants.O_NONBLOCK, 0);
                int min = AudioRecord.getMinBufferSize(44100, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                a = new AudioRecord(MediaRecorder.AudioSource.MIC, 44100, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 8820));
                a.startRecording();
                byte[] b = new byte[1764];
                for (int n; !stop && (n = a.read(b, 0, b.length)) > 0; )
                    try { Os.write(f, b, 0, n); } catch (ErrnoException e) { if (e.errno != OsConstants.EAGAIN) throw e; }   // behind: drop it
            } catch (ErrnoException | RuntimeException | InterruptedIOException e) { /* silence */ }
            finally {
                if (a != null) a.release();
                if (f != null) try { Os.close(f); } catch (ErrnoException e) { /* closed */ }
            }
        }
    }

    // ---- life

    /** As the emulator starts. */
    void start() {
        places.serve();
        Thread t = new Thread(this::events, "events");
        t.setDaemon(true);
        t.start();
        net = c.getSystemService(ConnectivityManager.class);
    }
    /** In front or not. */
    void active(boolean yes) {
        if (yes == on || done && yes) return;
        on = yes;
        SensorManager s = c.getSystemService(SensorManager.class);
        if (yes) {
            c.registerReceiver(battery, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            listenCell(true);
            NetworkCapabilities k = net.getNetworkCapabilities(net.getActiveNetwork());
            wifi(k != null && (k.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || !k.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)));
            net.registerDefaultNetworkCallback(netCallback);
            h.postDelayed(poll, 5000);
            Sensor turned = s.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
            if (turned == null) turned = s.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR);
            for (Sensor x : new Sensor[] { s.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), s.getDefaultSensor(Sensor.TYPE_GYROSCOPE), turned })
                if (x != null) s.registerListener(motion, x, 20000);
        } else {
            c.unregisterReceiver(battery);
            listenCell(false);
            try { net.unregisterNetworkCallback(netCallback); } catch (IllegalArgumentException e) { /* wasn't */ }
            h.removeCallbacks(poll);
            s.unregisterListener(motion);
            try { c.getSystemService(Vibrator.class).cancel(); } catch (RuntimeException e) { /* none */ }
        }
        places.listen(yes);
        use();
    }
    void close() {
        active(false);
        done = true;
        places.close();
        camera.close();
    }
}
