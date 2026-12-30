package id.petaj5;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Menjaga layar J5 tetap hidup saat HP dikunci. Di Samsung, layar virtual ikut tidur bersama layar utama.
 * Jadi saat HP tidur: HP dibangunkan dalam keadaan terkunci, lalu hanya panelnya yang dimatikan ("mode saku").
 * Tombol daya berikutnya menyalakan panel lagi di layar kunci.
 */
@SuppressLint({"PrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi"})
final class Pocket {
    private static final String TAG = "SplitJ5";
    private final PowerManager pm;
    private final PowerManager.WakeLock lock;
    private final Object power;
    private Method displayInteractive;    // Android 14 ke atas
    private boolean pocket, stopped;
    private long since;

    @SuppressWarnings("deprecation")
    Pocket(Context shell) throws Exception {
        Constructor<?> c = null;
        for (Constructor<?> x : PowerManager.class.getDeclaredConstructors()) if (x.getParameterCount() == 4) c = x;
        if (c == null) throw new NoSuchMethodException("PowerManager");
        c.setAccessible(true);
        power = service("power", "android.os.IPowerManager");
        try { displayInteractive = power.getClass().getMethod("isDisplayInteractive", int.class); } catch (NoSuchMethodException ignored) { }
        pm = (PowerManager) c.newInstance(shell, power,
                service("thermalservice", "android.os.IThermalService"), new Handler(Looper.getMainLooper()));
        lock = pm.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "petaj5:saku");
        lock.setReferenceCounted(false);
    }

    /**
     * Apakah layar utama HP bangun. PowerManager.isInteractive() tidak cukup: nilainya tetap benar selama ada grup layar lain
     * yang hidup, misalnya milik Android Auto, padahal layar J5 sudah ikut tidur bersama layar utama.
     */
    private boolean awake() {
        if (displayInteractive != null) try {
            return (Boolean) displayInteractive.invoke(power, Display.DEFAULT_DISPLAY);
        } catch (Exception e) { Log.w(TAG, "isDisplayInteractive", e); displayInteractive = null; }
        return pm.isInteractive();
    }

    void loop() {
        Log.i(TAG, "keadaan layar utama dibaca " + (displayInteractive != null ? "per layar" : "secara umum"));
        while (true) {
            if (!awake()) try {
                // Sedang mode saku berarti pengguna menekan tombol daya untuk melihat layar kunci; selain itu HP baru tidur.
                if (pocket) wakePanel(); else hold();
            } catch (Exception e) { Log.w(TAG, "mode saku", e); SystemClock.sleep(3000); }
            keepPanelOff();
            SystemClock.sleep(200);
        }
    }

    private void wakeUp() throws Exception {
        PowerManager.class.getMethod("wakeUp", long.class, int.class, String.class).invoke(pm, SystemClock.uptimeMillis(), 2, "petaj5");
        for (int i = 0; i < 20 && !awake(); i++) SystemClock.sleep(25);
    }

    /** Masuk mode saku: HP dikunci, dibangunkan supaya layar J5 tetap hidup, lalu panelnya dimatikan. */
    private synchronized void hold() throws Exception {
        if (stopped) return;
        // Dikunci secara eksplisit: membangunkan HP dengan cepat bisa membatalkan penguncian otomatis.
        Object wm = service("window", "android.view.IWindowManager");
        wm.getClass().getMethod("lockNow", android.os.Bundle.class).invoke(wm, (Object) null);
        lock.acquire();
        pocket = true;
        wakeUp();
        since = SystemClock.elapsedRealtime();
        Log.i(TAG, "HP terkunci, peta tetap jalan");
    }

    /** Keluar dari mode saku: panel dinyalakan dan kunci layar dilepas, tanpa langsung dipaksa mati lagi. */
    private synchronized void wakePanel() throws Exception {
        if (stopped) return;
        wakeUp();
        pocket = false;
        panel(true);
        lock.release();
        Log.i(TAG, "panel HP dinyalakan");
    }

    /**
     * Proses bangun menyalakan panel lagi beberapa detik setelah perintah tidur, jadi saat baru masuk mode saku
     * panel dimatikan ulang tiap 3 detik. Bila pengguna sudah menekan tombol daya, mode saku selesai dan panel dibiarkan menyala.
     */
    private synchronized void keepPanelOff() {
        long now = SystemClock.elapsedRealtime();
        if (!pocket || !awake()) return;
        if (now - since < 3000) return;
        since = now;
        panel(false);
    }

    /** Mengembalikan HP ke keadaan normal; bila sedang mode saku, HP ditidurkan sungguhan. */
    synchronized void stop() {
        stopped = true;
        if (!pocket) return;
        pocket = false;
        try {
            PowerManager.class.getMethod("goToSleep", long.class).invoke(pm, SystemClock.uptimeMillis());
            SystemClock.sleep(300);
            panel(true);
        } catch (Exception e) { Log.w(TAG, "menidurkan HP", e); }
        lock.release();
    }

    /** Hanya Android 15 ke atas. Di bawah itu panel tetap menyala di layar kunci. */
    private static void panel(boolean on) {
        if (power(Display.DEFAULT_DISPLAY, on)) Log.i(TAG, "panel " + (on ? "menyala" : "mati"));
    }

    static boolean power(int display, boolean on) {
        try {
            Object dm = service("display", "android.hardware.display.IDisplayManager");
            for (Method m : dm.getClass().getMethods()) {
                if (!m.getName().equals("requestDisplayPower") || m.getParameterCount() != 2) continue;
                Object state = m.getParameterTypes()[1] == boolean.class ? (Object) on : (Object) (on ? Display.STATE_ON : Display.STATE_OFF);
                return Boolean.TRUE.equals(m.invoke(dm, display, state));
            }
        } catch (Exception e) { Log.w(TAG, "panel", e); }
        return false;
    }

    static Object service(String name, String iface) throws Exception {
        IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, name);
        return Class.forName(iface + "$Stub").getMethod("asInterface", IBinder.class).invoke(null, b);
    }
}
