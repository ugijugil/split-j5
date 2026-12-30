package id.petaj5;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.AttributionSource;
import android.content.Context;
import android.util.Log;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Menyambungkan lagi Bluetooth media ke mobil. J5 memutusnya selama Android Auto aktif dan tidak menyambungkannya kembali,
 * sehingga suara navigasi keluar dari speaker HP.
 */
@SuppressLint({"PrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi", "MissingPermission"})
final class CarAudio {
    private static final int MAX_TRY = 5;
    private final BluetoothAdapter bt;
    private int tries;

    CarAudio(Context shell) throws Exception {
        try {   // Proses ini bukan aplikasi, jadi modul Bluetooth harus disiapkan sendiri.
            Method m = Class.forName("android.app.ActivityThread").getDeclaredMethod("initializeMainlineModules");
            m.setAccessible(true);
            m.invoke(null);
        } catch (InvocationTargetException e) { Log.i("SplitJ5", "modul sudah siap: " + e.getCause()); }
        Method m;
        Object arg = shell;
        try { m = BluetoothAdapter.class.getDeclaredMethod("createAdapter", Context.class); }    // Android 17
        catch (NoSuchMethodException e) {
            m = BluetoothAdapter.class.getDeclaredMethod("createAdapter", AttributionSource.class);
            arg = shell.getAttributionSource();
        }
        m.setAccessible(true);
        bt = (BluetoothAdapter) m.invoke(null, arg);
        if (bt == null) throw new IllegalStateException("HP tanpa Bluetooth");
    }

    /** Dipanggil berkala. Tidak mengganggu headset yang sedang dipakai, dan berhenti setelah beberapa kali gagal. */
    void check() throws Exception {
        if (!bt.isEnabled()) return;
        int state = bt.getProfileConnectionState(BluetoothProfile.A2DP);
        if (state == BluetoothProfile.STATE_CONNECTED) { tries = 0; return; }
        if (state != BluetoothProfile.STATE_DISCONNECTED || tries >= MAX_TRY) return;
        tries++;
        BluetoothDevice car = car();
        if (car == null) { Log.i("SplitJ5", "tidak ada mobil di daftar Bluetooth"); tries = MAX_TRY; return; }
        Log.i("SplitJ5", "menyambungkan suara ke mobil: " + BluetoothDevice.class.getMethod("connect").invoke(car));
    }

    /** Perangkat mobil yang terakhir tersambung dan sudah dipasangkan. */
    @SuppressWarnings("unchecked")
    private BluetoothDevice car() throws Exception {
        for (BluetoothDevice d : (List<BluetoothDevice>) BluetoothAdapter.class.getMethod("getMostRecentlyConnectedDevices").invoke(bt)) {
            BluetoothClass c = d.getBluetoothClass();
            if (c == null || d.getBondState() != BluetoothDevice.BOND_BONDED) continue;
            int k = c.getDeviceClass();
            if (k == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE || k == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO) return d;
        }
        return null;
    }
}
