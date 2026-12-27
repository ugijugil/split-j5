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
    private static final String TAG = "PetaJ5";
    private final PowerManager pm;
    private final PowerManager.WakeLock lock;
    private boolean pocket, stopped;
    private long since;

    @SuppressWarnings("deprecation")
    Pocket(Context shell) throws Exception {
        Constructor<?> c = null;
        for (Constructor<?> x : PowerManager.class.getDeclaredConstructors()) if (x.getParameterCount() == 4) c = x;
        if (c == null) throw new NoSuchMethodException("PowerManager");
        c.setAccessible(true);
        pm = (PowerManager) c.newInstance(shell, service("power", "android.os.IPowerManager"),
                service("thermalservice", "android.os.IThermalService"), new Handler(Looper.getMainLooper()));
        lock = pm.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "petaj5:saku");
        lock.setReferenceCounted(false);
    }

    void loop() {
        while (true) {
            if (!pm.isInteractive()) try { toggle(); } catch (Exception e) { Log.w(TAG, "mode saku", e); SystemClock.sleep(3000); }
            keepPanelOff();
            SystemClock.sleep(200);
        }
    }

    private synchronized void toggle() throws Exception {
        if (stopped) return;
        boolean enter = !pocket;
        if (enter) {
            // Dikunci secara eksplisit: membangunkan HP dengan cepat bisa membatalkan penguncian otomatis.
            Object wm = service("window", "android.view.IWindowManager");
            wm.getClass().getMethod("lockNow", android.os.Bundle.class).invoke(wm, (Object) null);
            lock.acquire();
        }
        pocket = enter;
        PowerManager.class.getMethod("wakeUp", long.class, int.class, String.class).invoke(pm, SystemClock.uptimeMillis(), 2, "petaj5");
        for (int i = 0; i < 20 && !pm.isInteractive(); i++) SystemClock.sleep(25);
        since = SystemClock.elapsedRealtime();
        if (!enter) { panel(true); lock.release(); }
        Log.i(TAG, enter ? "HP terkunci, peta tetap jalan" : "panel HP dinyalakan");
    }

    /** Proses bangun menyalakan panel lagi beberapa detik kemudian, jadi perintah mati diulang tiap 3 detik. */
    private synchronized void keepPanelOff() {
        long now = SystemClock.elapsedRealtime();
        if (!pocket || now - since < 3000 || !pm.isInteractive()) return;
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
        try {
            Object dm = service("display", "android.hardware.display.IDisplayManager");
            for (Method m : dm.getClass().getMethods()) {
                if (!m.getName().equals("requestDisplayPower") || m.getParameterCount() != 2) continue;
                Object state = m.getParameterTypes()[1] == boolean.class ? (Object) on : (Object) (on ? Display.STATE_ON : Display.STATE_OFF);
                if (Boolean.TRUE.equals(m.invoke(dm, Display.DEFAULT_DISPLAY, state))) Log.i(TAG, "panel " + (on ? "menyala" : "mati"));
                return;
            }
        } catch (Exception e) { Log.w(TAG, "panel", e); }
    }

    static Object service(String name, String iface) throws Exception {
        IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, name);
        return Class.forName(iface + "$Stub").getMethod("asInterface", IBinder.class).invoke(null, b);
    }
}
