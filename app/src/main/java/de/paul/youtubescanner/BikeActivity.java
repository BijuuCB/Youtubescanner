package de.paul.youtubescanner;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Live-Anzeige der Fahrrad-Session: Puls, Trittfrequenz, Leistung, Zeit über Schwelle. */
public class BikeActivity extends Activity {

    private final Handler h = new Handler(Looper.getMainLooper());
    private TextView hr, info, status, today;
    private Button toggle;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.parseColor("#1D1B18"));
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.parseColor("#1D1B18"));
        sv.setFitsSystemWindows(true);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        int p = Ui.dp(this, 20);
        c.setPadding(p, Ui.dp(this, 40), p, p);
        sv.addView(c);
        setContentView(sv);

        c.addView(Ui.text(this, "🚴 Fahrrad-Session", 22, Color.WHITE, true));
        hr = Ui.text(this, "♥ –", 64, Color.parseColor("#E0352B"), true);
        hr.setGravity(Gravity.CENTER);
        c.addView(hr);
        info = Ui.text(this, "", 18, Color.WHITE, false);
        info.setGravity(Gravity.CENTER);
        c.addView(info);
        status = Ui.text(this, "", 14, Color.parseColor("#BDB7AC"), false);
        status.setGravity(Gravity.CENTER);
        c.addView(status);
        Ui.space(c, 16);
        today = Ui.text(this, "", 15, Color.parseColor("#E9E5DC"), false);
        today.setGravity(Gravity.CENTER);
        c.addView(today);
        toggle = Ui.button(this, "Start");
        toggle.setOnClickListener(v -> {
            if (BikeService.live != null) BikeService.stop(this);
            else startSession();
            h.postDelayed(this::refresh, 300);
        });
        c.addView(toggle);
        Button pair = Ui.soft(this, "Gerät koppeln (Pulsgurt, Uhr, Smart-Bike)");
        pair.setOnClickListener(v -> startActivity(new Intent(this, DevicesActivity.class)));
        c.addView(pair);
        c.addView(Ui.text(this, "Tipp: Xiaomi-/Amazfit-Bänder in deren App auf „Herzfrequenz teilen/übertragen“ stellen, "
                + "dann erscheinen sie hier als Pulsgurt. Smart-Bikes mit „FTMS“ liefern Trittfrequenz und Watt.", 13,
                Color.parseColor("#77726A"), false));

        if (getIntent().getBooleanExtra("autostart", false) && BikeService.live == null
                && !Store.get(this).settings().getString("hr_addr", "").isEmpty()) {
            startSession();
        }
    }

    private void startSession() {
        if (!Ble.hasPermission(this)) {
            Ble.request(this);
            return;
        }
        if (Store.get(this).settings().getString("hr_addr", "").isEmpty()) {
            startActivity(new Intent(this, DevicesActivity.class));
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 2);
        }
        BikeService.start(this);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            h.postDelayed(this, 1000);
        }
    };

    private void refresh() {
        BikeService.Live l = BikeService.live;
        if (l == null) {
            hr.setText("♥ –");
            info.setText("keine Session");
            status.setText(Store.get(this).settings().getString("hr_name", "kein Gerät gekoppelt"));
            toggle.setText("▶ Session starten");
        } else {
            long sec = (System.currentTimeMillis() - l.start) / 1000;
            hr.setText("♥ " + (l.curHr > 0 ? l.curHr : "–"));
            info.setText(String.format(java.util.Locale.GERMANY, "%d:%02d", sec / 60, sec % 60)
                    + (l.curCad > 0 ? "  ·  " + l.curCad + " U/min" : "") + (l.curPw > 0 ? "  ·  " + l.curPw + " W" : ""));
            status.setText(l.status + (l.maxHr() > 0 ? "  ·  Ø " + l.avgHr() + " / max " + l.maxHr() : ""));
            toggle.setText("■ Session beenden & speichern");
        }
        long day = Store.dayStart();
        today.setText("Heute: " + Cond.fmt(Cond.bikeMinutes(this, day, 0)) + " Min aktiv · "
                + Cond.fmt(Cond.bikeMinutes(this, day, 120)) + " Min über 120 · "
                + Cond.fmt(Cond.bikeMinutes(this, day, 140)) + " Min über 140");
    }

    @Override
    protected void onResume() {
        super.onResume();
        h.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(tick);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == 21 && Ble.hasPermission(this)) startSession();
    }
}
