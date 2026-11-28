package de.paul.youtubescanner;

import android.app.Activity;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.Locale;

/** Wiegen: wartet auf die Bluetooth-Waage (Xiaomi) oder erlaubt – falls freigegeben – die Eingabe von Hand. */
public class WeighActivity extends Activity {

    private Ble.Scan scan;
    private TextView big, status;
    private boolean saved = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.parseColor("#1D1B18"));
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setBackgroundColor(Color.parseColor("#1D1B18"));
        c.setFitsSystemWindows(true);
        int p = Ui.dp(this, 20);
        c.setPadding(p, Ui.dp(this, 48), p, p);
        setContentView(c);

        c.addView(Ui.text(this, "⚖️ Wiegen", 22, Color.WHITE, true));
        big = Ui.text(this, "– kg", 60, Color.WHITE, true);
        big.setGravity(Gravity.CENTER);
        c.addView(big);
        status = Ui.text(this, "Stell dich auf die Waage …", 16, Color.parseColor("#BDB7AC"), false);
        status.setGravity(Gravity.CENTER);
        c.addView(status);
        JSONObject last = Weights.latest(this);
        if (last != null) {
            c.addView(Ui.text(this, String.format(Locale.GERMANY, "Zuletzt: %.2f kg (%s)", last.optDouble("kg"),
                    BlockEngine.time(last.optLong("ts"))), 14, Color.parseColor("#77726A"), false));
        }
        double loss = Weights.lossGrams(this, Store.dayStart(), 7);
        if (!Double.isNaN(loss)) {
            c.addView(Ui.text(this, String.format(Locale.GERMANY, "7-Tage-Trend: %+.0f g", -loss), 14, Color.parseColor("#77726A"), false));
        }
        Ui.space(c, 20);

        boolean manual = getIntent().getBooleanExtra("manual", true);
        if (manual) {
            Button m = Ui.soft(this, "Von Hand eintragen");
            m.setOnClickListener(v -> Ui.askNumber(this, "Gewicht in kg", last == null ? 80 : last.optDouble("kg"), kg -> {
                if (kg < 20 || kg > 300) return;
                Weights.add(this, kg, "manual");
                finish();
            }));
            c.addView(m);
        } else {
            c.addView(Ui.text(this, "Für diese Bedingung zählt nur die Waage.", 13, Color.parseColor("#77726A"), false));
        }
        Button close = Ui.soft(this, "Schließen");
        close.setOnClickListener(v -> finish());
        c.addView(close);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!Ble.hasPermission(this)) {
            Ble.request(this);
            status.setText("Bluetooth-Erlaubnis nötig");
            return;
        }
        startScan();
    }

    private void startScan() {
        if (scan != null) return;
        scan = new Ble.Scan(this, Ble.scaleScanFilters(), new ScanCallback() {
            @Override
            public void onScanResult(int type, ScanResult r) {
                Ble.Reading w = Ble.parseScale(r.getScanRecord());
                if (w == null || saved) return;
                runOnUiThread(() -> {
                    big.setText(String.format(Locale.GERMANY, "%.2f kg", w.kg));
                    if (w.removed) status.setText("Waage verlassen");
                    else if (!w.stable) status.setText("misst … still stehen");
                    else {
                        saved = true;
                        Weights.add(WeighActivity.this, w.kg, "scale");
                        Store.get(WeighActivity.this).settings().edit()
                                .putString("scale_addr", r.getDevice() == null ? "" : r.getDevice().getAddress()).apply();
                        status.setText("✓ gespeichert");
                        status.setTextColor(Color.parseColor("#7BC9A6"));
                        big.postDelayed(WeighActivity.this::finish, 1500);
                    }
                });
            }
        });
        if (!scan.ok()) status.setText("Bluetooth ist aus – bitte einschalten");
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (scan != null) scan.stop();
        scan = null;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (Ble.hasPermission(this)) startScan();
    }
}
