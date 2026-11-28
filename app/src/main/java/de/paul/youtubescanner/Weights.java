package de.paul.youtubescanner;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

/** Gewichtsmessungen (Waage per Bluetooth oder von Hand) und Trend. */
public final class Weights {

    private Weights() {
    }

    public static void add(Context ctx, double kg, String src) {
        try {
            Store st = Store.get(ctx);
            JSONArray a = st.arr(Store.WEIGHTS);
            long now = System.currentTimeMillis();
            // Mehrfachmeldungen derselben Messung (Waage sendet mehrmals) zusammenfassen
            if (a.length() > 0) {
                JSONObject last = a.optJSONObject(a.length() - 1);
                if (last != null && now - last.optLong("ts") < 5 * 60_000L && last.optString("src").equals(src)) {
                    last.put("kg", kg).put("ts", now);
                    st.put(Store.WEIGHTS, a);
                    return;
                }
            }
            a.put(new JSONObject().put("ts", now).put("kg", Math.round(kg * 100) / 100.0).put("src", src));
            st.put(Store.WEIGHTS, a);
            st.log("weight", String.format(java.util.Locale.GERMANY, "Gewogen: %.2f kg (%s)", kg,
                    "manual".equals(src) ? "von Hand" : "Waage"));
        } catch (Exception ignored) {
        }
    }

    public static JSONObject latest(Context ctx) {
        JSONArray a = Store.get(ctx).arr(Store.WEIGHTS);
        return a.length() == 0 ? null : a.optJSONObject(a.length() - 1);
    }

    /**
     * Durchschnitt aller Messungen in [from, to). NaN, wenn keine.
     * Durchschnitte über mehrere Tage glätten Wasserschwankungen.
     */
    public static double avg(Context ctx, long from, long to) {
        JSONArray a = Store.get(ctx).arr(Store.WEIGHTS);
        double sum = 0;
        int n = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            long ts = o.optLong("ts");
            if (ts >= from && ts < to) {
                sum += o.optDouble("kg");
                n++;
            }
        }
        return n == 0 ? Double.NaN : sum / n;
    }

    /**
     * Abnahme in Gramm über "days" Tage bis zum Tag dayStart (einschließlich):
     * Schnitt der letzten 3 Tage gegen den Schnitt der 3 Tage um den Vergleichstag.
     * NaN, wenn Daten fehlen.
     */
    public static double lossGrams(Context ctx, long dayStart, int days) {
        long end = Store.addDays(dayStart, 1);
        double cur = avg(ctx, Store.addDays(dayStart, -2), end);
        long ref = Store.addDays(dayStart, -days);
        double before = avg(ctx, Store.addDays(ref, -1), Store.addDays(ref, 2));
        if (Double.isNaN(cur) || Double.isNaN(before)) return Double.NaN;
        return (before - cur) * 1000.0;
    }
}
