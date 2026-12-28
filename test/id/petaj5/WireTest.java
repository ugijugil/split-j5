package id.petaj5;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.util.*;
import java.util.concurrent.TimeUnit;

public final class WireTest {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    public static void main(String[] a) throws Exception {
        usb();
        // Frame harus sama untuk ukuran potongan apa pun
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(b);
        d.writeInt(Wire.MAGIC); d.writeInt(1440); d.writeInt(1664);
        byte[][] bodies = {{1, 2, 3}, {}, new byte[70000], {9}};
        new Random(1).nextBytes(bodies[2]);
        for (byte[] x : bodies) { d.writeInt(x.length); d.writeByte(x.length == 3 ? Wire.CONFIG : Wire.DATA); d.write(x); }
        for (int step : new int[]{1, 4, 5, 13, 4096, 1 << 20}) {
            List<byte[]> got = new ArrayList<>();
            int[] size = new int[2], kinds = new int[3];
            Wire.Parser p = new Wire.Parser(new Wire.Frames() {
                public void size(int w, int h) { size[0] = w; size[1] = h; }
                public void frame(int k, byte[] x) { kinds[k]++; got.add(x); }
            });
            byte[] all = b.toByteArray();
            for (int i = 0; i < all.length; i += step) p.feed(Arrays.copyOfRange(all, i, Math.min(all.length, i + step)));
            check(size[0] == 1440 && size[1] == 1664, "ukuran " + step);
            check(got.size() == 3 && Arrays.equals(got.get(1), bodies[2]) && got.get(2)[0] == 9, "frame " + step);
            check(kinds[Wire.CONFIG] == 1 && kinds[Wire.DATA] == 2, "jenis " + step);
        }
        Wire.Parser bad = new Wire.Parser(new Wire.Frames() { public void size(int w, int h) { } public void frame(int k, byte[] x) { } });
        boolean threw = false;
        try { bad.feed("sh: app_process: not found".getBytes()); } catch (IOException e) { threw = true; }
        check(threw, "teks galat shell harus ditolak");

        DataInputStream in = new DataInputStream(new ByteArrayInputStream(
                new Wire.Touch(261, new int[]{0, 7}, new float[]{.25f, 2f}, new float[]{Float.NaN, .5f}).encode(false)));
        check(in.readUnsignedByte() == Wire.TOUCH, "jenis sentuh");
        Wire.Touch t = Wire.Touch.read(in);
        check(t.action == 261 && t.id[1] == 7 && t.x[0] == .25f && t.x[1] == 1 && t.y[0] == 0 && t.y[1] == .5f && in.available() == 0, "sentuh");

        check(Wire.validHost("192.168.43.1") && !Wire.validHost("1.2.3.256") && !Wire.validHost("a.b.c.d") && !Wire.validHost(""), "alamat");
        check(Wire.ip(0x012BA8C0).equals("192.168.43.1"), "gateway");
        check(Wire.target("192.168.18.89", "10.78.154.195").equals("10.78.154.195"), "pindah ke hotspot");
        check(Wire.target("192.168.18.89", "192.168.18.1").equals("192.168.18.89"), "tetap di Wi-Fi rumah");
        check(Wire.target(null, "10.0.0.1").equals("10.0.0.1") && Wire.target("1.2.3.4", "").equals("1.2.3.4"), "alamat awal");
        String list = "RootTask id=9 bounds=[0,0][1,1] displayId=12 userId=0\n  taskId=9: a.b/a.b.C visible=true topActivity=ComponentInfo{com.video/x.Y}\n\n"
                + "RootTask id=5 bounds=[0,0][1,1] displayId=1 userId=0\n  taskId=5: a.b/a.b.C visible=true topActivity=ComponentInfo{com.maps/x.Y}\n"
                + "RootTask id=4 bounds=[0,0][1,1] displayId=1 userId=0\n  taskId=4: a.b/a.b.C visible=false topActivity=ComponentInfo{com.lain/x.Y}\n";
        check("com.maps".equals(Wire.topPackage(list, 1)) && "com.video".equals(Wire.topPackage(list, 12)) && Wire.topPackage(list, 2) == null, "aplikasi teratas");
        check(Wire.taskElsewhere(list, "com.maps", 12) == 5 && Wire.taskElsewhere(list, "com.maps", 1) == -1 && Wire.taskElsewhere(list, "x.y", 1) == -1, "tugas di layar lain");
        check(Wire.mapLink("http://maps.google.com/maps?q=x") && Wire.mapLink("geo:0,0?q=x") && Wire.mapLink("google.navigation:q=x")
                && !Wire.mapLink("content://a/b") && !Wire.mapLink("-n x"), "tautan peta");
        check(Wire.projecting("Row: 0 CarConnectionState=2\n") && !Wire.projecting("Row: 0 CarConnectionState=0\n")
                && !Wire.projecting("Row: 0 CarConnectionState=20\n") && !Wire.projecting("No result found.\n"), "Android Auto aktif");
        String addrs = "94: swlan0    inet 10.78.154.195/24 brd 10.78.154.255 scope global swlan0\n";
        check(Wire.owns(addrs, "10.78.154.195") && !Wire.owns(addrs, "10.78.154.19") && !Wire.owns(addrs, "10.78.154.255") && !Wire.owns(addrs, ""), "alamat milik HP");
        check(Wire.keyFrame(new byte[]{0, 0, 0, 1, 0x65, 9}) && Wire.keyFrame(new byte[]{0, 0, 0, 1, 0x67, 1, 0, 0, 0, 1, 0x68, 1, 0, 0, 1, 0x25, 1})
                && !Wire.keyFrame(new byte[]{0, 0, 0, 1, 0x41, 0, 0, 1, 0x65}) && !Wire.keyFrame(new byte[]{0, 0, 1}), "gambar utuh");
        String gear = "{.timestamp = 7606899000, .areaId = 0, .prop = 557846597, .status = AVAILABLE, .value = {.int32Values = [1]{1}, .floatValues = [0]{}}}\n",
                speed = "{.timestamp = 0, .areaId = 0, .prop = 557847519, .status = AVAILABLE, .value = {.int32Values = [1]{0}, .floatValues = [0]{}}}\n";
        check(Wire.parked(gear + speed), "parkir");
        for (String no : new String[]{"", gear, speed, gear.replace("{1}", "{2}") + speed, gear.replace("{1}", "{10}") + speed, gear.replace("{1}", "{-1}") + speed,
                gear.replace("7606899000", "0") + speed, gear + speed.replace("]{0}, .f", "]{5}, .f"), gear.replace("AVAILABLE", "UNAVAILABLE") + speed,
                gear.replace("557846597", "557846598") + speed, "error: could not find service\n"}) check(!Wire.parked(no), "bukan parkir: " + no);
        String ms = "  package=a.b\n state=PlaybackState {state=%s, x}\n  package=a.b.c\n state=PlaybackState {state=PLAYING(3), x}\n";
        check(Wire.playing(String.format(ms, "PLAYING(3)"), "a.b") && !Wire.playing(String.format(ms, "PAUSED(2)"), "a.b")
                && !Wire.playing("package=a.b\npackage=c\nstate=PlaybackState {state=PLAYING", "a.b"), "sedang memutar");
        check(Wire.playing(String.format(ms, "BUFFERING(6)"), "a.b") && !Wire.playing(String.format(ms, "STOPPED(1)"), "a.b"), "sedang memuat");
        String pip = "RootTask id=1 bounds=[0,0][9,9] displayId=0 userId=0\n configuration={ mWindowingMode=fullscreen }\n\nRootTask id=2 bounds=[668,1270][1208,1900] displayId=29 userId=0\n configuration={ mWindowingMode=pinned }";
        check(Wire.pinned(pip, 29) && !Wire.pinned(pip, 0) && !Wire.pinned(pip, 2), "jendela kecil");
        byte[] layout = Wire.ints(Wire.LAYOUT, 720, 1568, 720, 1568);
        check(layout.length == 17 && layout[0] == Wire.LAYOUT && java.nio.ByteBuffer.wrap(layout).getInt(13) == 1568, "susunan split");
        check(Wire.size(720, 1568) && !Wire.size(0, 1568) && !Wire.size(720, 5000), "ukuran split");
        Wire.Pace pace = new Wire.Pace(4_000_000);
        check(pace.next(0, 0, false) == 4_000_000 && pace.next(0, 0, true) == 2_000_000 && pace.next(1, 2_000_000, true) == 1_500_000, "laju turun");
        for (int i = 0; i < 20; i++) pace.next(1, 0, true);
        check(pace.next(.2f, 0, true) == Wire.Pace.MIN, "laju terendah");
        for (int i = 0; i < 60; i++) pace.next(0, 0, true);
        check(pace.next(0, 0, true) == 4_000_000, "laju pulih");
        Vsync.last = 1_000_000_000L; Vsync.period = 16_000_000;
        check(Vsync.next(1_001_000_000L, 0) == 1_016_000_000L && Vsync.next(1_013_000_000L, 0) == 1_032_000_000L, "penyegaran berikutnya");
        check(Vsync.next(1_001_000_000L, 1_016_000_000L) == 1_032_000_000L && Vsync.next(3_000_000_000L, 0) == 3_000_000_000L, "gambar berurutan");
        byte[] ping = Wire.ping(123456789012L);
        check(ping[0] == Wire.PING && java.nio.ByteBuffer.wrap(ping, 1, 8).getLong() == 123456789012L, "ping");
        auth();
        System.out.println("Uji lulus");
    }

    /** Kunci dibandingkan dengan keluaran program adb asli, supaya HP menerima izin "Selalu izinkan". */
    static void auth() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair k = g.generateKeyPair();
        byte[] token = new byte[20];
        new Random(2).nextBytes(token);
        Signature v = Signature.getInstance("NONEwithRSA");
        v.initVerify(k.getPublic());
        byte[] der = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};
        v.update(der); v.update(token);
        check(v.verify(AdbClient.sign(k.getPrivate(), token)), "tanda tangan");
        Path adb = Paths.get(System.getProperty("user.home"), "Library/Android/sdk/platform-tools/adb");
        if (!Files.exists(adb)) return;
        Path f = Files.createTempFile("adb", ".key");
        try {
            Files.writeString(f, "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder(64, new byte[]{10}).encodeToString(k.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n");
            Process p = new ProcessBuilder(adb.toString(), "pubkey", f.toString()).start();
            String out = new String(p.getInputStream().readAllBytes());
            p.waitFor(10, TimeUnit.SECONDS);
            check(out.split(" ")[0].trim().equals(AdbClient.encodePublicKey((RSAPublicKey) k.getPublic())), "format kunci adb");
        } finally { Files.delete(f); }
    }

    /** adbd tiruan lewat "USB": tiap write() adalah satu transfer, dan read() harus meminta tepat sepanjang paket. */
    static final class FakeUsb implements AdbClient.Link {
        final java.util.concurrent.LinkedBlockingQueue<byte[]> toPc = new java.util.concurrent.LinkedBlockingQueue<>();
        final List<String> opened = new ArrayList<>();
        final RSAPublicKey known;
        final byte[] token = new byte[20];
        java.nio.ByteBuffer head;
        boolean prompted;
        FakeUsb(RSAPublicKey known) { this.known = known; new Random(5).nextBytes(token); }

        void reply(int cmd, int a0, int a1, byte[] d) {
            toPc.add(java.nio.ByteBuffer.allocate(24).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(cmd).putInt(a0).putInt(a1).putInt(d.length).putInt(0).putInt(~cmd).array());
            if (d.length > 0) toPc.add(d);
        }
        void transfer(byte[] b) throws Exception {
            if (head == null) {
                check(b.length == 24, "kepala paket USB harus satu transfer 24 byte, bukan " + b.length);
                head = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                if (head.getInt(12) > 0) return;
                b = new byte[0];
            }
            int cmd = head.getInt(0), a0 = head.getInt(4);
            check(b.length == head.getInt(12), "isi paket USB harus satu transfer");
            head = null;
            if (cmd == AdbClient.CNXN) reply(AdbClient.AUTH, AdbClient.AUTH_TOKEN, 0, token);
            else if (cmd == AdbClient.AUTH && a0 == AdbClient.AUTH_SIGNATURE) {
                javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding");
                boolean ok = false;
                if (known != null) { c.init(javax.crypto.Cipher.DECRYPT_MODE, known); byte[] v = c.doFinal(b); ok = Arrays.equals(Arrays.copyOfRange(v, v.length - 20, v.length), token); }
                if (ok) reply(AdbClient.CNXN, AdbClient.VERSION, 4096, "device::".getBytes()); else reply(AdbClient.AUTH, AdbClient.AUTH_TOKEN, 0, token);
            } else if (cmd == AdbClient.AUTH) { prompted = true; reply(AdbClient.CNXN, AdbClient.VERSION, 4096, "device::".getBytes()); }
            else if (cmd == AdbClient.OPEN) {
                opened.add(new String(b));
                reply(AdbClient.OKAY, 7, a0, new byte[0]);
                reply(AdbClient.WRTE, 7, a0, "restarting in TCP mode port: 5555\n".getBytes());
                reply(AdbClient.CLSE, 7, a0, new byte[0]);
            }
        }
        @Override public InputStream in() {
            return new InputStream() {
                @Override public int read() { throw new AssertionError("baca per byte lewat USB"); }
                @Override public int read(byte[] b, int off, int len) throws IOException {
                    byte[] d;
                    try { d = toPc.poll(3, TimeUnit.SECONDS); } catch (InterruptedException e) { throw new IOException(e); }
                    if (d == null) throw new IOException("adbd tiruan diam");
                    check(len == d.length, "baca USB " + len + " untuk paket " + d.length);
                    System.arraycopy(d, 0, b, off, len);
                    return len;
                }
            };
        }
        @Override public OutputStream out() {
            return new OutputStream() {
                @Override public void write(int v) { throw new AssertionError("tulis per byte lewat USB"); }
                @Override public void write(byte[] b, int off, int len) throws IOException {
                    try { transfer(Arrays.copyOfRange(b, off, off + len)); } catch (IOException e) { throw e; } catch (Exception e) { throw new IOException(e); }
                }
            };
        }
        @Override public void timeout(int ms) { }
        @Override public void close() { }
    }

    static void usb() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair k = g.generateKeyPair();
        for (boolean known : new boolean[]{true, false}) {
            FakeUsb f = new FakeUsb(known ? (RSAPublicKey) k.getPublic() : null);
            boolean[] asked = new boolean[1];
            AdbClient c = new AdbClient(f, 1000, false);
            c.connect(k, "uji", () -> asked[0] = true);
            check(c.service("tcpip:5555").startsWith("restarting in TCP mode"), "balasan tcpip");
            check(f.opened.equals(List.of("tcpip:5555\0")), "layanan yang dibuka " + f.opened);
            check(asked[0] == !known && f.prompted == !known, "izin hanya diminta untuk kunci baru");
        }
    }
}
