package id.petaj5;

import android.content.ComponentName;
import android.content.Context;
import android.media.browse.MediaBrowser;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * Memilih Bluetooth sebagai sumber suara mobil, seperti menekan putar di Media > Bluetooth music. Tanpa itu aplikasi Media
 * bawaan J5 menjeda HP setiap kali ada yang diputar.
 */
final class CarMedia {
    private static final ComponentName BLUETOOTH = new ComponentName("com.chery.media", "com.chery.media.model.service.BluetoothMusicBrowserService");
    private final Handler ui = new Handler(Looper.getMainLooper());
    private MediaBrowser browser;

    /** Dipanggil di thread utama. */
    void useBluetooth(Context c) {
        close();
        browser = new MediaBrowser(c, BLUETOOTH, new MediaBrowser.ConnectionCallback() {
            @Override public void onConnected() {
                MediaController m = new MediaController(c, browser.getSessionToken());
                PlaybackState s = m.getPlaybackState();
                Log.i("SplitJ5", "sumber Bluetooth J5: " + s);
                if (s == null || s.getState() != PlaybackState.STATE_PLAYING) m.getTransportControls().play();
                ui.postDelayed(CarMedia.this::close, 3000);
            }
            @Override public void onConnectionFailed() { Log.w("SplitJ5", "sumber Bluetooth J5 tidak bisa dipilih"); }
        }, null);
        try { browser.connect(); } catch (IllegalStateException e) { Log.w("SplitJ5", "sumber Bluetooth J5", e); }
    }

    void close() {
        ui.removeCallbacksAndMessages(null);
        if (browser != null) browser.disconnect();
        browser = null;
    }
}
