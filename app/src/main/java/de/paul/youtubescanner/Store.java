package de.paul.youtubescanner;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Calendar;
import java.util.UUID;

/**
 * Zentrale Ablage des Blockers. Alles liegt als JSON in einer SharedPreferences-Datei,
 * damit sich Regeln, Bedingungen und Strafen frei erweitern lassen, ohne
 * Datenbank-Migrationen. Alle Zugriffe laufen im selben Prozess über diese Klasse.
 */
public final class Store {

    // Schlüssel
    public static final String RULES = "rules";
    public static final String PENALTIES = "penalties";
    public static final String ACTIVE = "active_penalties";
    public static final String HABITS = "habits";
    public static final String HABIT_DONE = "habit_done";   // { "2026-11-28": ["id", …] }
    public static final String WEIGHTS = "weights";         // [ {ts, kg, src} ]
    public static final String BIKE = "bike";               // [ {start, end, above, bpm, avg, max, thr} ]
    public static final String PLACES = "places";           // [ {id, name, lat, lon, r} ]
    public static final String VISITS = "visits";           // { placeId: [ {s, e} ] }
    public static final String GRANTS = "grants";           // { ruleId: {until, at} }
    public static final String PAUSES = "pauses";           // { ruleId: until }  (Pause im normalen Modus)
    public static final String ESCAPES = "escapes";         // { ruleId: until }  (Strikt aufgehoben bis)
    public static final String OPENS = "opens";             // { "day|ruleId": n }
    public static final String LOG = "log";                 // [ {ts, kind, text} ] neueste zuerst
    public static final String STEPS = "steps";             // {day, today, last}
    public static final String SCREEN_OFF = "screen_off";   // [ {s, e} ]
    public static final String EMERGENCY = "emergency";     // [ ts … ]
    public static final String PENALTY_EVAL = "penalty_eval"; // { penaltyId: "yyyy-MM-dd" }
    public static final String CACHE = "cache";             // Netzwerk-Ergebnisse

    private static Store instance;
    private final SharedPreferences prefs;
    private final SharedPreferences settings;

    private Store(Context ctx) {
        prefs = ctx.getApplicationContext().getSharedPreferences("blocker", Context.MODE_PRIVATE);
        settings = ctx.getApplicationContext().getSharedPreferences("blocker_settings", Context.MODE_PRIVATE);
    }

    public static synchronized Store get(Context ctx) {
        if (instance == null) instance = new Store(ctx);
        return instance;
    }

    public SharedPreferences settings() {
        return settings;
    }

    // ------------------------------------------------------------ JSON-Helfer

    public synchronized JSONArray arr(String key) {
        try {
            return new JSONArray(prefs.getString(key, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    public synchronized JSONObject obj(String key) {
        try {
            return new JSONObject(prefs.getString(key, "{}"));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    public synchronized void put(String key, JSONArray a) {
        prefs.edit().putString(key, a.toString()).apply();
    }

    public synchronized void put(String key, JSONObject o) {
        prefs.edit().putString(key, o.toString()).apply();
    }

    public static String newId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    /** Ersetzt (gleiche id) oder hängt an. */
    public synchronized void upsert(String key, JSONObject item) {
        JSONArray a = arr(key);
        String id = item.optString("id");
        JSONArray out = new JSONArray();
        boolean done = false;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            if (o.optString("id").equals(id)) {
                out.put(item);
                done = true;
            } else out.put(o);
        }
        if (!done) out.put(item);
        put(key, out);
    }

    public synchronized void remove(String key, String id) {
        JSONArray a = arr(key);
        JSONArray out = new JSONArray();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && !o.optString("id").equals(id)) out.put(o);
        }
        put(key, out);
    }

    public synchronized JSONObject find(String key, String id) {
        JSONArray a = arr(key);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && o.optString("id").equals(id)) return o;
        }
        return null;
    }

    // ------------------------------------------------------------ Protokoll

    public synchronized void log(String kind, String text) {
        JSONArray a = arr(LOG);
        JSONArray out = new JSONArray();
        try {
            out.put(new JSONObject().put("ts", System.currentTimeMillis()).put("kind", kind).put("text", text));
        } catch (JSONException ignored) {
        }
        for (int i = 0; i < Math.min(a.length(), 400); i++) out.put(a.opt(i));
        put(LOG, out);
    }

    // ------------------------------------------------------------ Zeit

    public static long dayStart(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public static long dayStart() {
        return dayStart(System.currentTimeMillis());
    }

    public static long addDays(long dayStart, int days) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(dayStart);
        c.add(Calendar.DAY_OF_YEAR, days);
        return c.getTimeInMillis();
    }

    public static String dayKey(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        return String.format(java.util.Locale.ROOT, "%04d-%02d-%02d",
                c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    /** Montag = 0 … Sonntag = 6 */
    public static int weekday(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        int d = c.get(Calendar.DAY_OF_WEEK); // So=1
        return (d + 5) % 7;
    }

    public static int minuteOfDay(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }

    // ------------------------------------------------------------ Passwort

    public boolean hasPassword() {
        return !settings.getString("pw_hash", "").isEmpty();
    }

    public void setPassword(String pw) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        String s = hex(salt);
        settings.edit().putString("pw_salt", s).putString("pw_hash", hash(s, pw)).apply();
    }

    public boolean checkPassword(String pw) {
        String salt = settings.getString("pw_salt", "");
        String h = settings.getString("pw_hash", "");
        return !h.isEmpty() && h.equals(hash(salt, pw));
    }

    public void clearPassword() {
        settings.edit().remove("pw_salt").remove("pw_hash").apply();
    }

    private static String hash(String salt, String pw) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = (salt + ":" + pw).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            for (int i = 0; i < 20000; i++) d = md.digest(d);
            return hex(d);
        } catch (Exception e) {
            return "";
        }
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
