package id.petaj5;

import android.content.Context;
import android.hardware.usb.UsbDevice;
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

/** Satu sambungan ke HP: mengirim PhoneServer, menampilkan gambarnya, dan meneruskan sentuhan. */
final class Session {
    interface Listener {
        void status(String text);
        void playing();
        /** Android Auto baru saja dihentikan di HP. */
        void autoStopped();
        /** HP menutup layar kedua. */
        void secondEnded(String reason);
        /** portOpened: port jaringan baru saja dibuka lewat kabel; sambungan berikutnya lewat jaringan. */
        void ended(String reason, boolean portOpened);
    }

    private static final String TAG = "SplitJ5", REMOTE = "/data/local/tmp/split-j5.apk";
    private static final int PORT = 5555, DPI = 320, FPS = 60, BITRATE = 4_000_000, BITRATE_USB = 8_000_000, IDLE_MS = 6000;

    private final Context ctx;
    private final String host;
    private final UsbDevice usb;      // null = lewat jaringan
    private final int width, height;
    private final Listener listener;
    private final ArrayDeque<byte[]> queue = new ArrayDeque<>();
    private boolean lastIsMove;
    private volatile boolean closed, playing, hidden;
    private final Video map = new Video("peta", true), second = new Video("kedua", false);
    private volatile AdbClient adb;
    private volatile String phoneError;
    private volatile Pipe video;
    private Thread main;

    Session(Context ctx, String host, UsbDevice usb, Surface surface, int width, int height, Listener listener) {
        this.ctx = ctx; this.host = host; this.usb = usb; 
        this.width = width; this.height = height; this.listener = listener;
        map.attach(surface);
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

    /**
     * Peta tidak terlihat: gambar dibuang, tetapi pengirim di HP tetap hidup supaya terus menahan Android Auto.
     * Menunggu decoder berhenti, karena Surface segera dilepas sistem. Salah bila sesi harus ditutup saja.
     */
    boolean hide() {
        if (!playing || closed) return false;
        playing = false;
        hidden = true;
        second.detach();
        map.detach();
        return true;
    }

    /** Menampilkan lagi sesi yang disembunyikan. Salah bila sesi sudah berakhir atau ukuran layarnya berubah. */
    boolean show(Surface s, int w, int h) {
        if (!hidden || closed || w != width || h != height) return false;
        hidden = false;
        map.attach(s);
        put(new byte[]{Wire.SYNC}, false);
        return true;
    }

    boolean cable() { return usb != null; }

    /**
     * Pengguna beralih ke Android Auto; HP diminta menyambung ulang USB. Sesi menutup dirinya setelah HP selesai, paling lama
     * 8 detik, karena menutupnya lebih awal menghentikan perintah di HP. Pemanggil tidak menunggu.
     */
    boolean leave() {
        if (closed || usb == null || !(hidden || hide())) return false;
        put(new byte[]{Wire.LEAVE}, false);
        new Thread(() -> {
            try { main.join(8000); } catch (InterruptedException ignored) { }
            close();
        }, "lepas").start();
        return true;
    }

    // ---- sentuhan ----

    void touch(MotionEvent e, int viewW, int viewH, boolean other) {
        int n = e.getPointerCount();
        if (!playing || n > Wire.MAX_FINGERS) return;
        int[] id = new int[n];
        float[] x = new float[n], y = new float[n];
        for (int i = 0; i < n; i++) { id[i] = e.getPointerId(i); x[i] = e.getX(i) / viewW; y[i] = e.getY(i) / viewH; }
        put(new Wire.Touch(e.getAction(), id, x, y).encode(other), e.getActionMasked() == MotionEvent.ACTION_MOVE);
    }

    void back(boolean other) { if (playing) put(new byte[]{(byte) (other ? Wire.BACK2 : Wire.BACK)}, false); }

    // ---- layar kedua ----

    /** Menampilkan layar kedua, dan mengecilkan peta. */
    void split(Surface s, int mapW, int mapH, int w, int h) { second.attach(s); divide(mapW, mapH, w, h); }

    /** Mengganti pembagian layar selama layar kedua terbuka. */
    void divide(int mapW, int mapH, int w, int h) { put(Wire.ints(Wire.LAYOUT, mapW, mapH, w, h), false); }

    /** Menutup layar kedua. Boleh dipanggil dari thread mana saja; setelah kembali, tidak ada lagi gambar yang ditampilkan. */
    void unsplit() { second.detach(); put(Wire.ints(Wire.LAYOUT, width, height, 0, 0), false); }

    /** HP menutup layar kedua sendiri bila tanda ini berhenti datang. */
    void parked() { put(new byte[]{Wire.PARKED}, false); }

    private void put(byte[] msg, boolean move) {
        synchronized (queue) {
            // Bila jaringan lambat, cukup kirim posisi geser terakhir.
            if (move && lastIsMove && !queue.isEmpty() && queue.getLast()[0] == msg[0]) queue.removeLast();
            queue.addLast(msg);
            lastIsMove = move;
            queue.notifyAll();
        }
    }

    private void writeLoop(Pipe out) {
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
        boolean portOpened = false;
        try {
            KeyPair key = key(ctx);
            listener.status(usb != null ? "Menyambung ke HP lewat kabel…" : "Menyambung ke HP " + host + "…");
            AdbClient a = open(key);
            if (usb != null && openPort(a)) {
                portOpened = true;
                throw new IOException("port HP dibuka");
            }
            push(a);
            if (closed) return;
            listener.status("Membuka Google Maps…");
            Pipe v = connectVideo(a);
            new Thread(() -> writeLoop(v), "kirim").start();
            Wire.Parser p = new Wire.Parser(new Wire.Frames() {
                @Override public void size(int w, int h) throws IOException { if (w > 0) map.size(w, h); }
                @Override public void frame(int kind, byte[] d) throws IOException {
                    if (kind == Wire.ERROR) { phoneError = new String(d, StandardCharsets.UTF_8); throw new IOException(phoneError); }
                    if (kind == Wire.PONG) { map.stats.rtt(System.nanoTime() - ByteBuffer.wrap(d).getLong()); return; }
                    if (kind == Wire.AUTO) { listener.autoStopped(); return; }
                    if (kind == Wire.ENDED2) {
                        String why = new String(d, StandardCharsets.UTF_8);
                        Log.i(TAG, "HP menutup layar kedua: " + why);
                        second.detach();
                        listener.secondEnded(why);
                        return;
                    }
                    if (kind == Wire.SIZE || kind == Wire.SIZE2) {
                        ByteBuffer b = ByteBuffer.wrap(d);
                        (kind == Wire.SIZE ? map : second).size(b.getInt(), b.getInt());
                    } else if (kind == Wire.DATA2 || kind == Wire.CONFIG2) second.feed(kind == Wire.CONFIG2, d);
                    else map.feed(kind == Wire.CONFIG, d);
                }
            });
            for (byte[] b; (b = v.read()) != null; ) p.feed(b);
            reason = "HP menghentikan pengiriman layar";
        } catch (ConnectException | NoRouteToHostException e) {
            reason = "HP tidak menerima sambungan. Periksa hotspot dan alamat IP.\nAtau colokkan HP ke port USB mobil, tanpa hotspot.";
        } catch (SocketTimeoutException e) {
            reason = playing ? "Sambungan ke HP terputus" : "HP tidak menjawab. Periksa alamat IP dan izin debugging di layar HP.";
        } catch (Exception e) {
            if (!portOpened) Log.w(TAG, "sesi", e);
            reason = portOpened ? "Port HP sudah dibuka lewat kabel. Menyambung lewat jaringan…" : phoneError != null ? phoneError : playing ? "Sambungan ke HP terputus" : "Gagal: " + e.getMessage();
        } finally {
            boolean me = closed;
            closed = true;
            AdbClient a = adb;
            if (a != null) a.close();
            closeVideo();
            map.detach();
            second.detach();
            closed = me;
        }
        if (!closed) { closed = true; listener.ended(reason, portOpened); }
    }

    /** Jalur gambar dan sentuhan: TCP langsung di jaringan, atau satu aliran ADB lewat kabel. */
    private interface Pipe { byte[] read() throws IOException; void write(byte[] b) throws IOException; void close(); }

    private Pipe pipe(AdbClient a, int port) throws IOException {
        if (usb != null) {
            AdbClient.Stream s = a.open("tcp:" + port);
            return new Pipe() {
                @Override public byte[] read() throws IOException { return s.read(IDLE_MS); }
                @Override public void write(byte[] b) throws IOException { s.write(b, 0, b.length); }
                @Override public void close() { s.close(); }
            };
        }
        // Tidak lewat ADB, karena ADB menunggu balasan untuk setiap paket, sehingga lambat di Wi-Fi.
        Socket v = new Socket();
        v.setTcpNoDelay(true);
        v.setSoTimeout(IDLE_MS);
        v.connect(new InetSocketAddress(host, port), 5000);
        InputStream in = v.getInputStream();
        OutputStream out = v.getOutputStream();
        byte[] buf = new byte[64 * 1024];
        return new Pipe() {
            @Override public byte[] read() throws IOException { int n = in.read(buf); return n < 0 ? null : Arrays.copyOf(buf, n); }
            @Override public void write(byte[] b) throws IOException { out.write(b); }
            @Override public void close() { try { v.close(); } catch (IOException ignored) { } }
        };
    }

    /** Menjalankan pengirim lewat ADB, lalu membuka jalur gambar dengan token yang diberikannya. */
    private Pipe connectVideo(AdbClient a) throws Exception {
        AdbClient.Stream s = a.open("exec:export CLASSPATH=" + REMOTE + "; exec app_process / id.petaj5.PhoneServer " + width + " " + height + " " + DPI
                + " " + FPS + " " + (usb != null ? BITRATE_USB : BITRATE) + " 2>/dev/null");
        ByteArrayOutputStream hello = new ByteArrayOutputStream();
        int size = 8 + Wire.TOKEN;
        for (byte[] b; (hello.size() < size || ByteBuffer.wrap(hello.toByteArray()).getInt(4) == 0) && (b = s.read(10_000)) != null; ) hello.write(b);
        byte[] h = hello.toByteArray();
        ByteBuffer b = ByteBuffer.wrap(h);
        if (h.length < size || b.getInt() != Wire.MAGIC) throw new IOException("HP tidak menjalankan pengirim layar");
        int port = b.getInt();
        if (port == 0) { phoneError = new String(h, size, h.length - size, StandardCharsets.UTF_8); throw new IOException(phoneError); }
        Pipe v = pipe(a, port);
        video = v;
        if (closed) { v.close(); throw new IOException("dibatalkan"); }
        // Pengirim di HP berhenti = jalur gambar ditutup.
        new Thread(() -> {
            try { while (s.read(0) != null) { } } catch (IOException e) { Log.i(TAG, "adb: " + e.getMessage()); }
            v.close();
        }, "adb").start();
        v.write(Arrays.copyOfRange(h, 8, size));
        return v;
    }

    private void closeVideo() {
        Pipe v = video;
        if (v != null) v.close();
    }

    /** Ringkasan tiap 5 detik di logcat, untuk mencari sumber jeda. */
    private static final class Stats {
        private final String name;
        long bytes;
        Stats(String name) { this.name = name; }
        private long since = System.nanoTime(), decode, rtt, rttMax;
        private int shown, dropped, pings;

        synchronized void rtt(long ns) { rtt += ns; rttMax = Math.max(rttMax, ns); pings++; }
        synchronized void frame(long ptsUs, boolean show) {
            long now = System.nanoTime();
            decode += now / 1000 - ptsUs;
            if (show) shown++; else dropped++;
            long ms = (now - since) / 1_000_000;
            if (ms < 5000) return;
            Log.i(TAG, "terima " + name + " " + shown * 1000L / ms + " fps (" + dropped + " dilewati), " + bytes * 8 / ms + " kbit/s, decoder "
                    + decode / (shown + dropped) / 1000 + " ms, bolak-balik " + (pings == 0 ? -1 : rtt / pings / 1_000_000) + " ms, maks " + rttMax / 1_000_000 + " ms");
            since = now; bytes = decode = rtt = rttMax = 0; shown = dropped = pings = 0;
        }
    }

    private AdbClient open(KeyPair key) throws Exception {
        AdbClient a = usb != null ? new AdbClient(new UsbLink(ctx, usb), 5000, false) : new AdbClient(host, PORT, 5000);
        adb = a;
        if (closed) { a.close(); throw new IOException("dibatalkan"); }
        a.connect(key, "petaj5@headunit", () -> listener.status("Buka kunci HP, centang “Selalu izinkan”, lalu ketuk “Izinkan”."));
        return a;
    }

    /** Menyalin APK ini ke folder sementara HP; PhoneServer dijalankan dari sana, tanpa pemasangan. */
    private void push(AdbClient a) throws Exception {
        byte[] apk = Files.readAllBytes(new File(ctx.getPackageCodePath()).toPath());
        AdbClient.Stream s = a.open("exec:head -c " + apk.length + " > " + REMOTE + " && wc -c < " + REMOTE);
        s.write(apk, 0, apk.length);
        StringBuilder reply = new StringBuilder();
        for (byte[] b; (b = s.read(10_000)) != null; ) reply.append(new String(b, StandardCharsets.UTF_8));
        s.close();
        if (!reply.toString().trim().equals(String.valueOf(apk.length))) throw new IOException("penyalinan ke HP gagal " + reply);
    }

    /**
     * Bila J5 dan HP sudah satu jaringan tetapi port ADB tertutup (HP baru di-restart), port dibuka lewat kabel supaya kabel
     * boleh dicabut. Tanpa hotspot port dibiarkan tertutup, karena kabel sudah cukup.
     */
    private boolean openPort(AdbClient a) throws IOException {
        String[] r = a.service("exec:getprop service.adb.tcp.port; ip -4 -o addr").split("\n", 2);
        if (r.length < 2 || r[0].trim().equals(String.valueOf(PORT)) || !Wire.owns(r[1], host)) return false;
        listener.status("Membuka port HP lewat kabel…");
        // adbd langsung memulai ulang dirinya, jadi balasannya bisa terpotong. Hasilnya dibuktikan oleh sambungan berikutnya.
        try { Log.i(TAG, "usb: " + a.service("tcpip:" + PORT).trim()); } catch (IOException e) { Log.i(TAG, "usb: " + e.getMessage()); }
        return true;
    }

    static synchronized KeyPair key(Context ctx) throws Exception {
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

    /**
     * Satu layar HP di satu Surface. Decoder dibuat saat gambar pertama tiba, dan dibuat ulang bila ukuran atau Surface berganti.
     * Gambar diselaraskan dengan penyegaran layar; tanpa itu J5 bisa melewatkan sampai seperempat gambar.
     */
    private final class Video {
        private final String name;
        private final boolean main;
        private final Stats stats;
        private volatile boolean wanted, running;
        private Surface surface;
        private MediaCodec codec;
        private Thread renderer;
        private int w, h;
        private byte[] config;        // parameter H.264, dikirim HP hanya sekali tiap ukuran
        private boolean waitKey;

        Video(String name, boolean main) { this.name = name; this.main = main; stats = new Stats(name); }

        synchronized void attach(Surface s) {
            stop();
            surface = s;
            if (!main) { w = 0; config = null; }     // sisa gambar dari split sebelumnya diabaikan sampai SIZE2 tiba
            wanted = true;
        }

        /** Setelah kembali, Surface boleh dilepas sistem. */
        void detach() {
            wanted = false;
            synchronized (this) { stop(); surface = null; }
        }

        synchronized void size(int w, int h) { stop(); this.w = w; this.h = h; config = null; }

        synchronized void feed(boolean isConfig, byte[] d) throws IOException {
            if (isConfig) config = d;
            if (!wanted || surface == null || w == 0 || config == null) return;
            if (codec == null) {
                if (closed) throw new IOException("dibatalkan");
                waitKey = true;
                start();
                put(true, config);
            } else if (isConfig) put(true, d);
            if (isConfig || waitKey && !Wire.keyFrame(d)) return;
            waitKey = false;
            stats.bytes += d.length;
            put(false, d);
        }

        private void start() throws IOException {
            MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h);
            f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
            f.setInteger(MediaFormat.KEY_PRIORITY, 0);
            MediaCodec c = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            codec = c;
            c.configure(f, surface, null, 0);
            c.start();
            Log.i(TAG, "decoder " + name + " " + c.getName() + " " + w + "x" + h);
            running = true;
            renderer = new Thread(() -> render(c), "gambar " + name);
            renderer.start();
        }

        private void render(MediaCodec c) {
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long last = 0;
            try {
                while (running && wanted && !closed) {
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
                    last = Vsync.next(System.nanoTime(), last);
                    if (!wanted) return;
                    c.releaseOutputBuffer(i, last);
                    stats.frame(pts, true);
                    if (main && !playing && !hidden) { playing = true; listener.playing(); }
                }
            } catch (IllegalStateException e) {
                if (running && wanted && !closed) { Log.w(TAG, "decoder " + name, e); if (main) closeVideo(); }
            }
        }

        private void put(boolean isConfig, byte[] d) throws IOException {
            int i;
            do {
                if (closed) throw new IOException("dibatalkan");
                if (!wanted) return;
                i = codec.dequeueInputBuffer(100_000);
            } while (i < 0);
            ByteBuffer b = codec.getInputBuffer(i);
            if (b.capacity() < d.length) throw new IOException("frame terlalu besar");
            b.clear();
            b.put(d);
            codec.queueInputBuffer(i, 0, d.length, System.nanoTime() / 1000, isConfig ? MediaCodec.BUFFER_FLAG_CODEC_CONFIG : 0);
        }

        private void stop() {
            MediaCodec c = codec;
            if (c == null) return;
            running = false;
            try { renderer.join(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            try { c.stop(); } catch (IllegalStateException ignored) { }
            c.release();
            codec = null;
        }
    }
}
