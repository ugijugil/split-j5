package id.petaj5;

import android.content.Context;
import android.util.Log;

import java.nio.charset.StandardCharsets;

/**
 * Membaca posisi P terus-menerus lewat ADB di dalam J5 sendiri. Jalur resmi Android tidak dipakai, karena di J5 giginya selalu
 * terbaca P walau tidak pernah diisi mobil. Apa pun yang gagal, terlambat, atau tidak dikenali berarti tidak parkir.
 */
final class Parking {
    interface Listener {
        /** Dipanggil dari thread pembaca, beberapa kali tiap detik selama mobil parkir. */
        void parked();
        /** Dipanggil sekali; sesudahnya tidak ada kabar lagi. */
        void lost(String reason);
    }

    private static final String H = "android.hardware.automotive.vehicle@2.0::IVehicle/default";
    private static final int STALE_MS = 1000;
    private final Listener listener;
    private volatile boolean stopped;
    volatile boolean lost;
    private volatile AdbClient adb;

    Parking(Context c, Listener l) {
        listener = l;
        new Thread(() -> run(c), "parkir").start();
    }

    void stop() {
        stopped = true;
        AdbClient a = adb;
        if (a != null) new Thread(a::close).start();
    }

    private void run(Context c) {
        String reason = "Posisi P tidak terbaca. Pastikan ADB di J5 aktif.";
        try {
            AdbClient a = adb = new AdbClient("127.0.0.1", 5555, 3000);
            a.connect(Session.key(c), "petaj5@headunit", () -> { });
            AdbClient.Stream s = a.open("exec:while :; do lshal debug " + H + " --get " + Wire.GEAR + " 2>&1; lshal debug " + H + " --get "
                    + Wire.SPEED + " 2>&1; echo == || exit; sleep 0.15; done");
            StringBuilder text = new StringBuilder();
            long since = System.nanoTime();
            while (!stopped) {
                byte[] b = s.read(STALE_MS);
                if (b == null) break;
                text.append(new String(b, StandardCharsets.UTF_8));
                int end = text.indexOf("==\n");
                if (end >= 0) {
                    boolean ok = Wire.parked(text.substring(0, end));
                    text.delete(0, end + 3);
                    if (!ok) { reason = "YouTube hanya tampil saat mobil di P."; break; }
                    since = System.nanoTime();
                    if (!stopped) listener.parked();
                } else if (System.nanoTime() - since > STALE_MS * 1_000_000L || text.length() > 10_000) break;
            }
        } catch (Exception e) { if (!stopped) Log.w("SplitJ5", "posisi P", e); }
        AdbClient a = adb;
        if (a != null) a.close();
        lost = true;
        if (!stopped) { Log.i("SplitJ5", "bukan parkir: " + reason); listener.lost(reason); }
    }
}
