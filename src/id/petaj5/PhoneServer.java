package id.petaj5;

import android.annotation.SuppressLint;
import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.BufferedOutputStream;
import java.io.EOFException;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Berjalan di HP lewat app_process sebagai pengguna "shell", bukan sebagai aplikasi terpasang.
 * Membuat layar virtual, membuka Google Maps di sana, lalu mengirim gambarnya sebagai H.264 dan menerima
 * sentuhan lewat TCP langsung ke J5. Sambungan itu hanya diterima dengan token acak yang dikirim lewat ADB. Pola akses API internal mengikuti cara kerja scrcpy.
 *   PhoneServer LEBAR TINGGI DPI FPS BITRATE
 */
@SuppressLint({"PrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi"})
public final class PhoneServer {
    private static final String TAG = "PetaJ5", MAPS = "com.google.android.apps.maps",
            AUTO = "com.google.android.projection.gearhead", YOUTUBE = "com.google.android.youtube";
    /** Dialog izin, masuk akun, pencarian suara, dan Gemini dipakai oleh Maps sendiri. */
    private static final List<String> ALLOWED = Arrays.asList(MAPS, "com.google.android.permissioncontroller",
            "com.android.permissioncontroller", "com.google.android.gms", "com.google.android.googlequicksearchbox",
            "com.google.android.apps.bard");
    private static final List<String> ALLOWED2 = Arrays.asList(YOUTUBE, "com.google.android.permissioncontroller",
            "com.android.permissioncontroller", "com.google.android.gms");
    private static final long SILENCE_MS = 8000;       // J5 mengirim PING tiap detik
    private static final long PARKED_MS = 2000;        // J5 mengirim PARKED beberapa kali tiap detik selama mobil di P
    private static final int DPI2 = 200;               // YouTube memakai tampilan tablet

    private static DataOutputStream out;
    private static volatile Pocket pocket;
    private static Screen map;
    private static volatile Screen second;
    private static volatile long parkedAt;
    private static Context shell;
    private static final ExecutorService LAYOUT = Executors.newSingleThreadExecutor();
    private static volatile boolean autoStopped, leaving;
    private static volatile long lastSeen;
    private static int fps, bitrate;
    private static volatile int rate;                          // laju tiap layar saat ini, paling besar bitrate
    private static volatile long sentBytes, blocked, sendingSince;        // lama send() tertahan jaringan, dalam ns
    private static InputStream in;
    private static boolean streaming, sentSize;
    private static Object input;
    private static Method inject, setDisplay;

    public static void main(String[] a) {
        out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(FileDescriptor.out), 64 * 1024));
        try {
            Looper.prepareMainLooper();
            fps = Integer.parseInt(a[3]);
            rate = bitrate = Integer.parseInt(a[4]);
            accept();
            run(Integer.parseInt(a[0]), Integer.parseInt(a[1]), Integer.parseInt(a[2]));
        } catch (Throwable e) {
            Log.e(TAG, "berhenti", e);
            fail(reason(e));
        }
        // Layar virtual hilang bersama proses ini; Maps pindah kembali ke layar HP.
        quit();
    }

    /** Memberi tahu J5 port dan token lewat ADB, lalu menunggu J5 menyambung langsung. */
    private static void accept() throws Exception {
        byte[] token = new byte[Wire.TOKEN], got = new byte[Wire.TOKEN];
        new SecureRandom().nextBytes(token);
        try (ServerSocket server = new ServerSocket(0, 2)) {
            out.writeInt(Wire.MAGIC);
            out.writeInt(server.getLocalPort());
            out.write(token);
            out.flush();
            // stdin tertutup = J5 menutup ADB, jadi proses ini juga harus selesai.
            thread("adb", () -> { while (System.in.read() >= 0) { } throw new EOFException(); });
            long end = SystemClock.elapsedRealtime() + 10_000;
            while (true) {
                int left = (int) (end - SystemClock.elapsedRealtime());
                if (left <= 0) throw new IOException("J5 tidak menyambung ke HP");
                server.setSoTimeout(left);
                Socket s = server.accept();
                try {
                    s.setSoTimeout(2000);
                    new DataInputStream(s.getInputStream()).readFully(got);
                    if (!MessageDigest.isEqual(got, token)) { s.close(); continue; }
                } catch (IOException e) { s.close(); continue; }
                s.setSoTimeout(0);
                s.setTcpNoDelay(true);
                // Antrean kecil: bila Wi-Fi melambat, gambar lama dibuang di encoder, bukan menumpuk jadi jeda.
                s.setSendBufferSize(48 * 1024);
                shortQueue(s);
                in = new BufferedInputStream(s.getInputStream());
                out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream(), 64 * 1024));
                streaming = true;
                return;
            }
        }
    }

    /** Sistem hanya menerima data baru bila yang belum terkirim tinggal sedikit, jadi kemacetan langsung terasa di send(). */
    private static void shortQueue(Socket s) {
        try {
            FileDescriptor fd = android.os.ParcelFileDescriptor.fromSocket(s).getFileDescriptor();
            android.system.Os.setsockoptInt(fd, android.system.OsConstants.IPPROTO_TCP, 25 /* TCP_NOTSENT_LOWAT */, 16 * 1024);
        } catch (Exception e) { Log.w(TAG, "antrean kirim tidak bisa dipendekkan", e); }
    }

    /** Menyesuaikan laju gambar dengan jaringan: turun cepat saat pengiriman tertahan, naik perlahan saat lancar. */
    private static void pace() {
        Wire.Pace p = new Wire.Pace(bitrate);
        long before = 0, logged = 0, bytes = 0;
        while (true) {
            SystemClock.sleep(500);
            long total = blocked + (sendingSince == 0 ? 0 : System.nanoTime() - sendingSince);
            long b = sentBytes;
            int r = p.next((total - before) / 500e6f, (b - bytes) * 8, second != null);
            before = total;
            bytes = b;
            if (r == rate) continue;
            rate = r;
            long now = SystemClock.elapsedRealtime();
            if (now - logged > 2000) { logged = now; Log.i(TAG, "laju " + r / 1000 + " kbit/s per layar"); }
        }
    }

    private static void run(int w, int h, int dpi) throws Exception {
        if (w < 320 || h < 320 || w > 4096 || h > 4096) throw new IOException("ukuran layar tidak sah");
        if (Build.VERSION.SDK_INT < 30) throw new IOException("HP butuh Android 11 atau lebih baru");
        shell = shellContext();
        map = new Screen(false, w, h, dpi);
        prepareInput();
        keyboardOn(map);

        out.writeInt(Wire.MAGIC);
        out.writeInt(map.width);
        out.writeInt(map.height);
        out.flush();
        sentSize = true;
        lastSeen = SystemClock.elapsedRealtime();
        thread("masukan", PhoneServer::readInput);
        thread("penjaga", PhoneServer::watchdog);
        thread("maps", () -> keepMaps(shell));
        thread("laju", PhoneServer::pace);
        try {
            pocket = new Pocket(shell);
            thread("saku", pocket::loop);
        } catch (Exception e) { Log.w(TAG, "peta akan ikut mati saat HP dikunci", e); }
        map.encode();
    }

    // ---- layar kedua (split) ----

    /** Berjalan di thread LAYOUT, satu per satu. */
    private static void openSecond(int w, int h) {
        if (second != null) { second.size(w, h); return; }     // hanya ganti ukuran
        try {
            if (!shell("cmd", "package", "path", YOUTUBE).startsWith("package:")) throw new IOException("YouTube tidak ada di HP");
            Screen s = new Screen(true, w, h, DPI2);
            keyboardOn(s);
            send(Wire.SIZE2, ByteBuffer.allocate(8).putInt(s.width).putInt(s.height).array());
            second = s;
            s.thread = new Thread(() -> {
                String why = "";
                try { s.encode(); } catch (Throwable e) { Log.e(TAG, "layar kedua", e); why = reason(e); }
                if (!s.closed) why = why.isEmpty() ? "J5 tidak lagi memastikan mobil parkir." : why;
                String r = why;
                LAYOUT.execute(() -> closeSecond(s, r));
            }, "layar kedua");
            s.thread.start();
            new Thread(() -> { try { keepSecond(s); } catch (Exception e) { Log.w(TAG, "YouTube", e); } }, "youtube").start();
        } catch (Throwable e) {
            Log.e(TAG, "layar kedua", e);
            endSecond("YouTube tidak bisa dibuka: " + reason(e));
        }
    }

    /** reason null = diminta J5. */
    private static void closeSecond(Screen s, String reason) {
        if (s == null || second != s) return;
        s.closed = true;
        try { s.thread.join(1000); } catch (InterruptedException ignored) { }
        pauseYoutube();      // sebelum layarnya dilepas, karena YouTube pindah ke layar HP
        s.release();
        second = null;
        // YouTube bisa mulai lagi setelah selesai memuat atau pindah layar, jadi diperiksa beberapa kali.
        new Thread(() -> { for (int i = 0; i < 8 && second == null; i++) { SystemClock.sleep(400); if (second == null) pauseYoutube(); } }, "jeda").start();
        Log.i(TAG, "layar kedua ditutup" + (reason == null ? "" : ": " + reason));
        if (reason != null && !reason.isEmpty()) endSecond(reason);
    }

    private static void endSecond(String reason) {
        try { send(Wire.ENDED2, reason.getBytes(StandardCharsets.UTF_8)); } catch (IOException ignored) { }
    }

    private static void pauseYoutube() {
        try {
            if (Wire.playing(shell("dumpsys", "media_session"), YOUTUBE)) {
                shell("cmd", "media_session", "dispatch", "pause");
                Log.i(TAG, "YouTube dijeda");
            }
        } catch (IOException e) { Log.w(TAG, "YouTube tidak bisa dijeda", e); }
    }

    private static void keepSecond(Screen s) throws Exception {
        String component = launcher(YOUTUBE);
        while (!s.closed) {
            String list = shell("cmd", "activity", "stack", "list"), top = Wire.topPackage(list, s.id);
            // Jendela kecil YouTube dari layar HP ikut pindah dengan letak dan ukuran untuk layar HP, jadi di J5 hampir seluruhnya hitam.
            boolean pinned = Wire.pinned(list, s.id);
            if (!s.closed && pinned) {
                Log.i(TAG, "YouTube masih berupa jendela kecil, dibuka ulang");
                shell("cmd", "activity", "force-stop", YOUTUBE);
            }
            if (!s.closed && (pinned || top == null || !ALLOWED2.contains(top))) {
                Log.i(TAG, "membuka YouTube: " + shell("cmd", "activity", "start-activity", "--display", String.valueOf(s.id),
                        "--windowingMode", "1" /* penuh */, "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", "-n", component).trim());
                SystemClock.sleep(2000);
            }
            SystemClock.sleep(500);
        }
    }

    private static void quit() {
        if (second != null) pauseYoutube();
        Pocket p = pocket;
        if (p != null) p.stop();
        // Tanpa ini Android Auto baru bisa tersambung sendiri lagi setelah dibuka manual (perintahnya ada sejak Android 15).
        if (autoStopped) try { new ProcessBuilder("cmd", "package", "unstop", "--user", "0", AUTO).start().waitFor(2, TimeUnit.SECONDS); } catch (Exception ignored) { }
        Runtime.getRuntime().halt(0);
    }

    private static MediaFormat format(int width, int height) {
        MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE, rate);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 3600);     // gambar utuh itu besar; J5 memintanya bila perlu
        f.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000);
        f.setFloat("max-fps-to-encoder", fps);
        f.setInteger(MediaFormat.KEY_PRIORITY, 0);
        // Diukur di Galaxy S26 Ultra: tiga setelan ini menurunkan jeda encoder dari 94 ms ke 9 ms.
        f.setInteger(MediaFormat.KEY_LATENCY, 1);
        f.setInteger(MediaFormat.KEY_OPERATING_RATE, 240);
        f.setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR);
        f.setInteger("vendor.qti-ext-enc-low-latency.enable", 1);
        f.setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0);
        return f;
    }

    /** Satu layar virtual beserta encodernya. Encoder hanya disentuh oleh thread yang menjalankan encode(). */
    private static final class Screen {
        final boolean second;
        final int id;
        volatile int width, height;
        volatile boolean closed, sync;
        private volatile int wanted;      // ukuran yang diminta J5 (lebar << 16 | tinggi), sebelum diperkecil
        private int asked, used;
        private float scale;
        private final int dpi;
        private final VirtualDisplay vd;
        private MediaCodec codec;
        private Surface surface;
        private MediaCodec old;           // encoder ukuran sebelumnya, dilepas setelah yang baru menghasilkan gambar
        private Surface oldSurface;
        private long resizedAt;
        private boolean released;
        long downTime;
        Thread thread;

        Screen(boolean second, int w, int h, int dpi) throws Exception {
            this.second = second;
            size(w, h);
            asked = wanted;
            // Sebagian encoder tidak sanggup ukuran penuh, jadi dicoba lebih kecil.
            for (float f : new float[]{1f, 0.75f, 0.5f}) {
                scale = f;
                if (start(w, h)) break;
            }
            if (codec == null) throw new IOException("encoder HP tidak mendukung ukuran ini");
            this.dpi = Math.max(120, (int) (dpi * scale));
            VirtualDisplay v;
            try { v = createDisplay(shell, surface, width, height, this.dpi); } catch (Exception e) { stop(codec, surface); throw e; }
            vd = v;
            id = vd.getDisplay().getDisplayId();
            Log.i(TAG, "layar virtual " + id + (second ? " kedua " : " ") + width + "x" + height + " dpi " + this.dpi);
        }

        private boolean start(int w, int h) throws IOException {
            int w1 = (int) (w * scale) & ~15, h1 = (int) (h * scale) & ~15;
            MediaCodec c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            try {
                c.configure(format(w1, h1), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                surface = c.createInputSurface();
                c.start();
                codec = c;
                width = w1;
                height = h1;
                return true;
            } catch (IllegalArgumentException | IllegalStateException e) {
                Log.w(TAG, "encoder menolak " + w1 + "x" + h1, e);
                c.release();
                return false;
            }
        }

        void size(int w, int h) { wanted = w << 16 | h; }

        /** Layar virtualnya tetap sama, jadi aplikasi di dalamnya hanya menata ulang tampilannya. */
        private void resize() throws IOException {
            dropOld();
            MediaCodec before = codec;
            Surface beforeSurface = surface;
            asked = wanted;
            if (!start(asked >>> 16, asked & 0xFFFF)) throw new IOException("encoder HP menolak ukuran split");
            vd.resize(width, height, dpi);
            vd.setSurface(surface);
            old = before;
            oldSurface = beforeSurface;
            resizedAt = SystemClock.elapsedRealtime();
            send(second ? Wire.SIZE2 : Wire.SIZE, ByteBuffer.allocate(8).putInt(width).putInt(height).array());
            Log.i(TAG, "layar " + id + " menjadi " + width + "x" + height);
        }

        private void dropOld() {
            if (old != null) stop(old, oldSurface);
            old = null;
        }

        private static void stop(MediaCodec c, Surface s) {
            try { c.stop(); } catch (IllegalStateException ignored) { }
            c.release();
            s.release();
        }

        /** Berjalan sampai layar ditutup. Layar kedua juga berhenti sendiri bila J5 tidak lagi memastikan mobil parkir. */
        void encode() throws IOException {
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long since = SystemClock.elapsedRealtime(), lag = 0, bytes = 0, block = 0;
            int n = 0;
            while (!closed) {
                if (second && SystemClock.elapsedRealtime() - parkedAt > PARKED_MS) return;
                if (wanted != asked) resize();
                if (sync) {
                    sync = false;
                    Bundle b = new Bundle();
                    b.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
                    codec.setParameters(b);
                }
                if (used != rate) {
                    used = rate;
                    Bundle b = new Bundle();
                    b.putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, used);
                    codec.setParameters(b);
                }
                int i = codec.dequeueOutputBuffer(info, 200_000);
                if (old != null && i < 0 && SystemClock.elapsedRealtime() - resizedAt > 500) {
                    // Di Samsung, layar virtual kadang dianggap padam setelah ukurannya diganti, terutama saat panel HP belum padam.
                    boolean off = Pocket.power(id, false), on = Pocket.power(id, true);
                    Log.w(TAG, "layar " + id + " padam setelah ganti ukuran, dinyalakan lagi " + off + " " + on);
                    resizedAt = SystemClock.elapsedRealtime();
                }
                if (i >= 0) {
                    dropOld();
                    ByteBuffer b = codec.getOutputBuffer(i);
                    byte[] data = new byte[info.size];
                    b.position(info.offset);
                    b.get(data);
                    codec.releaseOutputBuffer(i, false);
                    if (data.length > 0) {
                        boolean config = (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
                        long t = System.nanoTime();
                        if (!config) { lag += t / 1000 - info.presentationTimeUs; n++; }
                        send(second ? config ? Wire.CONFIG2 : Wire.DATA2 : config ? Wire.CONFIG : Wire.DATA, data);
                        block += System.nanoTime() - t;
                        bytes += data.length;
                    }
                    long now = SystemClock.elapsedRealtime();
                    if (now - since >= 5000 && n > 0) {
                        Log.i(TAG, "kirim " + (second ? "kedua " : "") + n * 1000L / (now - since) + " fps, " + bytes * 8 / (now - since) + " kbit/s, encoder "
                                + lag / n / 1000 + " ms, tertahan jaringan " + block / n / 1000 + " us/frame");
                        since = now; lag = bytes = block = 0; n = 0;
                    }
                } else if (i == MediaCodec.INFO_TRY_AGAIN_LATER) send(Wire.DATA, new byte[0]);
            }
        }

        /** Hanya setelah encode() selesai atau tidak akan dipakai lagi. */
        synchronized void release() {
            if (released) return;
            released = true;
            vd.release();
            dropOld();
            stop(codec, surface);
        }
    }

    private static synchronized void send(int kind, byte[] data) throws IOException {
        long t = sendingSince = System.nanoTime();
        try {
            out.writeInt(data.length);
            out.writeByte(kind);
            out.write(data);
            out.flush();
        } finally { blocked += System.nanoTime() - t; sendingSince = 0; sentBytes += data.length; }
    }

    private static String reason(Throwable e) {
        while (e instanceof InvocationTargetException && e.getCause() != null) e = e.getCause();
        if (e instanceof SecurityException) return "HP menolak: " + e.getMessage()
                + "\nDi Xiaomi/Redmi/POCO, aktifkan juga USB debugging (Security settings).";
        return e.getMessage() == null ? e.toString() : e.getMessage();
    }

    private static void fail(String msg) {
        try {
            if (!streaming) {
                out.writeInt(Wire.MAGIC);
                out.writeInt(0);
                out.write(new byte[Wire.TOKEN]);
                out.write(msg.getBytes(StandardCharsets.UTF_8));
                out.flush();
                return;
            }
            if (!sentSize) { out.writeInt(Wire.MAGIC); out.writeInt(0); out.writeInt(0); }
            send(Wire.ERROR, msg.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) { }
    }

    // ---- layar virtual ----

    private static VirtualDisplay createDisplay(Context shell, Surface s, int width, int height, int dpi) throws Exception {
        // PUBLIC | PRESENTATION | OWN_CONTENT_ONLY | SUPPORTS_TOUCH | ROTATES_WITH_CONTENT
        int flags = 1 | 1 << 1 | 1 << 3 | 1 << 6 | 1 << 7;
        // TRUSTED | OWN_DISPLAY_GROUP | ALWAYS_UNLOCKED | TOUCH_FEEDBACK_DISABLED: tetap jalan saat HP terkunci
        if (Build.VERSION.SDK_INT >= 33) flags |= 1 << 10 | 1 << 11 | 1 << 12 | 1 << 13;
        // OWN_FOCUS. DEVICE_DISPLAY_GROUP sengaja tidak dipakai: layar J5 jadi ikut mati saat HP dikunci.
        if (Build.VERSION.SDK_INT >= 34) flags |= 1 << 14;
        Constructor<DisplayManager> c = DisplayManager.class.getDeclaredConstructor(Context.class);
        c.setAccessible(true);
        VirtualDisplay vd = c.newInstance(shell).createVirtualDisplay("Peta J5", width, height, dpi, s, flags);
        if (vd == null) throw new IOException("HP menolak membuat layar virtual");
        return vd;
    }

    /** Konteks sistem yang mengaku sebagai com.android.shell, sesuai UID proses ini. */
    static Context shellContext() throws Exception {
        Class<?> at = Class.forName("android.app.ActivityThread");
        Constructor<?> c = at.getDeclaredConstructor();
        c.setAccessible(true);
        Object thread = c.newInstance();
        set(at, "sCurrentActivityThread", null, thread);
        set(at, "mSystemThread", thread, true);
        try {   // Samsung membaca konfigurasi ini saat membuat konteks sistem (Android 12 ke atas)
            Constructor<?> cc = Class.forName("android.app.ConfigurationController")
                    .getDeclaredConstructor(Class.forName("android.app.ActivityThreadInternal"));
            cc.setAccessible(true);
            set(at, "mConfigurationController", thread, cc.newInstance(thread));
        } catch (ReflectiveOperationException e) { Log.w(TAG, "tanpa ConfigurationController", e); }
        Context sys = (Context) at.getDeclaredMethod("getSystemContext").invoke(thread);
        return new ContextWrapper(sys) {
            @Override public String getPackageName() { return "com.android.shell"; }
            @Override public String getOpPackageName() { return "com.android.shell"; }
            @Override public Context getApplicationContext() { return this; }
            @Override public AttributionSource getAttributionSource() {
                return new AttributionSource.Builder(android.os.Process.myUid()).setPackageName("com.android.shell").build();
            }
        };
    }

    private static void set(Class<?> c, String name, Object on, Object value) throws Exception {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        f.set(on, value);
    }

    /** Papan ketik muncul di J5, bukan di layar HP. Gagal di sini tidak fatal. */
    private static void keyboardOn(Screen s) {
        try {
            Object wm = Pocket.service("window", "android.view.IWindowManager");
            wm.getClass().getMethod("setDisplayImePolicy", int.class, int.class).invoke(wm, s.id, 0);
        } catch (Throwable e) { Log.w(TAG, "papan ketik tetap di HP", e); }
    }

    // ---- sentuhan ----

    private static void prepareInput() throws Exception {
        input = Pocket.service("input", "android.hardware.input.IInputManager");
        try {
            inject = input.getClass().getMethod("injectInputEvent", InputEvent.class, int.class);
        } catch (NoSuchMethodException e) {
            inject = input.getClass().getMethod("injectInputEventToTarget", InputEvent.class, int.class, int.class);
        }
        setDisplay = InputEvent.class.getMethod("setDisplayId", int.class);
    }

    private static void readInput() throws Exception {
        DataInputStream in = new DataInputStream(PhoneServer.in);
        while (true) {
            int kind = in.readUnsignedByte();
            lastSeen = SystemClock.elapsedRealtime();
            if (kind == Wire.PING) {
                byte[] t = new byte[8];
                in.readFully(t);
                send(Wire.PONG, t);
                continue;
            }
            if (kind == Wire.LEAVE) {
                Log.i(TAG, "beralih ke Android Auto");
                leaving = true;
                synchronized (AUTO_LOCK) { }   // menunggu penghentian yang sedang berjalan
                if (autoStopped) shell("cmd", "package", "unstop", "--user", "0", AUTO);
                autoStopped = false;
                // Seperti mencabut dan mencolok kabel: J5 hanya memulai Android Auto saat USB terbaca ulang. Tidak mengubah setelan.
                // resetUsbGadget tidak berefek di Samsung. Tanpa argumen berarti melepas mode aksesori untuk colokan ini saja.
                shell("svc", "usb", "setFunctions");
                throw new EOFException();
            }
            if (kind == Wire.SYNC) {
                map.sync = true;
                continue;
            }
            if (kind == Wire.PARKED) { parkedAt = lastSeen; continue; }
            if (kind == Wire.LAYOUT) {
                int w = in.readInt(), h = in.readInt(), w2 = in.readInt(), h2 = in.readInt();
                if (!Wire.size(w, h) || h2 != 0 && !Wire.size(w2, h2)) throw new IOException("ukuran split tidak sah");
                map.size(w, h);
                if (h2 > 0) LAYOUT.execute(() -> openSecond(w2, h2));
                else {
                    Screen s = second;
                    if (s != null) s.closed = true;       // gambar langsung berhenti; sisanya dibereskan di belakang
                    LAYOUT.execute(() -> closeSecond(second, null));
                }
                continue;
            }
            Screen s = kind == Wire.TOUCH2 || kind == Wire.BACK2 ? second : map;
            if (kind == Wire.TOUCH || kind == Wire.TOUCH2) {
                Wire.Touch t = Wire.Touch.read(in);
                if (s != null) touch(s, t);
            } else if (kind == Wire.BACK || kind == Wire.BACK2) {
                if (s == null) continue;
                long t = SystemClock.uptimeMillis();
                for (int act : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP})
                    inject(s, new KeyEvent(t, t, act, KeyEvent.KEYCODE_BACK, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD));
            } else throw new IOException("pesan tidak dikenal " + kind);
        }
    }

    private static void touch(Screen s, Wire.Touch t) throws Exception {
        long now = SystemClock.uptimeMillis();
        if (t.action == MotionEvent.ACTION_DOWN) s.downTime = now;
        int n = t.id.length;
        MotionEvent.PointerProperties[] pp = new MotionEvent.PointerProperties[n];
        MotionEvent.PointerCoords[] pc = new MotionEvent.PointerCoords[n];
        for (int i = 0; i < n; i++) {
            pp[i] = new MotionEvent.PointerProperties();
            pp[i].id = t.id[i];
            pp[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            pc[i] = new MotionEvent.PointerCoords();
            pc[i].x = t.x[i] * (s.width - 1);
            pc[i].y = t.y[i] * (s.height - 1);
            pc[i].pressure = 1;
            pc[i].size = 1;
        }
        MotionEvent e = MotionEvent.obtain(s.downTime, now, t.action, n, pp, pc, 0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        inject(s, e);
        e.recycle();
    }

    private static void inject(Screen s, InputEvent e) throws Exception {
        setDisplay.invoke(e, s.id);
        Object ok = inject.getParameterCount() == 2 ? inject.invoke(input, e, 0) : inject.invoke(input, e, 0, -1);
        if (Boolean.FALSE.equals(ok)) Log.w(TAG, "HP menolak sentuhan");
    }

    // ---- penjaga ----

    private static void watchdog() {
        while (SystemClock.elapsedRealtime() - lastSeen < SILENCE_MS) SystemClock.sleep(1000);
        Log.i(TAG, "J5 tidak terdengar lagi");
    }

    private static String launcher(String pkg) throws IOException {
        for (String line : shell("cmd", "package", "resolve-activity", "--brief", "-a", "android.intent.action.MAIN",
                "-c", "android.intent.category.LAUNCHER", pkg).split("\n"))
            if (line.trim().startsWith(pkg + "/")) return line.trim();
        throw new IOException((pkg.equals(MAPS) ? "Google Maps" : "YouTube") + " tidak ada di HP");
    }

    /**
     * Layar peta hanya untuk peta. Bila Maps tertutup, atau tautan membuka aplikasi lain (misalnya video)
     * di layar J5, Maps dibawa kembali ke depan.
     */
    private static void keepMaps(Context shell) throws Exception {
        String component = launcher(MAPS);
        int display = map.id;
        String[] open = {"cmd", "activity", "start-activity", "--display", String.valueOf(display), "-a", "android.intent.action.VIEW",
                "-n", component, "-d"};
        LinkCatcher catcher = new LinkCatcher(MAPS);
        try {
            catcher.install();
            thread("tautan", () -> catcher.loop(uri -> {
                String[] cmd = Arrays.copyOf(open, open.length + 1);
                cmd[open.length] = uri;
                shell(cmd);
            }));
        } catch (Exception e) { Log.w(TAG, "tautan peta dari aplikasi lain tidak diteruskan", e); }
        CarAudio audio = null;
        try { audio = new CarAudio(shell); } catch (Exception e) { Log.w(TAG, "Bluetooth tidak bisa disambungkan otomatis", e); }
        boolean opened = false;
        long checked = -10_000, listened = -10_000, start = SystemClock.elapsedRealtime();
        while (true) {
            long now = SystemClock.elapsedRealtime();
            // Pada menit pertama setelah HP dicolok, J5 beberapa kali mencoba membuka Android Auto.
            if (now - checked >= (now - start < 60_000 ? 1000 : 10_000)) { stopAuto(); checked = now; }
            if (now - listened >= 10_000) {
                if (audio != null) try { audio.check(); } catch (Exception e) { Log.w(TAG, "suara", e); audio = null; }
                listened = now;
            }
            String list = shell("cmd", "activity", "stack", "list"), top = Wire.topPackage(list, display);
            catcher.active = MAPS.equals(top);
            if (top == null || !ALLOWED.contains(top)) {
                // Maps bisa pindah ke layar HP, misalnya saat Gemini membuka hasil pencarian. Tugasnya dipindahkan
                // utuh ke J5; membukanya lewat ikon akan menimpa hasil itu.
                int task = Wire.taskElsewhere(list, MAPS, display);
                Log.i(TAG, "di layar J5: " + top + ", Maps di tugas " + task);
                if (task >= 0 && opened) {
                    String r = shell("cmd", "activity", "display", "move-stack", String.valueOf(task), String.valueOf(display));
                    SystemClock.sleep(400);
                    if (MAPS.equals(Wire.topPackage(shell("cmd", "activity", "stack", "list"), display))) continue;
                    Log.w(TAG, "tugas tidak bisa dipindahkan: " + r.trim());
                }
                String r = shell("cmd", "activity", "start-activity", "--display", String.valueOf(display),
                        "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", "-n", component);
                Log.i(TAG, "membuka Maps: " + r.trim());
                if (r.contains("Error") || r.contains("Exception")) throw new IOException("Maps tidak bisa dibuka di layar J5");
                opened = true;
                SystemClock.sleep(2000);
            }
            SystemClock.sleep(500);
        }
    }

    /**
     * Selama Android Auto tampil di mobil, Maps di HP hanya menampilkan daftar arah tanpa peta. Jadi Android Auto
     * dihentikan selama Peta J5 dipakai. Penyedianya hanya ditanya bila prosesnya hidup, karena bertanya akan menghidupkannya.
     */
    private static final Object AUTO_LOCK = new Object();

    private static void stopAuto() throws IOException { synchronized (AUTO_LOCK) { if (!leaving) stopAutoNow(); } }

    private static void stopAutoNow() throws IOException {
        if (!shell("ps", "-A", "-o", "NAME").contains(AUTO)) return;
        if (!Wire.projecting(shell("content", "query", "--uri", "content://androidx.car.app.connection", "--projection", "CarConnectionState"))) return;
        shell("cmd", "activity", "force-stop", AUTO);
        autoStopped = true;
        send(Wire.AUTO, new byte[]{1});
        Log.i(TAG, "Android Auto dihentikan supaya Maps menampilkan peta");
        SystemClock.sleep(500);
    }

    private static String shell(String... cmd) throws IOException {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        p.getOutputStream().close();
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            for (String l; (l = r.readLine()) != null; ) sb.append(l).append('\n');
        }
        return sb.toString();
    }

    private interface Job { void run() throws Exception; }

    /** Semua thread bersifat wajib: bila satu berhenti, seluruh proses ditutup supaya tidak ada sisa di HP. */
    private static void thread(String name, Job job) {
        new Thread(() -> {
            try { job.run(); } catch (EOFException e) {
                Log.i(TAG, "J5 menutup sambungan");
            } catch (Throwable e) {
                Log.e(TAG, name, e);
                thread0(() -> fail(reason(e)));
                SystemClock.sleep(500);
            }
            quit();
        }, name).start();
    }

    private static void thread0(Runnable r) { new Thread(r).start(); }
}
