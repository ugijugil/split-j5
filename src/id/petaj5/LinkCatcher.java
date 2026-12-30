package id.petaj5;

import android.app.IActivityController;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Log;

import java.util.concurrent.LinkedBlockingQueue;

/**
 * Tautan peta (misalnya hasil pencarian Gemini) biasanya dibuka di layar HP. Maps lalu pindah layar, dimuat ulang,
 * dan tautannya hilang. Kelas ini mencegah pembukaan itu dan meneruskan tautannya ke Maps yang sudah ada di J5.
 *
 * Android memanggilnya untuk setiap aplikasi yang dibuka di HP. Selain tautan ke Maps, semuanya langsung diizinkan
 * dan tidak dicatat. Android melepasnya sendiri begitu proses ini berhenti.
 */
final class LinkCatcher extends IActivityController.Stub {
    interface Opener { void open(String uri) throws Exception; }

    private final String maps;
    private final LinkedBlockingQueue<String> links = new LinkedBlockingQueue<>(4);
    /** Benar hanya selama Maps tampil di J5. */
    volatile boolean active;
    private volatile String own;
    private volatile long ownUntil;

    LinkCatcher(String maps) { this.maps = maps; }

    void install() throws Exception {
        Object am = Pocket.service("activity", "android.app.IActivityManager");
        am.getClass().getMethod("setActivityController", IActivityController.class, boolean.class).invoke(am, this, false);
    }

    void loop(Opener opener) throws Exception {
        while (true) {
            String uri = links.take();
            own = uri;
            ownUntil = SystemClock.elapsedRealtime() + 5000;
            Log.i("SplitJ5", "tautan peta diteruskan ke J5");
            opener.open(uri);
        }
    }

    @Override public boolean activityStarting(Intent i, String pkg) {
        try {
            if (!active || !maps.equals(pkg) || i == null || !Intent.ACTION_VIEW.equals(i.getAction())) return true;
            Uri u = i.getData();
            if (u == null || !Wire.mapLink(u.toString())) return true;
            // Pembukaan oleh kelas ini sendiri harus lolos.
            if (u.toString().equals(own) && SystemClock.elapsedRealtime() < ownUntil) { own = null; return true; }
            return !links.offer(u.toString());
        } catch (RuntimeException e) { return true; }
    }

    // Selebihnya: perilaku Android biasa.
    @Override public boolean activityResuming(String pkg) { return true; }
    @Override public boolean appCrashed(String p, int pid, String s, String l, long t, String st) { return true; }
    @Override public int appEarlyNotResponding(String p, int pid, String a) { return 0; }
    @Override public int appNotResponding(String p, int pid, String s) { return 0; }
    @Override public int systemNotResponding(String m) { return -1; }
}
