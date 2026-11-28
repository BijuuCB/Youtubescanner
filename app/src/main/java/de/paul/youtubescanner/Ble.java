package de.paul.youtubescanner;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.ParcelUuid;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Bluetooth-Hilfen: Geräte zum Koppeln suchen (Pulsgurt, Smart-Bike) und
 * Waagen-Werbung auswerten (Xiaomi Mi Smart Scale 2 und Mi Body Composition
 * Scale 2 senden das Gewicht offen in ihrer Bluetooth-Werbung – keine Kopplung nötig).
 */
public final class Ble {

    public static final ParcelUuid MI_SCALE = new ParcelUuid(BikeService.uuid16(0x181D));
    public static final ParcelUuid MI_BODY_SCALE = new ParcelUuid(BikeService.uuid16(0x181B));

    private Ble() {
    }

    public static String[] permissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            return new String[]{"android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT"};
        }
        return new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION};
    }

    public static boolean hasPermission(Context ctx) {
        for (String p : permissions()) {
            if (ctx.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    public static void request(Activity a) {
        a.requestPermissions(permissions(), 21);
    }

    public static BluetoothLeScanner scanner(Context ctx) {
        BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter ad = bm == null ? null : bm.getAdapter();
        if (ad == null || !ad.isEnabled()) return null;
        return ad.getBluetoothLeScanner();
    }

    // ---------------------------------------------------------------- Waage

    public static class Reading {
        public double kg;
        public boolean stable;
        public boolean removed;
    }

    /** Liest ein Gewicht aus der Werbung einer Xiaomi-Waage. null = keine Waage. */
    public static Reading parseScale(ScanRecord rec) {
        if (rec == null) return null;
        Map<ParcelUuid, byte[]> sd = rec.getServiceData();
        if (sd == null) return null;
        byte[] body = sd.get(MI_BODY_SCALE);
        if (body != null && body.length >= 13) {
            Reading r = new Reading();
            int unitByte = body[0] & 0xFF;
            int ctrl = body[1] & 0xFF;
            int raw = (body[11] & 0xFF) | ((body[12] & 0xFF) << 8);
            r.stable = (ctrl & 0x20) != 0;
            r.removed = (ctrl & 0x80) != 0;
            r.kg = (unitByte & 0x01) != 0 ? raw / 100.0 * 0.45359237 : raw / 200.0;
            return plausible(r);
        }
        byte[] mi = sd.get(MI_SCALE);
        if (mi != null && mi.length >= 3) {
            Reading r = new Reading();
            int ctrl = mi[0] & 0xFF;
            int raw = (mi[1] & 0xFF) | ((mi[2] & 0xFF) << 8);
            r.stable = (ctrl & 0x20) != 0;
            r.removed = (ctrl & 0x80) != 0;
            if ((ctrl & 0x01) != 0) r.kg = raw / 100.0 * 0.45359237;      // Pfund
            else if ((ctrl & 0x10) != 0) r.kg = raw / 100.0 * 0.5;          // Jin
            else r.kg = raw / 200.0;
            return plausible(r);
        }
        return null;
    }

    private static Reading plausible(Reading r) {
        return r.kg > 20 && r.kg < 300 ? r : null;
    }

    private static List<ScanFilter> scaleFilters() {
        List<ScanFilter> f = new ArrayList<>();
        f.add(new ScanFilter.Builder().setServiceData(MI_SCALE, new byte[0], new byte[0]).build());
        f.add(new ScanFilter.Builder().setServiceData(MI_BODY_SCALE, new byte[0], new byte[0]).build());
        return f;
    }

    /**
     * Hintergrund-Erkennung: Android weckt die App, sobald die Waage sendet –
     * auch wenn die App geschlossen ist (gefilterter Scan mit wenig Akkuverbrauch).
     */
    @SuppressLint("MissingPermission")
    public static boolean setBackgroundScale(Context ctx, boolean on) {
        BluetoothLeScanner sc = scanner(ctx);
        if (sc == null || !hasPermission(ctx)) return false;
        Intent i = new Intent(ctx, ScaleReceiver.class);
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, 9, i, fl);
        try {
            sc.stopScan(pi);
            if (on) {
                ScanSettings s = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_POWER).build();
                return sc.startScan(scaleFilters(), s, pi) == 0;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Empfängt Waagen-Werbung im Hintergrund und speichert stabile Messungen. */
    public static class ScaleReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            ArrayList<ScanResult> results;
            if (Build.VERSION.SDK_INT >= 33) {
                results = intent.getParcelableArrayListExtra(BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT, ScanResult.class);
            } else {
                results = intent.getParcelableArrayListExtra(BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT);
            }
            if (results == null) return;
            String only = Store.get(ctx).settings().getString("scale_addr", "");
            for (ScanResult r : results) {
                if (!only.isEmpty() && r.getDevice() != null && !only.equalsIgnoreCase(r.getDevice().getAddress())) continue;
                Reading w = parseScale(r.getScanRecord());
                if (w != null && w.stable && !w.removed) Weights.add(ctx, w.kg, "scale");
            }
        }
    }

    /** Einfacher Vordergrund-Scan mit Rückruf. */
    public static class Scan {
        private final BluetoothLeScanner sc;
        private final ScanCallback cb;

        @SuppressLint("MissingPermission")
        public Scan(Context ctx, List<ScanFilter> filters, ScanCallback cb) {
            this.sc = scanner(ctx);
            this.cb = cb;
            if (sc == null) return;
            ScanSettings s = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
            try {
                sc.startScan(filters, s, cb);
            } catch (Exception ignored) {
            }
        }

        public boolean ok() {
            return sc != null;
        }

        @SuppressLint("MissingPermission")
        public void stop() {
            if (sc == null) return;
            try {
                sc.stopScan(cb);
            } catch (Exception ignored) {
            }
        }
    }

    public static List<ScanFilter> fitnessFilters() {
        List<ScanFilter> f = new ArrayList<>();
        f.add(new ScanFilter.Builder().setServiceUuid(new ParcelUuid(BikeService.HR_SERVICE)).build());
        f.add(new ScanFilter.Builder().setServiceUuid(new ParcelUuid(BikeService.FTMS_SERVICE)).build());
        return f;
    }

    public static List<ScanFilter> scaleScanFilters() {
        return scaleFilters();
    }
}
