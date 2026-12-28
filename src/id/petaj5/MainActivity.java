package id.petaj5;

import android.app.Activity;
import android.app.PendingIntent;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.graphics.Typeface;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.util.Log;
import android.view.Choreographer;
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
    private static final int MAX_RETRY = 10, QUIET_MS = 4000, RIVAL_MS = 20_000, MAX_RETURN = 6, YIELD_MS = 60_000;
    private static final String USB_OK = "id.petaj5.USB_OK";
    private final Handler ui = new Handler(Looper.getMainLooper());
    private static final int BAR = 96, PILL = 72;
    private FrameLayout column;            // peta, tombol, dan YouTube; letaknya diatur place()
    private View bar;
    private SurfaceView screen, lower;     // peta, dan YouTube saat split
    private Button toggle, size, side;
    private TextView note;
    private Parking parking;               // berjalan selama split diminta atau terbuka
    private boolean lowerTouched;
    private final CarMedia media = new CarMedia();
    private final Runnable clearNote = () -> note.setText("");
    private final Choreographer.FrameCallback vsync = new Choreographer.FrameCallback() {
        @Override public void doFrame(long t) {
            Vsync.last = t;
            if (surfaceReady) Choreographer.getInstance().postFrameCallback(this);
        }
    };
    private LinearLayout panel;
    private TextView status;
    private EditText host;
    private Session session;
    private WifiManager.WifiLock wifi;
    private boolean surfaceReady;
    private int retry;
    private static final String AUTO_UI = "com.citos.androidauto.ui";
    static MainActivity current;       // hanya disentuh di thread utama
    static long yieldAt = -YIELD_MS;  // saat pengguna memilih Android Auto
    private int returns;               // berapa kali kembali ke depan sejak HP dicolok
    private long rivalAt = -60_000;    // saat HP dicolok atau Android Auto dihentikan
    private boolean plugged;           // HP baru dicolok dan peta belum pernah tampil sejak itu
    private final Runnable back = this::comeBack;
    private long lostAt = -60_000;     // saat gambar terputus; sesudahnya sambung ulang dicoba diam-diam sebentar
    private final Runnable reveal = () -> panel.setVisibility(View.VISIBLE);
    private String asked;        // HP yang izin USB-nya sudah diminta, supaya tidak ditanya berulang
    private long openedAt = -60_000;   // saat port jaringan dibuka lewat kabel
    private final BroadcastReceiver usb = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (yielding()) return;
            if (attached(i)) comeBackSoon();
            if (!surfaceReady || panel.getVisibility() != View.VISIBLE) return;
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
            lowerTouched = false;
            if (session != null) session.touch(e, v.getWidth(), v.getHeight(), false);
            return true;
        });
        column = new FrameLayout(this);
        root.addView(column, new FrameLayout.LayoutParams(-1, -1));
        column.addView(screen);
        column.addView(bar = bar());
        lower = new SurfaceView(this);
        lower.setVisibility(View.GONE);
        lower.getHolder().addCallback(new SurfaceHolder.Callback() {
            private int shown;        // ukuran yang terakhir dikirim ke HP; 0 = belum
            @Override public void surfaceCreated(SurfaceHolder h) { shown = 0; }
            @Override public void surfaceChanged(SurfaceHolder h, int format, int w, int hh) {
                int now = w << 16 | hh;
                if (shown == now || session == null || parking == null || parking.lost) return;
                boolean first = shown == 0;
                shown = now;
                int mapW = sideways() ? column.getWidth() - w : w, mapH = sideways() ? hh : fullHeight() - hh;
                if (!first) { session.divide(mapW, mapH, w, hh); return; }
                session.split(h.getSurface(), mapW, mapH, w, hh);
                media.useBluetooth(getApplicationContext());
            }
            @Override public void surfaceDestroyed(SurfaceHolder h) { if (session != null) session.unsplit(); }
        });
        lower.setOnTouchListener((v, e) -> {
            lowerTouched = true;
            if (session != null) session.touch(e, v.getWidth(), v.getHeight(), true);
            return true;
        });
        column.addView(lower);
        place(false);
        Vsync.period = (long) (1e9 / getDisplay().getRefreshRate());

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
        button("Sambungkan", R.drawable.ic_connect, R.color.primary, R.color.on_primary, () -> { retry = 0; connect(); });
        current = this;
        if (Intent.ACTION_MAIN.equals(getIntent().getAction())) yieldAt = -YIELD_MS;
        attached(getIntent());
        IntentFilter f = new IntentFilter(USB_OK);
        f.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        registerReceiver(usb, f);
        button("Pakai alamat hotspot", R.drawable.ic_wifi, R.color.tonal, R.color.on_tonal, () -> { host.setText(gateway()); retry = 0; connect(); });
    }

    @Override public void surfaceCreated(SurfaceHolder h) { }

    @Override public void surfaceChanged(SurfaceHolder h, int format, int w, int hh) {
        boolean first = !surfaceReady;
        surfaceReady = true;
        wifi.acquire();
        if (first) {
            Choreographer.getInstance().postFrameCallback(vsync);
            retry = 0;
            if (yielding()) return;
            if (session != null && session.show(h.getSurface(), column.getWidth(), fullHeight())) return;
            stop();
            // Jaringan bisa berganti selama aplikasi di latar belakang.
            if (prefs().contains("host") || UsbLink.find(this) != null) { host.setText(Wire.target(prefs().getString("host", null), gateway())); connect(); } else status.setText("Colokkan HP ke port USB mobil, atau masukkan alamat IP HP.");
        }
    }

    @Override public void surfaceDestroyed(SurfaceHolder h) {
        surfaceReady = false;
        plugged = false;
        closeSplit(null);
        lostAt = -60_000;
        panel.removeCallbacks(reveal);
        wifi.release();
        comeBackSoon();
        // Lewat kabel, memutus HP membuat J5 langsung membuka Android Auto. Jadi sesi hanya disembunyikan sampai kabel dicabut.
        if (session != null && session.cable() && session.hide()) return;
        stop();
    }

    @Override public void onBackPressed() {
        if (session != null && panel.getVisibility() != View.VISIBLE) session.back(lowerTouched && lower.getVisibility() == View.VISIBLE);
        else super.onBackPressed();
    }

    /** Dibuka lagi oleh PlugReceiver atau lewat salah satu ikonnya. */
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (Intent.ACTION_MAIN.equals(i.getAction())) yieldAt = -YIELD_MS;   // pengguna membuka Peta J5 lagi
        if (!attached(i)) return;
        if (surfaceReady && panel.getVisibility() == View.VISIBLE) { retry = 0; connect(); }
    }

    static boolean yielding() { return SystemClock.elapsedRealtime() - yieldAt < YIELD_MS; }

    /** Melepas HP dan tidak merebut layar lagi selama satu menit. Benar bila HP diminta membuka Android Auto. */
    boolean giveWay() {
        Log.i("PetaJ5", "pengguna memilih Android Auto");
        yieldAt = SystemClock.elapsedRealtime();
        rivalAt = -60_000;
        lostAt = -60_000;
        boolean released = session != null && session.leave();
        if (released) session = null;      // menutup dirinya sendiri
        stop();
        status.setText("HP dilepas untuk Android Auto.");
        moveTaskToBack(true);
        return released;
    }

    private boolean attached(Intent i) {
        if (i == null || !UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(i.getAction())) return false;
        if (yielding() || UsbLink.find(this) == null) return false;
        // J5 mengganti mode USB untuk Android Auto, jadi satu colokan bisa terbaca beberapa kali.
        if (SystemClock.elapsedRealtime() - rivalAt > 60_000) { returns = 0; plugged = true; }
        rivalAt = SystemClock.elapsedRealtime();
        return true;
    }

    /**
     * J5 membuka layar Android Auto saat HP dicolok, dan beberapa kali lagi setiap Android Auto di HP dihentikan.
     * Hanya bila Android Auto menutupi sesaat setelah salah satunya, aplikasi ini kembali ke depan. Selain itu pilihan
     * pengguna, misalnya tombol Home, dihormati.
     */
    private void comeBack() {
        if (!plugged && !autoOnTop()) return;
        if (surfaceReady || returns >= MAX_RETURN || SystemClock.elapsedRealtime() - rivalAt > RIVAL_MS || !Settings.canDrawOverlays(this)) return;
        returns++;
        Log.i("PetaJ5", "kembali ke depan setelah Android Auto, ke-" + returns);
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    private boolean autoOnTop() {
        long now = System.currentTimeMillis();
        UsageEvents all = getSystemService(UsageStatsManager.class).queryEvents(now - 60_000, now + 1000);
        UsageEvents.Event e = new UsageEvents.Event();
        String top = null;
        while (all != null && all.getNextEvent(e)) if (e.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED) top = e.getPackageName();
        return AUTO_UI.equals(top);
    }

    /** Memakai panel, bukan ui, karena stop() mengosongkan antrean ui. */
    private void comeBackSoon() {
        panel.removeCallbacks(back);
        panel.postDelayed(back, 1500);
    }

    @Override protected void onDestroy() {
        if (current == this) current = null;
        stop();
        panel.removeCallbacks(back);
        unregisterReceiver(usb);
        media.close();
        super.onDestroy();
    }

    // ---- split ----

    private View bar() {
        LinearLayout b = new LinearLayout(this);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setBackgroundColor(getColor(R.color.surface));
        b.setPadding(16, 0, 16, 0);
        toggle = pill();
        toggleClosed();
        toggle.setOnClickListener(v -> { if (parking == null) openSplit(); else closeSplit(null); });
        b.addView(toggle, new LinearLayout.LayoutParams(-2, PILL));
        size = pill();
        size.setOnClickListener(v -> {
            prefs().edit().putBoolean("petaBesar", !bigMap()).apply();
            if (lower.getVisibility() == View.VISIBLE) place(true);
        });
        side = pill();
        side.setOnClickListener(v -> {
            prefs().edit().putBoolean("kiriKanan", !sideways()).apply();
            if (lower.getVisibility() == View.VISIBLE) place(true);
        });
        for (Button x : new Button[]{side, size}) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, PILL);
            p.leftMargin = 16;
            b.addView(x, p);
        }
        note = new TextView(this);
        note.setTextSize(24);
        note.setTextColor(0xFFB5BDC2);
        note.setPadding(32, 0, 32, 0);
        b.addView(note, new LinearLayout.LayoutParams(0, -2, 1));
        return b;
    }

    /** Tinggi peta saat tidak split. */
    private int fullHeight() { return column.getHeight() - BAR; }

    private void toggleClosed() { style(toggle, "Buka YouTube", R.drawable.ic_youtube, R.color.tonal, R.color.on_tonal); }

    private boolean bigMap() { return prefs().getBoolean("petaBesar", false); }

    /** Peta di kiri dan YouTube di kanan, bukan atas-bawah. */
    private boolean sideways() { return prefs().getBoolean("kiriKanan", false); }

    /** Tinggi YouTube pada susunan atas-bawah: setengah, atau sepertiga bila peta dibesarkan. */
    private int splitHeight() { return fullHeight() / (bigMap() ? 3 : 2) & ~15; }

    /** Video hanya dibuka setelah posisi P terbaca, dan ditutup begitu tidak lagi. */
    private void openSplit() {
        Session s = session;
        if (s == null || panel.getVisibility() == View.VISIBLE) return;
        say("Memeriksa posisi P…");
        style(toggle, "Tutup YouTube", R.drawable.ic_close, R.color.surface_high, R.color.on_surface);
        Parking[] me = new Parking[1];
        me[0] = parking = new Parking(getApplicationContext(), new Parking.Listener() {
            private boolean opened;
            @Override public void parked() {
                s.parked();
                if (opened) return;
                opened = true;
                runOnUiThread(() -> { if (parking == me[0]) { say(""); place(true); } });
            }
            @Override public void lost(String reason) {
                s.unsplit();      // tidak menunggu thread utama
                runOnUiThread(() -> { if (parking == me[0]) closeSplit(reason); });
            }
        });
    }

    private void closeSplit(String reason) {
        if (reason != null) say(reason);
        if (parking == null) return;
        parking.stop();
        parking = null;
        if (session != null) session.unsplit();
        if (reason == null) say("");
        toggleClosed();
        lowerTouched = false;
        place(false);
    }

    /** Menata peta, tombol, dan YouTube menurut susunan yang dipilih. */
    private void place(boolean split) {
        boolean lr = sideways();
        if (bigMap()) style(size, "Sama besar", R.drawable.ic_equal, R.color.tonal, R.color.on_tonal);
        else style(size, "Perbesar peta", R.drawable.ic_enlarge, R.color.tonal, R.color.on_tonal);
        if (lr) style(side, "Atas-bawah", R.drawable.ic_equal, R.color.tonal, R.color.on_tonal);
        else style(side, "Kiri-kanan", R.drawable.ic_columns, R.color.tonal, R.color.on_tonal);
        side.setVisibility(split ? View.VISIBLE : View.GONE);
        size.setVisibility(split && !lr ? View.VISIBLE : View.GONE);
        lower.setVisibility(split ? View.VISIBLE : View.GONE);

        int h = split && !lr ? splitHeight() : 0, w = split && lr ? column.getWidth() / 2 & ~15 : 0;
        FrameLayout.LayoutParams map = new FrameLayout.LayoutParams(-1, -1), buttons = new FrameLayout.LayoutParams(-1, BAR, Gravity.BOTTOM);
        map.bottomMargin = BAR + h;
        map.rightMargin = w;
        buttons.bottomMargin = h;
        screen.setLayoutParams(map);
        bar.setLayoutParams(buttons);
        FrameLayout.LayoutParams video = lr ? new FrameLayout.LayoutParams(w, -1, Gravity.RIGHT) : new FrameLayout.LayoutParams(-1, h, Gravity.BOTTOM);
        if (lr) video.bottomMargin = BAR;
        lower.setLayoutParams(video);
    }

    private void say(String t) {
        note.removeCallbacks(clearNote);
        note.setText(t);
        if (!t.isEmpty()) note.postDelayed(clearNote, 8000);
    }

    /** HP di ujung kabel yang boleh dipakai sekarang, atau null. */
    private UsbDevice cable() {
        UsbDevice d = UsbLink.find(this);
        // Setelah port dibuka, sambungan lewat jaringan didahulukan supaya kabel boleh dicabut.
        return d != null && getSystemService(UsbManager.class).hasPermission(d) && SystemClock.elapsedRealtime() - openedAt > 60_000 ? d : null;
    }

    /** Meminta izin memakai HP yang tercolok. Hanya sekali tiap colokan. */
    private boolean askCable() {
        UsbDevice d = UsbLink.find(this);
        UsbManager m = getSystemService(UsbManager.class);
        if (d == null || m.hasPermission(d) || d.getDeviceName().equals(asked) || SystemClock.elapsedRealtime() - openedAt < 60_000) return false;
        asked = d.getDeviceName();
        status.setText("Ketuk OK di layar J5 supaya HP bisa dipakai lewat kabel.");
        m.requestPermission(d, PendingIntent.getBroadcast(this, 0, new Intent(USB_OK).setPackage(getPackageName()), PendingIntent.FLAG_MUTABLE));
        return true;
    }

    private void again() {
        if (retry++ < MAX_RETRY) { host.setText(Wire.target(host.getText().toString().trim(), gateway())); connect(); }
    }

    private void stop() {
        ui.removeCallbacksAndMessages(null);
        closeSplit(null);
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
        UsbDevice cable = cable();
        if (cable == null && !Wire.validHost(ip)) {
            if (askCable()) return; status.setText("Alamat IP tidak valid"); return; }
        if (!surfaceReady) return;
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(host.getWindowToken(), 0);
        Session[] me = new Session[1];
        Session s = me[0] = new Session(getApplicationContext(), ip, cable, screen.getHolder().getSurface(), column.getWidth(), fullHeight(),
                new Session.Listener() {
                    @Override public void status(String t) { on(() -> status.setText(t)); }
                    @Override public void autoStopped() { on(() -> { rivalAt = SystemClock.elapsedRealtime(); comeBackSoon(); }); }
                    @Override public void secondEnded(String reason) { on(() -> closeSplit(reason)); }
                    @Override public void playing() {
                        on(() -> {
                            if (cable == null) prefs().edit().putString("host", ip).apply();
                            retry = 0;
                            lostAt = -60_000;
                            panel.removeCallbacks(reveal);
                            panel.setVisibility(View.GONE);
                        });
                    }
                    @Override public void ended(String reason, boolean portOpened) {
                        on(() -> {
                            closeSplit(null);
                            session = null;
                            if (!surfaceReady) { stop(); return; }
                            status.setText(reason);
                            if (portOpened) openedAt = SystemClock.elapsedRealtime();
                            // Misalnya saat kabel dicabut: Samsung me-restart ADB, jadi sambungan putus sesaat.
                            if (panel.getVisibility() != View.VISIBLE) {
                                if (!quiet()) { lostAt = SystemClock.elapsedRealtime(); panel.postDelayed(reveal, QUIET_MS); }
                                ui.postDelayed(() -> { host.setText(Wire.target(ip, gateway())); connect(); }, 500);
                                return;
                            }
                            if (cable == null && askCable()) return;
                            // Hanya mencoba lagi bila pernah berhasil, dan tidak tanpa batas.
                            if (prefs().contains("host") || UsbLink.find(MainActivity.this) != null) ui.postDelayed(MainActivity.this::again, 3000);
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

    /** Tombol bergaya Material: berbentuk pil, dengan ikon di kiri teks. */
    private Button pill() {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setTextSize(26);
        b.setSingleLine();
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setBackgroundResource(R.drawable.pill);
        b.setStateListAnimator(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(28, 0, 36, 0);
        b.setCompoundDrawablePadding(14);
        return b;
    }

    private void style(Button b, String label, int icon, int color, int on) {
        b.setText(label);
        b.setTextColor(getColor(on));
        b.setBackgroundTintList(getColorStateList(color));
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        b.setCompoundDrawableTintList(getColorStateList(on));
    }

    private Button button(String label, int icon, int color, int on, Runnable r) {
        Button b = pill();
        style(b, label, icon, color, on);
        b.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, PILL);
        p.topMargin = 24;
        panel.addView(b, p);
        return b;
    }
}
