package id.petaj5;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbManager;
import android.provider.Settings;

/**
 * Membuka Split J5 saat HP dengan USB debugging dicolok, walau aplikasinya belum berjalan. Cara biasa (intent-filter pada
 * Activity) tidak bekerja di J5, karena komponen USB Android Automotive yang menanganinya tidak terpasang.
 */
public final class PlugReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        // Bila Activity masih ada, penerimanya sendiri yang memutuskan.
        if (MainActivity.current != null || MainActivity.yielding() || !UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(i.getAction())) return;
        if (UsbLink.find(c) == null || !Settings.canDrawOverlays(c)) return;
        c.startActivity(new Intent(c, MainActivity.class).setAction(i.getAction()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
}
