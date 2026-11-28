package de.paul.youtubescanner;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

/** Eigene Gewohnheiten mit Wochentagen; abhaken im Blocker oder im Sperrbildschirm. */
public final class Habits {

    private Habits() {
    }

    public static boolean scheduled(JSONObject h, long day) {
        int days = h.optInt("days", 127);
        return (days & (1 << Store.weekday(day))) != 0;
    }

    public static boolean isDone(Context ctx, String id, long day) {
        JSONArray a = Store.get(ctx).obj(Store.HABIT_DONE).optJSONArray(Store.dayKey(day));
        if (a == null) return false;
        for (int i = 0; i < a.length(); i++) if (id.equals(a.optString(i))) return true;
        return false;
    }

    public static void setDone(Context ctx, String id, boolean done) {
        try {
            Store st = Store.get(ctx);
            JSONObject all = st.obj(Store.HABIT_DONE);
            String key = Store.dayKey(System.currentTimeMillis());
            JSONArray a = all.optJSONArray(key);
            JSONArray out = new JSONArray();
            if (a != null) for (int i = 0; i < a.length(); i++) if (!id.equals(a.optString(i))) out.put(a.optString(i));
            if (done) out.put(id);
            all.put(key, out);
            // nur 60 Tage behalten
            JSONObject keep = new JSONObject();
            String limit = Store.dayKey(System.currentTimeMillis() - 60L * 86400_000L);
            java.util.Iterator<String> it = all.keys();
            while (it.hasNext()) {
                String k = it.next();
                if (k.compareTo(limit) >= 0) keep.put(k, all.get(k));
            }
            st.put(Store.HABIT_DONE, keep);
            JSONObject h = st.find(Store.HABITS, id);
            if (done && h != null) st.log("habit", "Gewohnheit erledigt: " + h.optString("name"));
        } catch (Exception ignored) {
        }
    }

    /** {erledigt, geplant} für heute */
    public static int[] todayCount(Context ctx) {
        return countFor(ctx, Store.dayStart());
    }

    public static int[] countFor(Context ctx, long day) {
        JSONArray hs = Store.get(ctx).arr(Store.HABITS);
        int done = 0, planned = 0;
        for (int i = 0; i < hs.length(); i++) {
            JSONObject h = hs.optJSONObject(i);
            if (h == null || !scheduled(h, day)) continue;
            planned++;
            if (isDone(ctx, h.optString("id"), day)) done++;
        }
        return new int[]{done, planned};
    }
}
