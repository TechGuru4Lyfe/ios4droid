package com.techguru.ios4droid;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

/** The emulator's control socket: fingers, buttons, the ring switch, pause. */
final class Qmp {
    private final LocalSocket sock = new LocalSocket();
    private final ScheduledExecutorService q = Executors.newSingleThreadScheduledExecutor();
    private OutputStream out;
    private final ConcurrentHashMap<String, CompletableFuture<String>> asked = new ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicInteger number = new java.util.concurrent.atomic.AtomicInteger();

    /** A property of the machine set (value not null) or read, and the emulator's answer waited for. Not on the UI thread. */
    String property(String name, String value) throws IOException {
        String id = "a" + number.incrementAndGet();
        CompletableFuture<String> f = new CompletableFuture<>();
        asked.put(id, f);
        send("{\"execute\":\"qom-" + (value == null ? "get" : "set") + "\",\"arguments\":{\"path\":\"/machine\",\"property\":\"" + name + "\""
            + (value == null ? "" : ",\"value\":\"" + value.replace("\n", "\\n") + "\"") + "},\"id\":\"" + id + "\"}");
        String l;
        try { l = f.get(30, TimeUnit.SECONDS); } catch (ExecutionException | TimeoutException | CancellationException | InterruptedException e) { asked.remove(id); throw new IOException("the emulator doesn't answer"); }
        if (l.startsWith("{\"error\"") || l.contains("\"error\": {")) throw new IOException(l.length() > 300 ? l.substring(0, 300) : l);
        int s = l.indexOf("\"return\": \"");
        if (s < 0) return "";
        StringBuilder b = new StringBuilder(l.length());
        for (int i = s + 11; l.charAt(i) != '"'; i++) {
            char c = l.charAt(i);
            if (c == '\\') { c = l.charAt(++i); if (c == 'n') c = '\n'; }
            b.append(c);
        }
        return b.toString();
    }

    Qmp(String path, Process p) {
        q.execute(() -> {
            try {
                for (int i = 0; ; i++) {
                    try { sock.connect(new LocalSocketAddress(path, LocalSocketAddress.Namespace.FILESYSTEM)); break; }
                    catch (IOException e) { if (!p.isAlive() || i > 200) return; Thread.sleep(100); }
                }
                out = sock.getOutputStream();
                InputStream in = sock.getInputStream();
                Thread t = new Thread(() -> {
                    try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 1 << 16)) {
                        for (String l; (l = r.readLine()) != null; ) {
                            int i = l.lastIndexOf("\"id\": \"");
                            if (i < 0) continue;
                            CompletableFuture<String> f = asked.remove(l.substring(i + 7, l.indexOf('"', i + 7)));
                            if (f != null) f.complete(l);
                        }
                    } catch (IOException e) { /* gone */ }
                    for (CompletableFuture<String> f : asked.values()) f.cancel(false);
                }, "qmp");
                t.setDaemon(true);
                t.start();
                write("{\"execute\":\"qmp_capabilities\"}");
            } catch (IOException | InterruptedException e) { /* the process ended */ }
        });
    }

    private void write(String s) {
        if (out == null) return;
        try { out.write((s + "\n").getBytes(StandardCharsets.UTF_8)); } catch (IOException e) { out = null; }
    }
    private void send(String s) { try { q.execute(() -> write(s)); } catch (RejectedExecutionException e) { /* closing */ } }

    /** type: begin, update or end; x and y 0..1 across the screen. */
    void finger(String type, int slot, float x, float y) {
        String a = "{\"type\":\"mtt\",\"data\":{\"slot\":" + slot + ",\"tracking-id\":" + slot + ",\"type\":\"";
        send("{\"execute\":\"input-send-event\",\"arguments\":{\"events\":["
            + a + "data\",\"axis\":\"x\",\"value\":" + (int) (x * 32767) + "}},"
            + a + "data\",\"axis\":\"y\",\"value\":" + (int) (y * 32767) + "}},"
            + a + type + "\",\"axis\":\"x\",\"value\":0}}]}}");
    }
    void set(String property, boolean on) {
        send("{\"execute\":\"qom-set\",\"arguments\":{\"path\":\"/machine\",\"property\":\"" + property + "\",\"value\":" + on + "}}");
    }
    void set(String path, String property, Object value) {
        String v = value instanceof String ? "\"" + ((String) value).replaceAll("[\\\\\"\\p{Cntrl}]", "") + "\"" : value.toString();
        send("{\"execute\":\"qom-set\",\"arguments\":{\"path\":\"" + path + "\",\"property\":\"" + property + "\",\"value\":" + v + "}}");
    }
    private final java.util.concurrent.atomic.AtomicReference<String> motion = new java.util.concurrent.atomic.AtomicReference<>();
    /** Only the newest counts: one that is still waiting is replaced. */
    void motion(String v) {
        if (motion.getAndSet(v) != null) return;
        try { q.execute(() -> { String m = motion.getAndSet(null); if (m != null) write("{\"execute\":\"qom-set\",\"arguments\":{\"path\":\"/machine\",\"property\":\"motion\",\"value\":\"" + m + "\"}}"); }); } catch (RejectedExecutionException e) { /* closing */ }
    }
    /** Volume has no property: the board takes it from the keyboard as Super and - or =. */
    void volume(boolean up, boolean down) {
        String k = "{\"type\":\"key\",\"data\":{\"down\":" + down + ",\"key\":{\"type\":\"qcode\",\"data\":\"", m = k + "meta_l\"}}}", v = k + (up ? "equal" : "minus") + "\"}}}";
        send("{\"execute\":\"input-send-event\",\"arguments\":{\"events\":[" + (down ? m + "," + v : v + "," + m) + "]}}");
    }
    void run(String command) { send("{\"execute\":\"" + command + "\"}"); }
    void close() { q.shutdownNow(); try { sock.close(); } catch (IOException e) { /* already */ } }
}
