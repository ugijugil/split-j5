package id.petaj5;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Format data antara HP dan J5. Tanpa Android, supaya bisa diuji di komputer.
 *   Lewat ADB, HP ke J5: MAGIC, port, token. Port 0 = gagal, diikuti teks galat.
 *   Lewat TCP langsung, atau aliran "tcp:" ADB bila memakai kabel: J5 mengirim token, lalu
 *     HP ke J5: MAGIC, lebar, tinggi, lalu frame [panjang][jenis][isi]. Panjang 0 = tanda hidup.
 *     J5 ke HP: [jenis][isi], lihat TOUCH, BACK, PING.
 *   Layar kedua (split) memakai jenis berakhiran 2. SIZE dan SIZE2 mendahului gambar setiap kali ukurannya berganti.
 */
final class Wire {
    static final int MAGIC = 0x4a355031;                       // "J5P1"
    static final int DATA = 0, CONFIG = 1, ERROR = 2, PONG = 3, AUTO = 4,   // jenis frame dari HP
            SIZE = 5, DATA2 = 6, CONFIG2 = 7, SIZE2 = 8, ENDED2 = 9;
    static final int TOUCH = 1, BACK = 2, PING = 3, SYNC = 4, LEAVE = 5,            // jenis pesan dari J5
            LAYOUT = 6, PARKED = 7, TOUCH2 = 8, BACK2 = 9;
    static final int MAX_FRAME = 8 * 1024 * 1024, MAX_FINGERS = 10, TOKEN = 16;

    interface Frames {
        void size(int w, int h) throws IOException;
        void frame(int kind, byte[] data) throws IOException;
    }

    /** Menyusun ulang frame dari potongan byte dengan ukuran sembarang. */
    static final class Parser {
        private final Frames out;
        private final byte[] head = new byte[12];
        private int headLen, need = 12, kind, filled;
        private boolean started;
        private byte[] body;

        Parser(Frames out) { this.out = out; }

        void feed(byte[] b) throws IOException {
            int i = 0;
            while (i < b.length) {
                if (body == null) {
                    head[headLen++] = b[i++];
                    if (!started && headLen == 4 && i32(0) != MAGIC) throw new IOException("HP tidak menjalankan pengirim layar");
                    if (headLen < need) continue;
                    headLen = 0;
                    if (!started) { started = true; need = 5; out.size(i32(4), i32(8)); continue; }
                    int len = i32(0);
                    if (len < 0 || len > MAX_FRAME) throw new IOException("data dari HP rusak");
                    if (len == 0) continue;
                    kind = head[4];
                    body = new byte[len];
                    filled = 0;
                } else {
                    int n = Math.min(body.length - filled, b.length - i);
                    System.arraycopy(b, i, body, filled, n);
                    filled += n;
                    i += n;
                    if (filled < body.length) continue;
                    byte[] done = body;
                    body = null;
                    out.frame(kind, done);
                }
            }
        }

        private int i32(int o) {
            return (head[o] & 255) << 24 | (head[o + 1] & 255) << 16 | (head[o + 2] & 255) << 8 | head[o + 3] & 255;
        }
    }

    /** Satu kejadian sentuh; posisi 0..1 relatif terhadap layar supaya tidak bergantung resolusi. */
    static final class Touch {
        final int action;
        final int[] id;
        final float[] x, y;
        Touch(int action, int[] id, float[] x, float[] y) { this.action = action; this.id = id; this.x = x; this.y = y; }

        byte[] encode(boolean second) {
            try {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                DataOutputStream d = new DataOutputStream(b);
                d.writeByte(second ? TOUCH2 : TOUCH);
                d.writeInt(action);
                d.writeByte(id.length);
                for (int i = 0; i < id.length; i++) { d.writeByte(id[i]); d.writeFloat(x[i]); d.writeFloat(y[i]); }
                return b.toByteArray();
            } catch (IOException e) { throw new IllegalStateException(e); }
        }

        /** Dipanggil setelah byte jenis dibaca. */
        static Touch read(DataInputStream d) throws IOException {
            int action = d.readInt(), n = d.readUnsignedByte();
            if (n < 1 || n > MAX_FINGERS) throw new IOException("jumlah jari tidak sah");
            int[] id = new int[n];
            float[] x = new float[n], y = new float[n];
            for (int i = 0; i < n; i++) { id[i] = d.readUnsignedByte(); x[i] = clamp(d.readFloat()); y[i] = clamp(d.readFloat()); }
            return new Touch(action, id, x, y);
        }

        private static float clamp(float v) { return v >= 0 ? Math.min(v, 1) : 0; }   // NaN menjadi 0
    }

    private static final Pattern TOP = Pattern.compile("topActivity=ComponentInfo\\{([\\w.]+)/");

    /** Paket teratas di satu layar menurut "cmd activity stack list", atau null bila layar itu kosong. */
    static String topPackage(String list, int display) {
        boolean here = false;
        for (String line : list.split("\n")) {
            if (line.contains("displayId=")) here = line.matches(".*\\bdisplayId=" + display + "\\b.*");
            Matcher m = TOP.matcher(line);
            if (here && m.find()) return m.group(1);
        }
        return null;
    }

    /** Apakah di layar itu ada aplikasi dalam jendela kecil (picture-in-picture). */
    static boolean pinned(String list, int display) {
        boolean here = false;
        for (String line : list.split("\n")) {
            if (line.contains("displayId=")) here = line.matches(".*\\bdisplayId=" + display + "\\b.*");
            if (here && line.contains("mWindowingMode=pinned")) return true;
        }
        return false;
    }

    /** PING membawa jam J5, yang dikembalikan HP apa adanya untuk mengukur waktu bolak-balik. */
    static byte[] ping(long nanos) { return ByteBuffer.allocate(9).put((byte) PING).putLong(nanos).array(); }

    private static final Pattern ACTIVE = Pattern.compile("state=PlaybackState \\{state=(PLAYING|BUFFERING|CONNECTING|SKIPPING|3\\b|6\\b|8\\b)");

    /**
     * Laju tiap layar, dihitung ulang tiap setengah detik. blocked = bagian waktu pengiriman tertahan jaringan (0..1),
     * bits = yang terkirim selama itu. Bila sering tertahan, bits / waktu tertahan mendekati kemampuan jaringan.
     */
    static final class Pace {
        static final int MIN = 600_000;
        private final int max;
        private float now;
        private int calm;
        private boolean split;
        Pace(int max) { this.max = max; now = max; }

        int next(float blocked, long bits, boolean split) {
            if (split != this.split) { now = split ? now / 2 : Math.min(max, now * 1.5f); calm = 0; }
            this.split = split;
            if (blocked > 0.3f) {
                float room = 0.75f * bits / (0.5f * blocked) / (split ? 2 : 1);
                now = Math.min(now * 0.95f, Math.max(now * 0.6f, room));
                calm = 0;
            } else if (blocked < 0.15f && ++calm >= 3) now *= 1.08f;
            now = Math.max(Math.min(MIN, max), Math.min(max, now));
            return (int) now;
        }
    }

    /** Apakah pkg sedang memutar atau memuat media menurut "dumpsys media_session". */
    static boolean playing(String dump, String pkg) {
        for (int i = 0; (i = dump.indexOf("package=" + pkg, i)) >= 0; i++) {
            int e = i + 8 + pkg.length();
            if (e < dump.length() && (dump.charAt(e) == '.' || Character.isLetterOrDigit(dump.charAt(e)))) continue;
            int next = dump.indexOf("package=", i + 8), state = dump.indexOf("state=PlaybackState", i);
            if (state >= 0 && (next < 0 || state < next) && ACTIVE.matcher(dump).region(state, dump.length()).lookingAt()) return true;
        }
        return false;
    }

    static byte[] ints(int kind, int... v) {
        ByteBuffer b = ByteBuffer.allocate(1 + 4 * v.length).put((byte) kind);
        for (int i : v) b.putInt(i);
        return b.array();
    }

    /** Ukuran layar yang boleh diminta J5. */
    static boolean size(int w, int h) { return w >= 320 && w <= 4096 && h >= 320 && h <= 4096; }

    static final int GEAR = 557846597, SPEED = 557847519;     // properti pabrikan J5; gigi 1 = P

    /**
     * Apakah mobil parkir menurut keluaran "lshal debug ... --get" untuk GEAR dan SPEED. Hanya benar bila gigi terbaca P dari
     * mobil (timestamp 0 berarti belum pernah diisi) dan kecepatan 0. Keluaran yang tidak dikenali dianggap tidak parkir.
     */
    static boolean parked(String out) {
        Matcher g = property(out, GEAR), s = property(out, SPEED);
        return g != null && s != null && !g.group(1).equals("0") && g.group(2).equals("1") && s.group(2).equals("0");
    }

    private static Matcher property(String out, int id) {
        Matcher m = Pattern.compile("\\{\\.timestamp = (\\d+), \\.areaId = 0, \\.prop = " + id
                + ", \\.status = AVAILABLE, \\.value = \\{\\.int32Values = \\[1\\]\\{(-?\\d+)\\}").matcher(out);
        return m.find() ? m : null;
    }

    private static final Pattern ROOT = Pattern.compile("^\\s*(?:RootTask|Stack) id=(\\d+)");

    /** Nomor tugas utama milik pkg di layar selain display, atau -1. */
    static int taskElsewhere(String list, String pkg, int display) {
        int id = -1;
        for (String line : list.split("\n")) {
            Matcher r = ROOT.matcher(line);
            if (r.find()) id = line.matches(".*\\bdisplayId=" + display + "\\b.*") ? -1 : Integer.parseInt(r.group(1));
            Matcher m = TOP.matcher(line);
            if (id >= 0 && m.find() && m.group(1).equals(pkg)) return id;
        }
        return -1;
    }

    /** Jawaban penyedia CarConnection milik Android Auto; 2 = sedang tampil di layar mobil. */
    static boolean projecting(String reply) { return reply.matches("(?s).*\\bCarConnectionState=2\\b.*"); }

    /** Apakah potongan H.264 ini berisi gambar utuh (IDR), sehingga bisa ditampilkan tanpa gambar sebelumnya. */
    static boolean keyFrame(byte[] d) {
        for (int i = 0; i + 3 < d.length && i < 512; i++)
            if (d[i] == 0 && d[i + 1] == 0 && d[i + 2] == 1) {
                int type = d[i + 3] & 31;
                if (type == 5) return true;
                if (type == 1) return false;
            }
        return false;
    }

    static boolean mapLink(String uri) { return uri.length() < 8192 && uri.matches("(?s)(https?|geo|google\\.navigation):.*"); }

    /** Apakah salah satu alamat di keluaran "ip -4 -o addr" adalah host. */
    static boolean owns(String addrs, String host) { return validHost(host) && addrs.contains(" inet " + host + "/"); }

    static boolean validHost(String s) {
        if (s == null || !s.matches("\\d{1,3}(\\.\\d{1,3}){3}")) return false;
        for (String p : s.split("\\.")) if (Integer.parseInt(p) > 255) return false;
        return true;
    }

    /** Alamat tersimpan dipakai hanya bila masih satu jaringan (/24) dengan gateway; selain itu HP adalah hotspotnya. */
    static String target(String saved, String gateway) {
        if (!validHost(gateway)) return saved == null ? "" : saved;
        if (!validHost(saved)) return gateway;
        String net = gateway.substring(0, gateway.lastIndexOf('.') + 1);
        return saved.startsWith(net) ? saved : gateway;
    }

    /** Alamat IPv4 dari angka little-endian milik WifiManager. */
    static String ip(int v) { return (v & 255) + "." + (v >> 8 & 255) + "." + (v >> 16 & 255) + "." + (v >>> 24); }
}
