// Dari OpenLinko (c) 2026 GodrezJr2, lisensi MIT; lihat LICENSE-openlinko.txt. Diubah: nama paket, Base64, beberapa aliran dua arah (Stream), dan sambungan USB (Link).
package id.petaj5;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

import javax.crypto.Cipher;

/** Minimal ADB wire-protocol client (CNXN / AUTH / OPEN shell) over TCP or USB. */
final class AdbClient {
    static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f,
            OKAY = 0x59414b4f, CLSE = 0x45534c43, WRTE = 0x45545257;
    static final int VERSION = 0x01000001, MAXDATA = 256 * 1024;
    static final int AUTH_TOKEN = 1, AUTH_SIGNATURE = 2, AUTH_RSAPUBLICKEY = 3;

    static final class Msg { int cmd, a0, a1; byte[] data; }

    /** Jalur byte ke adbd. */
    interface Link {
        InputStream in() throws IOException;
        OutputStream out() throws IOException;
        void timeout(int ms) throws IOException;
        void close() throws IOException;
    }

    private static final class Tcp implements Link {
        private final Socket sock = new Socket();
        Tcp(String host, int port, int timeoutMs) throws IOException {
            sock.setTcpNoDelay(true);
            sock.connect(new InetSocketAddress(host, port), timeoutMs);
        }
        @Override public InputStream in() throws IOException { return new BufferedInputStream(sock.getInputStream()); }
        @Override public OutputStream out() throws IOException { return sock.getOutputStream(); }
        @Override public void timeout(int ms) throws IOException { sock.setSoTimeout(ms); }
        @Override public void close() throws IOException { sock.close(); }
    }

    private final Link link;
    private final DataInputStream in;
    private final OutputStream out;
    private final boolean joined;
    private int nextId = 1;

    AdbClient(String host, int port, int timeoutMs) throws IOException {
        this(new Tcp(host, port, timeoutMs), timeoutMs, true);
    }

    /** Lewat USB, kepala dan isi paket harus dikirim terpisah; joined = false. */
    AdbClient(Link link, int timeoutMs, boolean joined) throws IOException {
        this.link = link;
        this.joined = joined;
        link.timeout(timeoutMs);
        in = new DataInputStream(link.in());
        out = new BufferedOutputStream(link.out(), MAXDATA + 24);
    }

    void close() {
        // Lewat USB, HP tidak tahu sambungan ditutup kecuali diberi tahu.
        if (!joined && !dead) try { link.timeout(300); for (Stream s : streams.values()) s.close(); } catch (IOException ignored) { }
        try { link.close(); } catch (IOException ignored) { }
    }

    private synchronized void send(int cmd, int a0, int a1, byte[] data) throws IOException {
        if (data == null) data = new byte[0];
        int sum = 0;
        for (byte b : data) sum += b & 0xff;
        ByteBuffer h = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        h.putInt(cmd).putInt(a0).putInt(a1).putInt(data.length).putInt(sum).putInt(~cmd);
        out.write(h.array());
        if (!joined) out.flush();
        out.write(data);
        out.flush();
    }

    private Msg read() throws IOException {
        byte[] hb = new byte[24];
        in.readFully(hb);
        ByteBuffer h = ByteBuffer.wrap(hb).order(ByteOrder.LITTLE_ENDIAN);
        Msg m = new Msg();
        m.cmd = h.getInt(); m.a0 = h.getInt(); m.a1 = h.getInt();
        int len = h.getInt(); h.getInt();
        int magic = h.getInt();
        if (magic != ~m.cmd) throw new IOException("bad adb magic");
        if (len < 0 || len > 4 * MAXDATA) throw new IOException("bad adb length " + len);
        m.data = new byte[len];
        in.readFully(m.data);
        return m;
    }

    /** Handshake. If adbd does not know our key yet it shows "Allow debugging?" on screen. */
    void connect(KeyPair kp, String keyName, Runnable onPrompt) throws Exception {
        send(CNXN, VERSION, MAXDATA, "host::\0".getBytes(StandardCharsets.UTF_8));
        boolean signed = false;
        while (true) {
            Msg m = read();
            if (m.cmd == CNXN) {
                link.timeout(0);
                Thread t = new Thread(this::pump, "adb-baca");
                t.setDaemon(true);
                t.start();
                return;
            }
            if (!joined && m.cmd != AUTH) continue;   // sisa sesi sebelumnya di kabel yang sama
            if (m.cmd != AUTH || m.a0 != AUTH_TOKEN)
                throw new IOException("unexpected adb reply 0x" + Integer.toHexString(m.cmd));
            if (!signed) {
                send(AUTH, AUTH_SIGNATURE, 0, sign(kp.getPrivate(), m.data));
                signed = true;
            } else {
                String pub = encodePublicKey((RSAPublicKey) kp.getPublic()) + " " + keyName + "\0";
                send(AUTH, AUTH_RSAPUBLICKEY, 0, pub.getBytes(StandardCharsets.UTF_8));
                if (onPrompt != null) onPrompt.run();
                link.timeout(120_000); // give the user time to tap Allow
            }
        }
    }

    /** Satu aliran di dalam sambungan ADB. Beberapa aliran berbagi satu sambungan, supaya semuanya muat di satu kabel USB. */
    final class Stream {
        private final int id;
        private int peer;                 // id aliran di sisi adbd; 0 = belum terbuka
        private boolean canWrite, closed; // adbd hanya menerima satu paket sebelum membalas OKAY
        private final ArrayDeque<byte[]> got = new ArrayDeque<>();
        private Stream(int id) { this.id = id; }

        /**
         * Potongan data berikutnya, atau null bila aliran sudah ditutup. waitMs 0 = tanpa batas.
         * Balasan ke adbd baru dikirim di sini, jadi pengirim ikut melambat bila penerima tidak sempat membaca.
         */
        byte[] read(int waitMs) throws IOException {
            byte[] b;
            int p;
            synchronized (this) {
                await(() -> !got.isEmpty() || closed, waitMs);
                b = got.pollFirst();
                p = peer;
                if (b == null || closed) return b;
            }
            send(OKAY, id, p, null);
            return b;
        }

        /** Menunggu sampai adbd siap menerima. */
        void write(byte[] data, int off, int len) throws IOException {
            for (int end = off + len; off < end; ) {
                int to = Math.min(end, off + 32 * 1024), p;
                synchronized (this) {
                    await(() -> canWrite || closed, 0);
                    if (closed) throw new IOException("aliran tertutup");
                    canWrite = false;
                    p = peer;
                }
                send(WRTE, id, p, Arrays.copyOfRange(data, off, to));
                off = to;
            }
        }

        void close() {
            synchronized (this) {
                if (closed) return;
                closed = true;
                notifyAll();
            }
            streams.remove(id);
            try { send(CLSE, id, peer, null); } catch (IOException ignored) { }
        }

        private synchronized void on(Msg m) {
            if (m.cmd == OKAY) { peer = m.a0; canWrite = true; }
            else if (m.cmd == WRTE) got.addLast(m.data);
            else if (m.cmd == CLSE) closed = true;
            notifyAll();
        }

        private void await(BooleanSupplier ready, int waitMs) throws IOException {
            long end = System.nanoTime() + waitMs * 1_000_000L;
            while (!ready.getAsBoolean()) {
                long left = waitMs == 0 ? 0 : (end - System.nanoTime()) / 1_000_000;
                if (waitMs != 0 && left <= 0) throw new SocketTimeoutException();
                try { wait(left); } catch (InterruptedException e) { throw new IOException("dihentikan"); }
            }
        }
    }

    private final Map<Integer, Stream> streams = new ConcurrentHashMap<>();
    private volatile boolean dead;

    /** Meneruskan setiap paket ke alirannya sampai sambungan putus. */
    private void pump() {
        try {
            while (true) {
                Msg m = read();
                Stream s = streams.get(m.a1);
                if (s == null) { if (m.cmd == WRTE) send(CLSE, m.a1, m.a0, null); continue; }
                s.on(m);
                if (m.cmd == CLSE) streams.remove(m.a1);
            }
        } catch (IOException ignored) { }
        dead = true;
        for (Stream s : streams.values()) synchronized (s) { s.closed = true; s.notifyAll(); }
    }

    /** Membuka layanan adbd, misalnya "exec:perintah" atau "tcp:1234". */
    Stream open(String name) throws IOException {
        Stream s;
        synchronized (streams) { s = new Stream(nextId++); }
        streams.put(s.id, s);
        if (dead) throw new IOException("sambungan ADB terputus");
        send(OPEN, s.id, 0, (name + "\0").getBytes(StandardCharsets.UTF_8));
        synchronized (s) {
            s.await(() -> s.peer != 0 || s.closed, 10_000);
            if (s.peer == 0) throw new IOException("ADB menolak " + name.split(":")[0]);
        }
        return s;
    }

    /** Menjalankan layanan sampai selesai dan mengembalikan keluarannya. */
    String service(String name) throws IOException {
        Stream s = open(name);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try { for (byte[] b; (b = s.read(10_000)) != null; ) o.write(b); } finally { s.close(); }
        return o.toString("UTF-8");
    }

    // adbd verifies RSA_verify(NID_sha1, token): PKCS#1 v1.5 type-1 over SHA-1 DigestInfo + raw token.
    private static final byte[] SHA1_DIGESTINFO = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
            0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    static byte[] sign(PrivateKey key, byte[] token) throws Exception {
        Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        c.init(Cipher.ENCRYPT_MODE, key);
        c.update(SHA1_DIGESTINFO);
        return c.doFinal(token);
    }

    /** Android's adb public key format (android_pubkey_encode), base64. */
    static String encodePublicKey(RSAPublicKey pk) {
        BigInteger n = pk.getModulus();
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = n.mod(r32).modInverse(r32).negate().mod(r32);
        BigInteger rr = BigInteger.ONE.shiftLeft(4096).mod(n);
        ByteBuffer b = ByteBuffer.allocate(4 + 4 + 256 + 256 + 4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64);
        b.putInt(n0inv.intValue());
        b.put(littleEndian(n, 256));
        b.put(littleEndian(rr, 256));
        b.putInt(pk.getPublicExponent().intValue());
        return Base64.getEncoder().encodeToString(b.array());
    }

    private static byte[] littleEndian(BigInteger v, int len) {
        byte[] be = v.toByteArray();
        byte[] o = new byte[len];
        for (int i = 0; i < len && i < be.length; i++) o[i] = be[be.length - 1 - i];
        return o;
    }
}
