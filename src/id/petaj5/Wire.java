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
 */
final class Wire {
    static final int MAGIC = 0x4a355031;                       // "J5P1"
    static final int DATA = 0, CONFIG = 1, ERROR = 2, PONG = 3, AUTO = 4;  // jenis frame dari HP
    static final int TOUCH = 1, BACK = 2, PING = 3, SYNC = 4, LEAVE = 5;            // jenis pesan dari J5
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

        byte[] encode() {
            try {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                DataOutputStream d = new DataOutputStream(b);
                d.writeByte(TOUCH);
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

    /** PING membawa jam J5, yang dikembalikan HP apa adanya untuk mengukur waktu bolak-balik. */
    static byte[] ping(long nanos) { return ByteBuffer.allocate(9).put((byte) PING).putLong(nanos).array(); }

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
