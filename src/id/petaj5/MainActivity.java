package id.petaj5;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Layar penuh berisi Google Maps dari HP. Panel sambungan hanya tampil saat belum tersambung. */
public final class MainActivity extends Activity implements SurfaceHolder.Callback {
    private static final int MAX_RETRY = 10, QUIET_MS = 4000;
    private static final String USB_OK = "id.petaj5.USB_OK";
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SurfaceView screen;
    private LinearLayout panel;
    private TextView status;
    private EditText host;
    private Session session;
    private WifiManager.WifiLock wifi;
    private boolean surfaceReady;
    private int retry;
    private long lostAt = -60_000;     // saat gambar terputus; sesudahnya sambung ulang dicoba diam-diam sebentar
    private final Runnable reveal = () -> panel.setVisibility(View.VISIBLE);
    private String asked;        // HP yang izin USB-nya sudah diminta, supaya tidak ditanya berulang
    private long openedAt = -60_000;   // HP tersambung ulang ke USB setelah port dibuka, jadi dibatasi waktu, bukan nama perangkat
    private boolean opening;
    private final BroadcastReceiver usb = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (panel.getVisibility() != View.VISIBLE || opening || !prefs().contains("host")) return;
            retry = 0;
            connect();
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // Tanpa ini radio Wi-Fi J5 tidur di antara paket, dan sentuhan tertunda sampai 100 ms lebih.
        wifi = getApplicationContext().getSystemService(WifiManager.class).createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "petaj5");
        wifi.setReferenceCounted(false);
        FrameLayout root = new FrameLayout(this);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(0xFF000000);
        setContentView(root);

        screen = new SurfaceView(this);
        screen.getHolder().addCallback(this);
        screen.setOnTouchListener((v, e) -> {
            if (session != null) session.touch(e, v.getWidth(), v.getHeight());
            return true;
        });
        root.addView(screen, new FrameLayout.LayoutParams(-1, -1));

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        panel.setPadding(96, 0, 96, 0);
        panel.setBackgroundColor(0xFF101416);
        panel.setClickable(true);
        root.addView(panel, new FrameLayout.LayoutParams(-1, -1));
        text("Peta J5", 36, 0xFFFFFFFF);
        status = text("", 26, 0xFF5CC8E8);
        text("Alamat IP HP", 22, 0xFFB5BDC2);
        host = new EditText(this);
        host.setSingleLine();
        host.setTextSize(32);
        host.setGravity(Gravity.CENTER);
        host.setMinHeight(96);
        host.setInputType(InputType.TYPE_CLASS_PHONE);
        host.setText(Wire.target(prefs().getString("host", null), gateway()));
        panel.addView(host, new LinearLayout.LayoutParams(-1, -2));
        Button go = button("Sambungkan", () -> { retry = 0; connect(); });
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) go.getLayoutParams();
        p.topMargin = 32;
        IntentFilter f = new IntentFilter(USB_OK);
        f.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        registerReceiver(usb, f);
        button("Pakai alamat hotspot", () -> { host.setText(gateway()); retry = 0; connect(); });
    }

    @Override public void surfaceCreated(SurfaceHolder h) { }

    @Override public void surfaceChanged(SurfaceHolder h, int format, int w, int hh) {
        boolean first = !surfaceReady;
        surfaceReady = true;
        wifi.acquire();
        if (first) {
            retry = 0;
            // Jaringan bisa berganti selama aplikasi di latar belakang.
            if (prefs().contains("host")) { host.setText(Wire.target(prefs().getString("host", null), gateway())); connect(); } else status.setText("Masukkan alamat IP HP, lalu sambungkan.");
        }
    }

    @Override public void surfaceDestroyed(SurfaceHolder h) {
        surfaceReady = false;
        lostAt = -60_000;
        panel.removeCallbacks(reveal);
        stop();
        wifi.release();
    }

    @Override public void onBackPressed() {
        if (session != null && panel.getVisibility() != View.VISIBLE) session.back();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        unregisterReceiver(usb);
        super.onDestroy();
    }

    /** Bila HP tercolok ke mobil, membuka port 5555 lewat kabel. Benar bila sedang dikerjakan atau menunggu pengguna. */
    private boolean openPort() {
        UsbDevice d = UsbLink.find(this);
        if (opening) return true;
        if (d == null) return false;
        if (SystemClock.elapsedRealtime() - openedAt < 60_000) {
            status.setText("Port HP sudah dibuka lewat kabel, tetapi alamat IP tidak menjawab. Periksa hotspot dan alamat IP.");
            return false;
        }
        String name = d.getDeviceName();
        UsbManager m = getSystemService(UsbManager.class);
        if (!m.hasPermission(d)) {
            if (name.equals(asked)) { status.setText("J5 belum diizinkan memakai USB. Cabut dan colokkan lagi HP, lalu ketuk OK."); return true; }
            asked = name;
            status.setText("Ketuk OK di layar J5 supaya port HP bisa dibuka lewat kabel.");
            m.requestPermission(d, PendingIntent.getBroadcast(this, 0, new Intent(USB_OK).setPackage(getPackageName()), PendingIntent.FLAG_MUTABLE));
            return true;
        }
        opening = true;
        status.setText("Membuka port HP lewat kabel…");
        new Thread(() -> {
            String error = null;
            try {
                Session.openPort(getApplicationContext(), new UsbLink(this, d),
                        () -> runOnUiThread(() -> status.setText("Buka kunci HP, centang “Selalu izinkan”, lalu ketuk “Izinkan”.")));
            } catch (Exception e) { Log.w("PetaJ5", "usb", e); error = e.getMessage(); }
            String err = error;
            runOnUiThread(() -> {
                opening = false;
                if (err == null) openedAt = SystemClock.elapsedRealtime();
                else status.setText("Gagal lewat kabel: " + err);
                if (surfaceReady && session == null) ui.postDelayed(this::again, 2000);
            });
        }, "usb").start();
        return true;
    }

    private void again() {
        if (retry++ < MAX_RETRY) { host.setText(Wire.target(host.getText().toString().trim(), gateway())); connect(); }
    }

    private void stop() {
        ui.removeCallbacksAndMessages(null);
        Session s = session;
        session = null;
        if (s != null) s.close();
        if (!quiet()) reveal.run();
    }

    /** Gambar terakhir dibiarkan paling lama 4 detik, supaya peta yang diam tidak dikira masih berjalan. */
    private boolean quiet() { return SystemClock.elapsedRealtime() - lostAt < QUIET_MS; }

    private void connect() {
        stop();
        String ip = host.getText().toString().trim();
        if (!Wire.validHost(ip)) { status.setText("Alamat IP tidak valid"); return; }
        if (!surfaceReady) return;
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(host.getWindowToken(), 0);
        Session[] me = new Session[1];
        Session s = me[0] = new Session(getApplicationContext(), ip, screen.getHolder().getSurface(), screen.getWidth(), screen.getHeight(),
                new Session.Listener() {
                    @Override public void status(String t) { on(() -> status.setText(t)); }
                    @Override public void playing() {
                        on(() -> {
                            prefs().edit().putString("host", ip).apply();
                            retry = 0;
                            lostAt = -60_000;
                            panel.removeCallbacks(reveal);
                            panel.setVisibility(View.GONE);
                        });
                    }
                    @Override public void ended(String reason, boolean portClosed) {
                        on(() -> {
                            session = null;
                            status.setText(reason);
                            // Misalnya saat kabel dicabut: Samsung me-restart ADB, jadi sambungan putus sesaat.
                            if (panel.getVisibility() != View.VISIBLE) {
                                if (!quiet()) { lostAt = SystemClock.elapsedRealtime(); panel.postDelayed(reveal, QUIET_MS); }
                                ui.postDelayed(() -> { host.setText(Wire.target(ip, gateway())); connect(); }, 500);
                                return;
                            }
                            if (portClosed && openPort()) return;
                            // Hanya mencoba lagi bila pernah berhasil, dan tidak tanpa batas.
                            if (prefs().contains("host")) ui.postDelayed(MainActivity.this::again, 3000);
                        });
                    }
                    private void on(Runnable r) { runOnUiThread(() -> { if (session == me[0]) r.run(); }); }
                });
        session = s;
        s.start();
    }

    private SharedPreferences prefs() { return getSharedPreferences("peta", MODE_PRIVATE); }

    /** Saat J5 memakai hotspot HP, HP adalah gateway-nya. */
    @SuppressWarnings("deprecation")
    private String gateway() {
        int g = getApplicationContext().getSystemService(WifiManager.class).getDhcpInfo().gateway;
        return g == 0 ? "" : Wire.ip(g);
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 14, 0, 20);
        panel.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return t;
    }

    private Button button(String label, Runnable r) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(28);
        b.setMinHeight(112);
        b.setOnClickListener(v -> r.run());
        panel.addView(b, new LinearLayout.LayoutParams(-1, -2));
        return b;
    }
}
