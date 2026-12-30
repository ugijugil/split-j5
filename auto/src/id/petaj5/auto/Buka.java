package id.petaj5.auto;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/** Meneruskan ketukan ikon ke Split J5, yang melepas HP untuk Android Auto. */
public final class Buka extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            startActivity(new Intent().setClassName("id.petaj5", "id.petaj5.KeAndroidAuto").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Split J5 belum terpasang", Toast.LENGTH_LONG).show();
        }
        finish();
    }
}
