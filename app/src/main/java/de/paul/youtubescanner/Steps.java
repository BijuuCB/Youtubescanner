package de.paul.youtubescanner;

import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;

import org.json.JSONObject;

/**
 * Schrittzähler des Handys. Der Sensor zählt seit dem letzten Neustart hoch;
 * hier wird daraus "Schritte heute" (übersteht Neustarts und Mitternacht).
 */
public final class Steps implements SensorEventListener {

    private final Context ctx;
    private SensorManager sm;

    public Steps(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    public static boolean hasPermission(Context ctx) {
        return Build.VERSION.SDK_INT < 29
                || ctx.checkSelfPermission("android.permission.ACTIVITY_RECOGNITION") == PackageManager.PERMISSION_GRANTED;
    }

    private boolean started = false;

    public void startIfNeeded() {
        if (!started) start();
    }

    public void start() {
        if (!hasPermission(ctx)) return;
        started = true;
        sm = (SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE);
        if (sm == null) return;
        Sensor s = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);
        if (s != null) sm.registerListener(this, s, SensorManager.SENSOR_DELAY_NORMAL, 60_000_000);
    }

    public void stop() {
        if (sm != null) sm.unregisterListener(this);
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        long value = (long) e.values[0];
        try {
            Store st = Store.get(ctx);
            JSONObject o = st.obj(Store.STEPS);
            String day = Store.dayKey(System.currentTimeMillis());
            long last = o.optLong("last", -1);
            long today = day.equals(o.optString("day")) ? o.optLong("today") : 0;
            if (!day.equals(o.optString("day")) && !o.optString("day").isEmpty()) {
                JSONObject hist = o.optJSONObject("hist");
                if (hist == null) hist = new JSONObject();
                hist.put(o.optString("day"), o.optLong("today"));
                // 30 Tage behalten
                JSONObject keep = new JSONObject();
                String limit = Store.dayKey(System.currentTimeMillis() - 30L * 86400_000L);
                java.util.Iterator<String> it = hist.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    if (k.compareTo(limit) >= 0) keep.put(k, hist.optLong(k));
                }
                o.put("hist", keep);
            }
            if (last >= 0) {
                long delta = value >= last ? value - last : value; // nach Neustart beginnt der Zähler bei 0
                if (delta < 50_000) today += delta;
            }
            o.put("day", day).put("today", today).put("last", value);
            st.put(Store.STEPS, o);
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    public static long forDay(Context ctx, long day) {
        String key = Store.dayKey(day);
        JSONObject o = Store.get(ctx).obj(Store.STEPS);
        if (key.equals(o.optString("day"))) return o.optLong("today");
        JSONObject hist = o.optJSONObject("hist");
        return hist == null ? 0 : hist.optLong(key, 0);
    }

    public static long today(Context ctx) {
        JSONObject o = Store.get(ctx).obj(Store.STEPS);
        return Store.dayKey(System.currentTimeMillis()).equals(o.optString("day")) ? o.optLong("today") : 0;
    }
}
