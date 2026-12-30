package id.petaj5;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.Toast;

/** Ikon "Ke Android Auto": tanpa tampilan, hanya menyuruh Split J5 melepas HP. */
public final class KeAndroidAuto extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity m = MainActivity.current;
        boolean released = m != null && m.giveWay();
        Toast.makeText(this, released ? "Membuka Android Auto…" : "Cabut dan colokkan lagi HP untuk membuka Android Auto", Toast.LENGTH_LONG).show();
        MainActivity.yieldAt = SystemClock.elapsedRealtime();
        finish();
    }
}
