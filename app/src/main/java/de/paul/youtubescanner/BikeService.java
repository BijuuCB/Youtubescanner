package de.paul.youtubescanner;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Fahrrad-Session: verbindet sich per Bluetooth mit einem Herzfrequenz-Gurt/-Uhr
 * (Heart Rate Service 0x180D) oder einem Smart-Bike/Trainer (Fitness Machine
 * Service 0x1826, liefert Trittfrequenz, Leistung und oft auch Puls) und schreibt
 * alle 10 Sekunden einen Messpunkt. Läuft als Vordergrunddienst, damit Android
 * ihn nicht beendet, während das Handy auf dem Lenker liegt.
 */
public class BikeService extends Service {

    public static final UUID HR_SERVICE = uuid16(0x180D);
    public static final UUID HR_MEASUREMENT = uuid16(0x2A37);
    public static final UUID FTMS_SERVICE = uuid16(0x1826);
    public static final UUID INDOOR_BIKE_DATA = uuid16(0x2AD2);
    public static final UUID CCCD = uuid16(0x2902);

    private static final String CHANNEL = "bike";
    private static final int NOTIF = 77;

    public static UUID uuid16(int v) {
        return UUID.fromString(String.format("0000%04x-0000-1000-8000-00805f9b34fb", v));
    }

    /** Live-Daten der laufenden Session (null = keine Session). */
    public static volatile Live live;

    public static class Live {
        public final long start = System.currentTimeMillis();
        public final List<Integer> hr = new ArrayList<>();
        public final List<Integer> cad = new ArrayList<>();
        public final List<Integer> pw = new ArrayList<>();
        public volatile int curHr, curCad, curPw;
        public volatile long lastData;
        public volatile String status = "verbinde …";
        public String device = "";

        synchronized String hrCsv() {
            return join(hr);
        }

        synchronized String cadCsv() {
            return join(cad);
        }

        synchronized String pwCsv() {
            return join(pw);
        }

        public synchronized int maxHr() {
            int m = 0;
            for (int v : hr) m = Math.max(m, v);
            return m;
        }

        public synchronized int avgHr() {
            int s = 0, n = 0;
            for (int v : hr) if (v > 0) { s += v; n++; }
            return n == 0 ? 0 : s / n;
        }

        private static String join(List<Integer> l) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < l.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(l.get(i));
            }
            return sb.toString();
        }
    }

    public static void start(Context ctx) {
        Intent i = new Intent(ctx, BikeService.class);
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
        else ctx.startService(i);
    }

    public static void stop(Context ctx) {
        ctx.startService(new Intent(ctx, BikeService.class).setAction("stop"));
    }

    private final Handler h = new Handler(Looper.getMainLooper());
    private BluetoothGatt gatt;
    private final ArrayDeque<BluetoothGattDescriptor> pendingWrites = new ArrayDeque<>();
    private boolean stopping = false;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) {
            finishSession();
            return START_NOT_STICKY;
        }
        if (live != null) return START_STICKY;
        live = new Live();
        live.device = Store.get(this).settings().getString("hr_name", "");
        Notification n = notification("Fahrrad-Session startet …");
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else startForeground(NOTIF, n);
        } catch (Exception e) {
            live = null;
            stopSelf();
            return START_NOT_STICKY;
        }
        connect();
        h.postDelayed(sampler, 10_000);
        return START_STICKY;
    }

    private final Runnable sampler = new Runnable() {
        @Override
        public void run() {
            Live l = live;
            if (l == null) return;
            boolean freshData = System.currentTimeMillis() - l.lastData < 6000;
            synchronized (l) {
                l.hr.add(freshData ? l.curHr : 0);
                l.cad.add(freshData ? l.curCad : 0);
                l.pw.add(freshData ? l.curPw : 0);
            }
            if (!freshData && !l.status.startsWith("verbinde")) l.status = "keine Daten – Sensor noch an?";
            updateNotification();
            // Sicherheitsnetz: nach 4 Stunden automatisch beenden
            if (System.currentTimeMillis() - l.start > 4 * 3600_000L) {
                finishSession();
                return;
            }
            h.postDelayed(this, 10_000);
        }
    };

    @SuppressLint("MissingPermission")
    private void connect() {
        String addr = Store.get(this).settings().getString("hr_addr", "");
        BluetoothManager bm = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        BluetoothAdapter ad = bm == null ? null : bm.getAdapter();
        if (addr.isEmpty() || ad == null || !ad.isEnabled()) {
            if (live != null) live.status = addr.isEmpty() ? "kein Gerät gekoppelt (Einstellungen)" : "Bluetooth ist aus";
            h.postDelayed(this::connect, 8000);
            return;
        }
        try {
            BluetoothDevice d = ad.getRemoteDevice(addr);
            if (live != null) live.status = "verbinde mit " + Store.get(this).settings().getString("hr_name", addr) + " …";
            gatt = d.connectGatt(this, false, cb, BluetoothDevice.TRANSPORT_LE);
        } catch (Exception e) {
            if (live != null) live.status = "Verbindung fehlgeschlagen: " + e.getMessage();
            h.postDelayed(this::connect, 8000);
        }
    }

    private final BluetoothGattCallback cb = new BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                if (live != null) live.status = "verbunden – suche Messwerte …";
                g.discoverServices();
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                try {
                    g.close();
                } catch (Exception ignored) {
                }
                gatt = null;
                if (!stopping && live != null) {
                    live.status = "verbinde neu …";
                    h.postDelayed(BikeService.this::connect, 4000);
                }
            }
        }

        @SuppressLint("MissingPermission")
        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            pendingWrites.clear();
            subscribe(g, HR_SERVICE, HR_MEASUREMENT);
            subscribe(g, FTMS_SERVICE, INDOOR_BIKE_DATA);
            if (pendingWrites.isEmpty() && live != null) live.status = "Gerät liefert weder Puls noch Fahrraddaten";
            writeNext(g);
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            writeNext(g);
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            onData(c.getUuid(), c.getValue());
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
            onData(c.getUuid(), value);
        }
    };

    @SuppressLint("MissingPermission")
    private void subscribe(BluetoothGatt g, UUID service, UUID ch) {
        BluetoothGattService s = g.getService(service);
        if (s == null) return;
        BluetoothGattCharacteristic c = s.getCharacteristic(ch);
        if (c == null) return;
        g.setCharacteristicNotification(c, true);
        BluetoothGattDescriptor d = c.getDescriptor(CCCD);
        if (d != null) pendingWrites.add(d);
    }

    @SuppressLint("MissingPermission")
    @SuppressWarnings("deprecation")
    private void writeNext(BluetoothGatt g) {
        BluetoothGattDescriptor d = pendingWrites.poll();
        if (d == null) return;
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
        } else {
            d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
            g.writeDescriptor(d);
        }
    }

    private void onData(UUID ch, byte[] v) {
        Live l = live;
        if (l == null || v == null || v.length < 2) return;
        try {
            if (HR_MEASUREMENT.equals(ch)) {
                int flags = v[0] & 0xFF;
                int hr = (flags & 1) == 0 ? v[1] & 0xFF : (v[1] & 0xFF) | ((v[2] & 0xFF) << 8);
                if (hr > 0 && hr < 250) l.curHr = hr;
            } else if (INDOOR_BIKE_DATA.equals(ch)) {
                parseIndoorBike(l, v);
            }
            l.lastData = System.currentTimeMillis();
            l.status = "läuft";
        } catch (Exception ignored) {
        }
    }

    /** Fitness Machine Service – Indoor Bike Data (Bluetooth-Spezifikation FTMS 1.0, 4.9). */
    static void parseIndoorBike(Live l, byte[] v) {
        int flags = (v[0] & 0xFF) | ((v[1] & 0xFF) << 8);
        int i = 2;
        if ((flags & 0x0001) == 0) i += 2;          // Momentangeschwindigkeit (bei "More Data" = 0)
        if ((flags & 0x0002) != 0) i += 2;          // Durchschnittsgeschwindigkeit
        if ((flags & 0x0004) != 0) {                // Trittfrequenz, 0,5 rpm
            if (i + 1 < v.length) l.curCad = (((v[i] & 0xFF) | ((v[i + 1] & 0xFF) << 8)) / 2);
            i += 2;
        }
        if ((flags & 0x0008) != 0) i += 2;          // Durchschnitts-Trittfrequenz
        if ((flags & 0x0010) != 0) i += 3;          // Gesamtstrecke
        if ((flags & 0x0020) != 0) i += 2;          // Widerstand
        if ((flags & 0x0040) != 0) {                // Leistung (Watt, vorzeichenbehaftet)
            if (i + 1 < v.length) l.curPw = Math.max(0, (short) ((v[i] & 0xFF) | ((v[i + 1] & 0xFF) << 8)));
            i += 2;
        }
        if ((flags & 0x0080) != 0) i += 2;          // Durchschnittsleistung
        if ((flags & 0x0100) != 0) i += 5;          // Energie
        if ((flags & 0x0200) != 0) {                // Herzfrequenz
            if (i < v.length) {
                int hr = v[i] & 0xFF;
                if (hr > 0 && hr < 250) l.curHr = hr;
            }
        }
    }

    @SuppressLint("MissingPermission")
    private void finishSession() {
        stopping = true;
        h.removeCallbacksAndMessages(null);
        Live l = live;
        live = null;
        if (gatt != null) {
            try {
                gatt.disconnect();
                gatt.close();
            } catch (Exception ignored) {
            }
            gatt = null;
        }
        if (l != null) {
            long end = System.currentTimeMillis();
            if (end - l.start >= 60_000) {
                try {
                    Store st = Store.get(this);
                    JSONArray a = st.arr(Store.BIKE);
                    a.put(new JSONObject().put("start", l.start).put("end", end)
                            .put("hr", l.hrCsv()).put("cad", l.cadCsv()).put("pw", l.pwCsv())
                            .put("avg", l.avgHr()).put("max", l.maxHr()).put("dev", l.device));
                    // 60 Tage behalten
                    JSONArray keep = new JSONArray();
                    for (int k = 0; k < a.length(); k++) {
                        JSONObject o = a.optJSONObject(k);
                        if (o != null && o.optLong("end") > end - 60L * 86400_000L) keep.put(o);
                    }
                    st.put(Store.BIKE, keep);
                    st.log("bike", "Fahrrad: " + ((end - l.start) / 60000) + " Min, Ø " + l.avgHr() + " / max " + l.maxHr() + " Puls");
                } catch (Exception ignored) {
                }
            }
        }
        stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (live != null) finishSession();
        super.onDestroy();
    }

    private void updateNotification() {
        Live l = live;
        if (l == null) return;
        long min = (System.currentTimeMillis() - l.start) / 60000;
        String t = "♥ " + (l.curHr > 0 ? l.curHr : "–") + (l.curCad > 0 ? " · " + l.curCad + " U/min" : "")
                + (l.curPw > 0 ? " · " + l.curPw + " W" : "") + " · " + min + " Min · " + l.status;
        NotificationManager nm = getSystemService(NotificationManager.class);
        try {
            if (nm != null) nm.notify(NOTIF, notification(t));
        } catch (Exception ignored) {
        }
    }

    private Notification notification(String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Fahrrad-Session", NotificationManager.IMPORTANCE_LOW));
        }
        Intent open = new Intent(this, BikeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(this, 3, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("🚴 Fahrrad-Session")
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(pi)
                .build();
    }
}
