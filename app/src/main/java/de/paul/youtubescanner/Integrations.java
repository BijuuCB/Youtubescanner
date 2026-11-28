package de.paul.youtubescanner;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Todoist (API v1) und Toggl Track (API v9). Tokens liegen nur auf dem Handy.
 * Ergebnisse werden 5 Minuten zwischengespeichert. Rückgabe -1 = nicht erreichbar / kein Token.
 * Nur im Hintergrund-Thread aufrufen.
 */
public final class Integrations {

    private static final long CACHE_MS = 5 * 60_000L;
    private static final Map<String, double[]> cache = new HashMap<>();

    private Integrations() {
    }

    private static SharedPreferences s(Context ctx) {
        return Store.get(ctx).settings();
    }

    public static boolean hasTodoist(Context ctx) {
        return !s(ctx).getString("todoist_token", "").trim().isEmpty();
    }

    public static boolean hasToggl(Context ctx) {
        return !s(ctx).getString("toggl_token", "").trim().isEmpty();
    }

    private static Double cached(String key, boolean fresh) {
        double[] c = cache.get(key);
        if (c == null) return null;
        long age = System.currentTimeMillis() - (long) c[1];
        if (age < (fresh ? 30_000 : CACHE_MS)) return c[0];
        return null;
    }

    private static double remember(String key, double v) {
        if (v >= 0) cache.put(key, new double[]{v, System.currentTimeMillis()});
        return v;
    }

    // ---------------------------------------------------------------- Todoist

    public static int todoistDoneToday(Context ctx, boolean fresh) {
        long day = Store.dayStart();
        return todoistDone(ctx, day, Store.addDays(day, 1), fresh);
    }

    public static int todoistDone(Context ctx, long from, long to, boolean fresh) {
        String key = "td_done|" + from + "|" + to;
        Double c = cached(key, fresh);
        if (c != null) return c.intValue();
        String token = s(ctx).getString("todoist_token", "").trim();
        if (token.isEmpty()) return -1;
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            int count = 0;
            String cursor = null;
            for (int page = 0; page < 10; page++) {
                String url = "https://api.todoist.com/api/v1/tasks/completed/by_completion_date?limit=200"
                        + "&since=" + enc(f.format(new Date(from))) + "&until=" + enc(f.format(new Date(to)))
                        + (cursor != null ? "&cursor=" + enc(cursor) : "");
                JSONObject o = new JSONObject(get(url, "Bearer " + token));
                JSONArray items = o.optJSONArray("items");
                if (items != null) count += items.length();
                cursor = o.isNull("next_cursor") ? null : o.optString("next_cursor", null);
                if (cursor == null || cursor.isEmpty()) break;
            }
            return (int) remember(key, count);
        } catch (Exception e) {
            return -1;
        }
    }

    public static int todoistOpenCount(Context ctx, String query, boolean fresh) {
        String key = "td_open|" + query;
        Double c = cached(key, fresh);
        if (c != null) return c.intValue();
        String token = s(ctx).getString("todoist_token", "").trim();
        if (token.isEmpty()) return -1;
        try {
            int count = 0;
            String cursor = null;
            for (int page = 0; page < 10; page++) {
                String url = "https://api.todoist.com/api/v1/tasks/filter?limit=200&query=" + enc(query)
                        + (cursor != null ? "&cursor=" + enc(cursor) : "");
                JSONObject o = new JSONObject(get(url, "Bearer " + token));
                JSONArray r = o.optJSONArray("results");
                if (r != null) count += r.length();
                cursor = o.isNull("next_cursor") ? null : o.optString("next_cursor", null);
                if (cursor == null || cursor.isEmpty()) break;
            }
            return (int) remember(key, count);
        } catch (Exception e) {
            return -1;
        }
    }

    // ---------------------------------------------------------------- Toggl

    public static double togglMinutesToday(Context ctx, String project, boolean fresh) {
        long day = Store.dayStart();
        return togglMinutes(ctx, project, day, Store.addDays(day, 1), fresh);
    }

    /** Minuten in [from, to), optional nur Projekte/Beschreibungen, deren Name "project" enthält. */
    public static double togglMinutes(Context ctx, String project, long from, long to, boolean fresh) {
        String key = "tg|" + project + "|" + from + "|" + to;
        Double c = cached(key, fresh);
        if (c != null) return c;
        String token = s(ctx).getString("toggl_token", "").trim();
        if (token.isEmpty()) return -1;
        String auth = "Basic " + Base64.encodeToString((token + ":api_token").getBytes(), Base64.NO_WRAP);
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ROOT);
            String url = "https://api.track.toggl.com/api/v9/me/time_entries?start_date=" + enc(f.format(new Date(from)))
                    + "&end_date=" + enc(f.format(new Date(to)));
            JSONArray entries = new JSONArray(get(url, auth));

            Map<Long, String> projects = new HashMap<>();
            String p = project == null ? "" : project.trim().toLowerCase(Locale.GERMANY);
            if (!p.isEmpty()) {
                try {
                    JSONArray pr = new JSONArray(get("https://api.track.toggl.com/api/v9/me/projects", auth));
                    for (int i = 0; i < pr.length(); i++) {
                        JSONObject o = pr.optJSONObject(i);
                        if (o != null) projects.put(o.optLong("id"), o.optString("name"));
                    }
                } catch (Exception ignored) {
                }
            }
            SimpleDateFormat parse = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ROOT);
            double sec = 0;
            long now = System.currentTimeMillis();
            for (int i = 0; i < entries.length(); i++) {
                JSONObject e = entries.optJSONObject(i);
                if (e == null) continue;
                if (!p.isEmpty()) {
                    String pn = projects.get(e.optLong("project_id"));
                    String desc = e.optString("description", "");
                    boolean match = (pn != null && pn.toLowerCase(Locale.GERMANY).contains(p))
                            || desc.toLowerCase(Locale.GERMANY).contains(p);
                    if (!match) continue;
                }
                long d = e.optLong("duration", 0);
                if (d < 0) {
                    // läuft gerade
                    try {
                        String st = e.optString("start").replaceAll("\\.\\d+", "");
                        d = (now - parse.parse(st).getTime()) / 1000;
                    } catch (Exception ex) {
                        d = 0;
                    }
                }
                sec += Math.max(0, d);
            }
            return remember(key, sec / 60.0);
        } catch (Exception e) {
            return -1;
        }
    }

    /** Verbindungstest für die Einstellungen. */
    public static String test(Context ctx, boolean todoist) {
        if (todoist) {
            int n = todoistOpenCount(ctx, "today | overdue", true);
            return n < 0 ? "Todoist: keine Verbindung (Token prüfen)" : "Todoist verbunden ✓ – " + n + " Aufgaben heute/überfällig";
        }
        double m = togglMinutesToday(ctx, "", true);
        return m < 0 ? "Toggl: keine Verbindung (Token prüfen)" : "Toggl verbunden ✓ – heute " + Math.round(m) + " Min getrackt";
    }

    // ---------------------------------------------------------------- HTTP

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8");
    }

    private static String get(String url, String auth) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(15_000);
        c.setRequestProperty("Authorization", auth);
        c.setRequestProperty("Accept", "application/json");
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        if (in != null) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
            in.close();
        }
        c.disconnect();
        if (code >= 400) throw new Exception("HTTP " + code);
        return bo.toString("UTF-8");
    }
}
