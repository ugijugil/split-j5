package id.petaj5;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.util.Log;
import android.view.MotionEvent;
import android.view.Surface;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Satu sambungan ke HP: mengirim PhoneServer, menampilkan gambarnya, dan meneruskan sentuhan. */
final class Session {
    interface Listener {
        void status(String text);
        void playing();
        /** portClosed: HP menolak port ADB, misalnya karena baru di-restart. */
        void ended(String reason, boolean portClosed);
    }

    private static final String TAG = "PetaJ5", REMOTE = "/data/local/tmp/peta-j5.apk";
    private static final int PORT = 5555, DPI = 320, FPS = 60, BITRATE = 4_000_000, IDLE_MS = 6000;

    private final Context ctx;
    private final String host;
    private final Surface surface;
    private final int width, height;
    private final Listener listener;
    private final ArrayDeque<byte[]> queue = new ArrayDeque<>();
    private boolean lastIsMove;
    private volatile boolean closed, playing;
    private volatile AdbClient adb;
    private volatile String phoneError;
    private volatile Socket video;
    private MediaCodec codec;
    private Thread main, renderer;

    Session(Context ctx, String host, Surface surface, int width, int height, Listener listener) {
        this.ctx = ctx; this.host = host; this.surface = surface;
        this.width = width; this.height = height; this.listener = listener;
    }

    void start() { main = new Thread(this::run, "sesi"); main.start(); }

    /** Menunggu sebentar supaya decoder berhenti sebelum Surface dilepas sistem. */
    void close() {
        closed = true;
        AdbClient a = adb;
        if (a != null) a.close();
        closeVideo();
        synchronized (queue) { queue.notifyAll(); }
        try { main.join(1500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    // ---- sentuhan ----

    void touch(MotionEvent e, int viewW, int viewH) {
        int n = e.getPointerCount();
        if (!playing || n > Wire.MAX_FINGERS) return;
        int[] id = new int[n];
        float[] x = new float[n], y = new float[n];
        for (int i = 0; i < n; i++) { id[i] = e.getPointerId(i); x[i] = e.getX(i) / viewW; y[i] = e.getY(i) / viewH; }
        put(new Wire.Touch(e.getAction(), id, x, y).encode(), e.getActionMasked() == MotionEvent.ACTION_MOVE);
    }

    void back() { if (playing) put(new byte[]{Wire.BACK}, false); }

    private void put(byte[] msg, boolean move) {
        synchronized (queue) {
            // Bila jaringan lambat, cukup kirim posisi geser terakhir.
            if (move && lastIsMove && !queue.isEmpty()) queue.removeLast();
            queue.addLast(msg);
            lastIsMove = move;
            queue.notifyAll();
        }
    }

    private void writeLoop(OutputStream out) {
        long pinged = 0;
        try {
            while (!closed) {
                byte[] msg;
                synchronized (queue) {
                    if (queue.isEmpty()) queue.wait(1000);
                    msg = queue.isEmpty() ? null : queue.removeFirst();
                }
                if (msg != null) out.write(msg);
                long now = System.nanoTime();
                if (now - pinged > 900_000_000L) { out.write(Wire.ping(now)); pinged = now; }
            }
        } catch (IOException | InterruptedException e) { closeVideo(); }
    }

    // ---- sambungan ----

    private void run() {
        String reason;
        boolean portClosed = false;
        try {
            KeyPair key = key(ctx);
            listener.status("Menyambung ke HP " + host + "…");
            push(key);
            if (closed) return;
            listener.status("Membuka Google Maps…");
            AdbClient a = open(key);
            Socket v = connectVideo(a);
            OutputStream vo = v.getOutputStream();
            new Thread(() -> writeLoop(vo), "kirim").start();
            Wire.Parser p = new Wire.Parser(new Wire.Frames() {
                @Override public void size(int w, int h) throws IOException { if (w > 0) startDecoder(w, h); }
                @Override public void frame(int kind, byte[] d) throws IOException {
                    if (kind == Wire.ERROR) { phoneError = new String(d, StandardCharsets.UTF_8); throw new IOException(phoneError); }
                    if (kind == Wire.PONG) { stats.rtt(System.nanoTime() - ByteBuffer.wrap(d).getLong()); return; }
                    stats.bytes += d.length;
                    decode(kind, d);
                }
            });
            InputStream vi = v.getInputStream();
            byte[] buf = new byte[64 * 1024];
            for (int n; (n = vi.read(buf)) >= 0; ) p.feed(Arrays.copyOf(buf, n));
            reason = "HP menghentikan pengiriman layar";
        } catch (ConnectException | NoRouteToHostException e) {
            portClosed = !playing;
            reason = "HP tidak menerima sambungan. Periksa hotspot dan alamat IP.\nKalau HP baru di-restart, colokkan ke port USB mobil.";
        } catch (SocketTimeoutException e) {
            reason = playing ? "Sambungan ke HP terputus" : "HP tidak menjawab. Periksa alamat IP dan izin debugging di layar HP.";
        } catch (Exception e) {
            Log.w(TAG, "sesi", e);
            reason = phoneError != null ? phoneError : playing ? "Sambungan ke HP terputus" : "Gagal: " + e.getMessage();
        } finally {
            boolean me = closed;
            closed = true;
            AdbClient a = adb;
            if (a != null) a.close();
            closeVideo();
            stopDecoder();
            closed = me;
        }
        if (!closed) { closed = true; listener.ended(reason, portClosed); }
    }

    /** Menjalankan pengirim lewat ADB, lalu membuka sambungan TCP langsung dengan token yang diberikannya. */
    private Socket connectVideo(AdbClient a) throws Exception {
        ByteArrayOutputStream hello = new ByteArrayOutputStream();
        CountDownLatch ready = new CountDownLatch(1);
        int size = 8 + Wire.TOKEN;
        new Thread(() -> {
            try {
                a.exec("export CLASSPATH=" + REMOTE + "; exec app_process / id.petaj5.PhoneServer " + width + " " + height + " " + DPI
                        + " " + FPS + " " + BITRATE + " 2>/dev/null", 0, b -> {
                    synchronized (hello) { hello.write(b); if (hello.size() >= size && ByteBuffer.wrap(hello.toByteArray()).getInt(4) != 0) ready.countDown(); }
                });
            } catch (IOException e) { Log.i(TAG, "adb: " + e.getMessage()); }
            ready.countDown();
            if (video != null) closeVideo();
        }, "adb").start();
        if (!ready.await(10, TimeUnit.SECONDS)) throw new SocketTimeoutException();
        byte[] h;
        synchronized (hello) { h = hello.toByteArray(); }
        ByteBuffer b = ByteBuffer.wrap(h);
        if (h.length < size || b.getInt() != Wire.MAGIC) throw new IOException("HP tidak menjalankan pengirim layar");
        int port = b.getInt();
        if (port == 0) { phoneError = new String(h, size, h.length - size, StandardCharsets.UTF_8); throw new IOException(phoneError); }
        Socket v = new Socket();
        video = v;
        v.setTcpNoDelay(true);
        v.setSoTimeout(IDLE_MS);
        v.connect(new InetSocketAddress(host, port), 5000);
        if (closed) { v.close(); throw new IOException("dibatalkan"); }
        v.getOutputStream().write(h, 8, Wire.TOKEN);
        return v;
    }

    private void closeVideo() {
        Socket v = video;
        if (v != null) try { v.close(); } catch (IOException ignored) { }
    }

    /** Ringkasan tiap 5 detik di logcat, untuk mencari sumber jeda. */
    private static final class Stats {
        long bytes;
        private long since = System.nanoTime(), decode, rtt, rttMax;
        private int shown, dropped, pings;

        synchronized void rtt(long ns) { rtt += ns; rttMax = Math.max(rttMax, ns); pings++; }
        synchronized void frame(long ptsUs, boolean show) {
            long now = System.nanoTime();
            decode += now / 1000 - ptsUs;
            if (show) shown++; else dropped++;
            long ms = (now - since) / 1_000_000;
            if (ms < 5000) return;
            Log.i(TAG, "terima " + shown * 1000L / ms + " fps (" + dropped + " dilewati), " + bytes * 8 / ms + " kbit/s, decoder "
                    + decode / (shown + dropped) / 1000 + " ms, bolak-balik " + (pings == 0 ? -1 : rtt / pings / 1_000_000) + " ms, maks " + rttMax / 1_000_000 + " ms");
            since = now; bytes = decode = rtt = rttMax = 0; shown = dropped = pings = 0;
        }
    }
    private final Stats stats = new Stats();

    private AdbClient open(KeyPair key) throws Exception {
        AdbClient a = new AdbClient(host, PORT, 5000);
        adb = a;
        if (closed) { a.close(); throw new IOException("dibatalkan"); }
        a.connect(key, "petaj5@headunit", () -> listener.status("Ketuk “Izinkan” di layar HP, centang “Selalu izinkan”."));
        return a;
    }

    /** Menyalin APK ini ke folder sementara HP; PhoneServer dijalankan dari sana, tanpa pemasangan. */
    private void push(KeyPair key) throws Exception {
        byte[] apk = Files.readAllBytes(new File(ctx.getPackageCodePath()).toPath());
        AdbClient a = open(key);
        StringBuilder reply = new StringBuilder();
        Thread w = new Thread(() -> { try { a.write(apk); } catch (IOException e) { Log.w(TAG, "salin", e); } }, "salin");
        w.start();
        a.exec("head -c " + apk.length + " > " + REMOTE + " && wc -c < " + REMOTE, 10_000,
                b -> reply.append(new String(b, StandardCharsets.UTF_8)));
        a.close();
        if (!reply.toString().trim().equals(String.valueOf(apk.length))) throw new IOException("penyalinan ke HP gagal " + reply);
    }

    /** Meminta HP di ujung kabel membuka port ADB jaringan, seperti "adb tcpip 5555". */
    static void openPort(Context ctx, AdbClient.Link link, Runnable onPrompt) throws Exception {
        AdbClient a = new AdbClient(link, 5000, false);
        try {
            a.connect(key(ctx), "petaj5@headunit", onPrompt);
            // adbd langsung memulai ulang dirinya, jadi balasannya bisa terpotong. Hasilnya dibuktikan oleh sambungan berikutnya.
            try { Log.i(TAG, "usb: " + a.service("tcpip:" + PORT).trim()); } catch (IOException e) { Log.i(TAG, "usb: " + e.getMessage()); }
        } finally { a.close(); }
    }

    private static synchronized KeyPair key(Context ctx) throws Exception {
        File priv = new File(ctx.getFilesDir(), "adb.key"), pub = new File(ctx.getFilesDir(), "adb.pub");
        if (priv.exists() && pub.exists()) {
            KeyFactory f = KeyFactory.getInstance("RSA");
            return new KeyPair(f.generatePublic(new X509EncodedKeySpec(Files.readAllBytes(pub.toPath()))),
                    f.generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(priv.toPath()))));
        }
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair k = g.generateKeyPair();
        Files.write(priv.toPath(), k.getPrivate().getEncoded());
        Files.write(pub.toPath(), k.getPublic().getEncoded());
        return k;
    }

    // ---- gambar ----

    private void startDecoder(int w, int h) throws IOException {
        if (closed) throw new IOException("dibatalkan");
        MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h);
        f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
        f.setInteger(MediaFormat.KEY_PRIORITY, 0);
        MediaCodec c = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        codec = c;
        c.configure(f, surface, null, 0);
        c.start();
        Log.i(TAG, "decoder " + c.getName() + " " + w + "x" + h);
        renderer = new Thread(() -> {
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            try {
                while (!closed) {
                    int i = c.dequeueOutputBuffer(info, 100_000);
                    if (i < 0) continue;
                    // Bila beberapa gambar sudah siap, hanya yang terbaru yang ditampilkan.
                    long pts = info.presentationTimeUs;
                    for (int next; (next = c.dequeueOutputBuffer(info, 0)) != MediaCodec.INFO_TRY_AGAIN_LATER; ) {
                        if (next < 0) continue;
                        c.releaseOutputBuffer(i, false);
                        stats.frame(pts, false);
                        i = next;
                        pts = info.presentationTimeUs;
                    }
                    c.releaseOutputBuffer(i, true);
                    stats.frame(pts, true);
                    if (!playing) { playing = true; listener.playing(); }
                }
            } catch (IllegalStateException e) {
                if (!closed) { Log.w(TAG, "decoder", e); closeVideo(); }
            }
        }, "gambar");
        renderer.start();
    }

    private void decode(int kind, byte[] d) throws IOException {
        MediaCodec c = codec;
        if (c == null) throw new IOException("ukuran layar belum diterima");
        int i;
        do {
            if (closed) throw new IOException("dibatalkan");
            i = c.dequeueInputBuffer(100_000);
        } while (i < 0);
        ByteBuffer b = c.getInputBuffer(i);
        if (b.capacity() < d.length) throw new IOException("frame terlalu besar");
        b.clear();
        b.put(d);
        c.queueInputBuffer(i, 0, d.length, System.nanoTime() / 1000, kind == Wire.CONFIG ? MediaCodec.BUFFER_FLAG_CODEC_CONFIG : 0);
    }

    private void stopDecoder() {
        MediaCodec c = codec;
        if (c == null) return;
        try { if (renderer != null) renderer.join(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        try { c.stop(); } catch (IllegalStateException ignored) { }
        c.release();
        codec = null;
    }
}
