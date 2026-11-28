package de.paul.youtubescanner;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.HashSet;
import java.util.Set;

/** Pulsgurt / Uhr / Smart-Bike suchen und koppeln (Bluetooth Heart Rate oder FTMS). */
public class DevicesActivity extends Activity {

    private LinearLayout list;
    private Ble.Scan scan;
    private final Set<String> seen = new HashSet<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        sv.setFitsSystemWindows(true);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        c.setPadding(p, p, p, p);
        sv.addView(c);
        setContentView(sv);
        c.addView(Ui.text(this, "Pulsgurt / Smart-Bike koppeln", 22, Ui.TEXT, true));
        String cur = Store.get(this).settings().getString("hr_name", "");
        c.addView(Ui.muted(this, cur.isEmpty() ? "Noch kein Gerät gekoppelt." : "Gekoppelt: " + cur));
        c.addView(Ui.muted(this, "Gerät einschalten (Gurt anlegen bzw. in die Pedale treten). Es erscheint unten, sobald es gefunden wird."));
        LinearLayout card = Ui.card(this);
        list = card;
        card.addView(Ui.title(this, "Gefundene Geräte"));
        c.addView(card);
        Button forget = Ui.soft(this, "Gekoppeltes Gerät entfernen");
        forget.setOnClickListener(v -> {
            Store.get(this).settings().edit().remove("hr_addr").remove("hr_name").apply();
            finish();
        });
        c.addView(forget);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!Ble.hasPermission(this)) {
            Ble.request(this);
            return;
        }
        start();
    }

    private void start() {
        if (scan != null) return;
        scan = new Ble.Scan(this, Ble.fitnessFilters(), new ScanCallback() {
            @SuppressLint("MissingPermission")
            @Override
            public void onScanResult(int type, ScanResult r) {
                if (r.getDevice() == null) return;
                String addr = r.getDevice().getAddress();
                if (!seen.add(addr)) return;
                String name = r.getScanRecord() != null && r.getScanRecord().getDeviceName() != null
                        ? r.getScanRecord().getDeviceName() : addr;
                boolean ftms = r.getScanRecord() != null && r.getScanRecord().getServiceUuids() != null
                        && r.getScanRecord().getServiceUuids().contains(new android.os.ParcelUuid(BikeService.FTMS_SERVICE));
                runOnUiThread(() -> {
                    Button bt = Ui.soft(DevicesActivity.this, (ftms ? "🚴 " : "♥ ") + name + "  (" + r.getRssi() + " dBm)");
                    bt.setOnClickListener(v -> {
                        Store.get(DevicesActivity.this).settings().edit().putString("hr_addr", addr).putString("hr_name", name).apply();
                        Ui.toast(DevicesActivity.this, "Gekoppelt: " + name);
                        finish();
                    });
                    list.addView(bt);
                });
            }
        });
        if (!scan.ok()) list.addView(Ui.text(this, "Bluetooth ist aus.", 14, Ui.RED, false));
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (scan != null) scan.stop();
        scan = null;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (Ble.hasPermission(this)) start();
    }
}
