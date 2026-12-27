package id.petaj5;

import android.content.Context;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.SystemClock;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.SocketTimeoutException;

/** ADB lewat kabel ke HP yang dicolok ke mobil. */
final class UsbLink implements AdbClient.Link {
    private static final int CHUNK = 16 * 1024;
    private final UsbDeviceConnection conn;
    private final UsbInterface face;
    private final UsbEndpoint epIn, epOut;
    private volatile int timeout = 5000;
    private boolean closed;

    /** HP yang USB debugging-nya aktif, atau null. */
    static UsbDevice find(Context c) {
        for (UsbDevice d : c.getSystemService(UsbManager.class).getDeviceList().values()) if (adb(d) != null) return d;
        return null;
    }

    private static UsbInterface adb(UsbDevice d) {
        for (int i = 0; i < d.getInterfaceCount(); i++) {
            UsbInterface f = d.getInterface(i);
            if (f.getInterfaceClass() == UsbConstants.USB_CLASS_VENDOR_SPEC && f.getInterfaceSubclass() == 0x42 && f.getInterfaceProtocol() == 1) return f;
        }
        return null;
    }

    UsbLink(Context c, UsbDevice d) throws IOException {
        face = adb(d);
        UsbEndpoint in = null, out = null;
        for (int i = 0; face != null && i < face.getEndpointCount(); i++) {
            UsbEndpoint e = face.getEndpoint(i);
            if (e.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
            if (e.getDirection() == UsbConstants.USB_DIR_IN) in = e; else out = e;
        }
        if (in == null || out == null) throw new IOException("USB debugging tidak aktif");
        epIn = in;
        epOut = out;
        conn = c.getSystemService(UsbManager.class).openDevice(d);
        if (conn == null) throw new IOException("USB tidak bisa dibuka");
        if (!conn.claimInterface(face, true)) { conn.close(); throw new IOException("USB sedang dipakai aplikasi lain"); }
        // Membuang sisa data sesi sebelumnya, yang bisa terpotong di tengah paket.
        byte[] rest = new byte[CHUNK];
        for (int i = 0; i < 64 && conn.bulkTransfer(epIn, rest, CHUNK, 50) >= 0; i++) { }
    }

    @Override public InputStream in() {
        return new InputStream() {
            @Override public int read() throws IOException { byte[] b = new byte[1]; return read(b, 0, 1) < 0 ? -1 : b[0] & 255; }
            // Panjang yang diminta harus sama dengan paket ADB, jadi aliran ini tidak boleh dibungkus buffer.
            @Override public int read(byte[] b, int off, int len) throws IOException {
                if (len == 0) return 0;
                while (true) { int n = move(epIn, b, off, len); if (n > 0) return n; }
            }
        };
    }

    @Override public OutputStream out() {
        return new OutputStream() {
            @Override public void write(int v) throws IOException { write(new byte[]{(byte) v}, 0, 1); }
            @Override public void write(byte[] b, int off, int len) throws IOException {
                boolean full = len > 0 && len % epOut.getMaxPacketSize() == 0;
                for (int n; len > 0; off += n, len -= n) n = move(epOut, b, off, len);
                if (full) move(epOut, b, 0, 0);   // tanpa paket kosong ini, HP mengira masih ada lanjutannya
            }
        };
    }

    private int move(UsbEndpoint e, byte[] b, int off, int len) throws IOException {
        int limit = timeout;
        long t = SystemClock.elapsedRealtime();
        int n = conn.bulkTransfer(e, b, off, Math.min(len, CHUNK), limit);
        if (n >= 0) return n;
        if (limit > 0 && SystemClock.elapsedRealtime() - t >= limit - 50) throw new SocketTimeoutException();
        throw new IOException("kabel USB terputus");
    }

    @Override public void timeout(int ms) { timeout = ms; }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        conn.releaseInterface(face);
        conn.close();
    }
}
