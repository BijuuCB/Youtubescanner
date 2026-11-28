package de.paul.youtubescanner;

import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Orte (Gym, Uni, Zuhause …) und erkannte Aufenthalte. Ohne Google-Dienste, nur Android-Ortung. */
public final class Places {

    private Places() {
    }

    public static boolean hasPermission(Context ctx) {
        return ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || ctx.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Aktueller Standort. timeoutMs = 0: nur der zuletzt bekannte (schnell, auch im Hauptthread). */
    @SuppressWarnings("MissingPermission")
    public static Location current(Context ctx, long timeoutMs) {
        if (!hasPermission(ctx)) return null;
        LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return null;
        Location best = null;
        for (String prov : lm.getProviders(true)) {
            try {
                Location l = lm.getLastKnownLocation(prov);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            } catch (Exception ignored) {
            }
        }
        boolean fresh = best != null && System.currentTimeMillis() - best.getTime() < 120_000;
        if (timeoutMs <= 0 || fresh || Looper.myLooper() == Looper.getMainLooper()) return best;

        final Location[] got = {null};
        CountDownLatch latch = new CountDownLatch(1);
        try {
            String prov = lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ? LocationManager.GPS_PROVIDER
                    : LocationManager.NETWORK_PROVIDER;
            if (Build.VERSION.SDK_INT >= 31 && lm.hasProvider("fused")) prov = "fused";
            if (Build.VERSION.SDK_INT >= 30) {
                lm.getCurrentLocation(prov, null, Executors.newSingleThreadExecutor(), l -> {
                    got[0] = l;
                    latch.countDown();
                });
            } else {
                lm.requestSingleUpdate(prov, new android.location.LocationListener() {
                    @Override
                    public void onLocationChanged(Location l) {
                        got[0] = l;
                        latch.countDown();
                    }

                    @Override
                    public void onStatusChanged(String p, int s, android.os.Bundle b) {
                    }

                    @Override
                    public void onProviderEnabled(String p) {
                    }

                    @Override
                    public void onProviderDisabled(String p) {
                    }
                }, Looper.getMainLooper());
            }
            latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (Exception ignored) {
        }
        return got[0] != null ? got[0] : best;
    }

    public static float distance(JSONObject place, Location loc) {
        float[] r = new float[1];
        Location.distanceBetween(place.optDouble("lat"), place.optDouble("lon"), loc.getLatitude(), loc.getLongitude(), r);
        return r[0];
    }

    /** Merkt sich Aufenthalte: liegt der Standort in einem Ort, wird der Besuch verlängert oder neu begonnen. */
    public static void record(Context ctx, Location loc) {
        if (loc == null) return;
        Store st = Store.get(ctx);
        JSONArray places = st.arr(Store.PLACES);
        JSONObject visits = st.obj(Store.VISITS);
        long now = loc.getTime() > 0 ? Math.min(loc.getTime(), System.currentTimeMillis()) : System.currentTimeMillis();
        long day = Store.dayStart();
        boolean changed = false;
        for (int i = 0; i < places.length(); i++) {
            JSONObject p = places.optJSONObject(i);
            if (p == null) continue;
            boolean in = distance(p, loc) <= p.optDouble("r", 150) + Math.min(loc.getAccuracy(), 100);
            if (!in) continue;
            try {
                JSONArray v = visits.optJSONArray(p.optString("id"));
                if (v == null) v = new JSONArray();
                JSONObject last = v.length() > 0 ? v.optJSONObject(v.length() - 1) : null;
                if (last != null && now - last.optLong("e") < 25 * 60_000L && now >= last.optLong("e")) {
                    last.put("e", now);
                } else if (last == null || now > last.optLong("e")) {
                    v.put(new JSONObject().put("s", now).put("e", now));
                }
                // nur 14 Tage behalten
                JSONArray keep = new JSONArray();
                for (int k = 0; k < v.length(); k++) {
                    JSONObject o = v.optJSONObject(k);
                    if (o != null && o.optLong("e") > day - 14 * 86400_000L) keep.put(o);
                }
                visits.put(p.optString("id"), keep);
                changed = true;
            } catch (Exception ignored) {
            }
        }
        if (changed) st.put(Store.VISITS, visits);
    }

    public static double minutesToday(Context ctx, String placeId) {
        return minutesBetween(ctx, placeId, Store.dayStart(), System.currentTimeMillis());
    }

    public static double minutesBetween(Context ctx, String placeId, long from, long to) {
        JSONArray v = Store.get(ctx).obj(Store.VISITS).optJSONArray(placeId);
        if (v == null) return 0;
        long ms = 0;
        boolean any = false;
        for (int i = 0; i < v.length(); i++) {
            JSONObject o = v.optJSONObject(i);
            if (o == null) continue;
            long s = Math.max(o.optLong("s"), from), e = Math.min(o.optLong("e"), to);
            if (e >= s && o.optLong("e") >= from && o.optLong("s") <= to) {
                any = true;
                ms += e - s;
            }
        }
        double m = ms / 60000.0;
        return any ? Math.max(m, 1) : 0; // ein einzelner Treffer zählt als 1 Minute
    }
}
