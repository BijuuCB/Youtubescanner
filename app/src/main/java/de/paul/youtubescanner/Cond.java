package de.paul.youtubescanner;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.location.Location;
import android.os.BatteryManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Freischalt-Bedingungen. Jede Bedingung liefert eine Menge "heute" (Minuten,
 * Schritte, Aufgaben …) und ein Ziel. Dieselben Bedingungen dienen auch als
 * Auslöser für Strafen ("bis 22 Uhr nicht erfüllt") und als Zeitquelle für das
 * Zeitkonto ("1 Min Fahrrad = 1 Min YouTube").
 */
public final class Cond {

    public static final String HR = "hr";               // Fahrrad / Herzfrequenz
    public static final String APP = "app";             // Zeit in einer App (z. B. RemNote)
    public static final String PLACE = "place";         // an einem Ort
    public static final String WEIGH = "weigh";         // auf der Waage gewesen
    public static final String HABIT = "habit";         // Gewohnheit(en) abgehakt
    public static final String STEPS = "steps";         // Schritte
    public static final String TODO_DONE = "todoist_done";
    public static final String TODO_CLEAR = "todoist_clear";
    public static final String TOGGL = "toggl";         // Toggl-Zeit (z. B. Lernen)
    public static final String CHARGING = "charging";   // Handy lädt
    public static final String PAUSE = "pause";         // Atempause + Absicht
    public static final String OFFLINE = "offline";     // Handy am Stück weggelegt

    public static final String[][] TYPES = {
            {HR, "🚴 Fahrrad / Herzfrequenz", "X Minuten über Y Puls (Brustgurt, Uhr oder Spinning-Bike per Bluetooth)"},
            {APP, "📚 Zeit in einer App", "z. B. 20 Min Karteikarten in RemNote"},
            {TOGGL, "⏱ Toggl-Zeit", "z. B. 45 Min auf ein Toggl-Projekt getrackt"},
            {PLACE, "📍 Ort", "gerade an einem Ort sein oder heute X Min dort gewesen"},
            {WEIGH, "⚖️ Gewogen", "heute auf der Waage gewesen"},
            {HABIT, "✅ Gewohnheiten", "eine bestimmte oder alle heutigen Gewohnheiten abgehakt"},
            {STEPS, "👣 Schritte", "heute X Schritte gegangen"},
            {TODO_DONE, "☑️ Todoist erledigt", "heute X Aufgaben abgehakt"},
            {TODO_CLEAR, "🧹 Todoist leer", "keine offenen Aufgaben im Filter (z. B. „today | overdue“)"},
            {OFFLINE, "📵 Handy weggelegt", "heute X Min am Stück nicht benutzt (Bildschirm aus)"},
            {CHARGING, "🔌 Handy lädt", "nur freigeben, solange das Handy am Ladekabel hängt"},
            {PAUSE, "🫁 Atempause", "X Sekunden atmen und eintippen, warum du die App öffnen willst"},
    };

    /** Zeitpunkt, zu dem im Sperrbildschirm eine Atempause für eine Regel fertig war. */
    public static final Map<String, Long> pauseDone = new HashMap<>();

    public static class Progress {
        public double have;
        public double need;
        public boolean met;
        public String text;
    }

    private Cond() {
    }

    public static String typeName(String type) {
        for (String[] t : TYPES) if (t[0].equals(type)) return t[1];
        return type;
    }

    // ---------------------------------------------------------------- Texte

    public static String describe(Context ctx, JSONObject c) {
        String t = c.optString("type");
        switch (t) {
            case HR: {
                int bpm = c.optInt("bpm", 0);
                return c.optInt("min", 20) + " Min Fahrrad" + (bpm > 0 ? " über " + bpm + " Puls" : "");
            }
            case APP:
                return c.optInt("min", 20) + " Min in " + c.optString("label", c.optString("pkg"));
            case TOGGL: {
                String p = c.optString("project", "");
                return c.optInt("min", 30) + " Min Toggl" + (p.isEmpty() ? "" : " („" + p + "“)");
            }
            case PLACE: {
                JSONObject pl = Store.get(ctx).find(Store.PLACES, c.optString("place"));
                String name = pl == null ? "?" : pl.optString("name");
                return "now".equals(c.optString("mode", "now")) ? "Gerade bei: " + name
                        : "Heute " + Math.max(1, c.optInt("min", 30)) + " Min bei: " + name;
            }
            case WEIGH:
                return "Heute gewogen" + (c.optBoolean("manual", false) ? " (auch von Hand)" : " (nur mit Waage)");
            case HABIT: {
                String h = c.optString("habit", "all");
                if ("all".equals(h)) return "Alle heutigen Gewohnheiten erledigt";
                JSONObject ho = Store.get(ctx).find(Store.HABITS, h);
                return "Gewohnheit erledigt: " + (ho == null ? "?" : ho.optString("name"));
            }
            case STEPS:
                return c.optInt("n", 6000) + " Schritte";
            case TODO_DONE:
                return c.optInt("n", 3) + " Todoist-Aufgaben erledigt";
            case TODO_CLEAR:
                return "Todoist leer: „" + c.optString("query", "today | overdue") + "“";
            case OFFLINE:
                return c.optInt("min", 60) + " Min am Stück Handy weggelegt";
            case CHARGING:
                return "Handy lädt";
            case PAUSE:
                return c.optInt("sec", 30) + " Sek Atempause" + (c.optBoolean("intent", true) ? " + Absicht" : "");
        }
        return t;
    }

    /** Ist das eine Mengen-Bedingung, die beim Freischalten "verbraucht" wird? */
    public static boolean isQuantity(String type) {
        return HR.equals(type) || APP.equals(type) || TOGGL.equals(type) || STEPS.equals(type)
                || TODO_DONE.equals(type) || (PLACE.equals(type));
    }

    /** Einheit für das Zeitkonto: wie viele "Einheiten" ergeben die eingestellte Gutschrift. */
    public static String earnUnit(String type) {
        switch (type) {
            case STEPS:
                return "1000 Schritte";
            case TODO_DONE:
                return "Aufgabe";
            case HR:
            case APP:
            case TOGGL:
            case PLACE:
            case OFFLINE:
                return "Minute";
            default:
                return "Erfüllung";
        }
    }

    // ---------------------------------------------------------------- Auswertung

    /**
     * Rechnet aus, wie weit die Bedingung heute erfüllt ist. Darf Netzwerk und Ortung nutzen –
     * nur im Hintergrund-Thread aufrufen.
     *
     * @param consumed bereits "verbrauchte" Menge (bei Freischaltungen pro Erfüllung)
     * @param ruleId   für die Atempause
     */
    public static Progress eval(Context ctx, JSONObject c, double consumed, String ruleId, boolean fresh) {
        return evalDay(ctx, c, consumed, ruleId, fresh, Store.dayStart());
    }

    /** Wie eval, aber für einen beliebigen Tag (für Strafen, die nachträglich ausgewertet werden). */
    public static Progress evalDay(Context ctx, JSONObject c, double consumed, String ruleId, boolean fresh, long day) {
        Progress p = new Progress();
        String t = c.optString("type");
        long end = Store.addDays(day, 1);
        boolean today = day == Store.dayStart();
        try {
            switch (t) {
                case HR: {
                    p.need = c.optInt("min", 20);
                    p.have = bikeMinutes(ctx, day, end, c.optInt("bpm", 0)) - consumed;
                    p.text = fmt(p.have) + " / " + (int) p.need + " Min";
                    break;
                }
                case APP: {
                    p.need = c.optInt("min", 20);
                    p.have = appMinutes(ctx, c.optString("pkg"), day, end) - consumed;
                    p.text = fmt(p.have) + " / " + (int) p.need + " Min";
                    break;
                }
                case TOGGL: {
                    p.need = c.optInt("min", 30);
                    double m = Integrations.togglMinutes(ctx, c.optString("project", ""), day, end, fresh);
                    if (m < 0) {
                        p.text = "Toggl nicht erreichbar – Token in den Einstellungen?";
                        p.have = 0;
                        return p;
                    }
                    p.have = m - consumed;
                    p.text = fmt(p.have) + " / " + (int) p.need + " Min";
                    break;
                }
                case PLACE: {
                    JSONObject pl = Store.get(ctx).find(Store.PLACES, c.optString("place"));
                    if (pl == null) {
                        p.text = "Ort gelöscht";
                        return p;
                    }
                    if ("now".equals(c.optString("mode", "now"))) {
                        p.need = 1;
                        if (!today) {
                            p.have = Places.minutesBetween(ctx, pl.optString("id"), day, end) > 0 ? 1 : 0;
                            p.text = p.have > 0 ? "war dort ✓" : "nicht dort gewesen";
                            break;
                        }
                        Location loc = Places.current(ctx, fresh ? 12000 : 0);
                        if (loc == null) {
                            p.text = "Standort unbekannt";
                            return p;
                        }
                        Places.record(ctx, loc);
                        float d = Places.distance(pl, loc);
                        boolean in = d <= pl.optDouble("r", 150) + Math.min(loc.getAccuracy(), 100);
                        p.have = in ? 1 : 0;
                        p.text = in ? "Du bist da ✓" : "noch " + Math.round(d) + " m entfernt";
                    } else {
                        p.need = Math.max(1, c.optInt("min", 30));
                        p.have = Places.minutesBetween(ctx, pl.optString("id"), day, end) - consumed;
                        p.text = fmt(p.have) + " / " + (int) p.need + " Min dort";
                    }
                    break;
                }
                case WEIGH: {
                    p.need = 1;
                    JSONObject w = Weights.latest(ctx);
                    boolean manualOk = c.optBoolean("manual", false);
                    boolean ok = false;
                    JSONArray all = Store.get(ctx).arr(Store.WEIGHTS);
                    for (int i = 0; i < all.length(); i++) {
                        JSONObject o = all.optJSONObject(i);
                        if (o != null && o.optLong("ts") >= day && o.optLong("ts") < end && (manualOk || !"manual".equals(o.optString("src")))) ok = true;
                    }
                    p.have = ok ? 1 : 0;
                    p.text = ok ? "heute gewogen ✓" : (w == null ? "noch nie gewogen" : "heute noch nicht");
                    break;
                }
                case HABIT: {
                    String h = c.optString("habit", "all");
                    if ("all".equals(h)) {
                        int[] dn = Habits.countFor(ctx, day);
                        p.need = Math.max(1, dn[1]);
                        p.have = dn[1] == 0 ? 1 : dn[0];
                        p.text = dn[0] + " / " + dn[1] + " erledigt";
                    } else {
                        p.need = 1;
                        p.have = Habits.isDone(ctx, h, day) ? 1 : 0;
                        p.text = p.have >= 1 ? "erledigt ✓" : "offen";
                    }
                    break;
                }
                case STEPS: {
                    p.need = c.optInt("n", 6000);
                    p.have = Steps.forDay(ctx, day) - consumed;
                    p.text = (int) p.have + " / " + (int) p.need;
                    break;
                }
                case TODO_DONE: {
                    p.need = c.optInt("n", 3);
                    int n = Integrations.todoistDone(ctx, day, end, fresh);
                    if (n < 0) {
                        p.text = "Todoist nicht erreichbar – Token in den Einstellungen?";
                        return p;
                    }
                    p.have = n - consumed;
                    p.text = (int) p.have + " / " + (int) p.need + " Aufgaben";
                    break;
                }
                case TODO_CLEAR: {
                    p.need = 1;
                    int n = Integrations.todoistOpenCount(ctx, c.optString("query", "today | overdue"), fresh);
                    if (n < 0) {
                        p.text = "Todoist nicht erreichbar – Token in den Einstellungen?";
                        return p;
                    }
                    p.have = n == 0 ? 1 : 0;
                    p.text = n == 0 ? "alles erledigt ✓" : n + " noch offen";
                    break;
                }
                case OFFLINE: {
                    p.need = c.optInt("min", 60);
                    p.have = longestOff(ctx, day);
                    p.text = "längste Pause heute: " + fmt(p.have) + " Min";
                    break;
                }
                case CHARGING: {
                    p.need = 1;
                    p.have = isCharging(ctx) ? 1 : 0;
                    p.text = p.have >= 1 ? "lädt ✓" : "nicht am Ladekabel";
                    break;
                }
                case PAUSE: {
                    p.need = 1;
                    Long done = ruleId == null ? null : pauseDone.get(ruleId);
                    p.have = done != null && System.currentTimeMillis() - done < 120_000 ? 1 : 0;
                    p.text = p.have >= 1 ? "erledigt ✓" : "im Sperrbildschirm starten";
                    break;
                }
                default:
                    p.text = "unbekannt";
            }
        } catch (Exception e) {
            p.text = "Fehler: " + e.getMessage();
        }
        if (p.have < 0) p.have = 0;
        p.met = p.need > 0 && p.have >= p.need - 1e-6;
        return p;
    }

    /** Menge heute für das Zeitkonto (ohne Verbrauch). */
    public static double amountForEarn(Context ctx, JSONObject c) {
        String t = c.optString("type");
        Progress p = eval(ctx, c, 0, null, false);
        switch (t) {
            case STEPS:
                return p.have / 1000.0;
            case HR:
            case APP:
            case TOGGL:
            case OFFLINE:
            case TODO_DONE:
                return p.have;
            case PLACE:
                return "now".equals(c.optString("mode", "now")) ? (p.met ? 1 : 0) : p.have;
            default:
                return p.met ? 1 : 0;
        }
    }

    // ---------------------------------------------------------------- Datenquellen

    public static double bikeMinutes(Context ctx, long since, int bpm) {
        return bikeMinutes(ctx, since, Long.MAX_VALUE, bpm);
    }

    public static double bikeMinutes(Context ctx, long since, long until, int bpm) {
        double tenSec = 0;
        JSONArray a = Store.get(ctx).arr(Store.BIKE);
        for (int i = 0; i < a.length(); i++) {
            JSONObject s = a.optJSONObject(i);
            if (s == null || s.optLong("end") < since || s.optLong("start") >= until) continue;
            tenSec += countSamples(s.optLong("start"), s.optString("hr"), s.optString("cad"), since, until, bpm);
        }
        // laufende Session
        BikeService.Live live = BikeService.live;
        if (live != null) tenSec += countSamples(live.start, live.hrCsv(), live.cadCsv(), since, until, bpm);
        return tenSec * 10 / 60.0;
    }

    private static int countSamples(long start, String hrCsv, String cadCsv, long since, long until, int bpm) {
        String[] hr = hrCsv.isEmpty() ? new String[0] : hrCsv.split(",");
        String[] cad = cadCsv.isEmpty() ? new String[0] : cadCsv.split(",");
        int n = Math.max(hr.length, cad.length), count = 0;
        for (int i = 0; i < n; i++) {
            long ts = start + i * 10_000L;
            if (ts < since || ts >= until) continue;
            int h = i < hr.length ? parse(hr[i]) : 0;
            int c = i < cad.length ? parse(cad[i]) : 0;
            if (bpm > 0) {
                if (h >= bpm) count++;
            } else if (h > 0 || c > 0) count++;
        }
        return count;
    }

    private static int parse(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private static final Map<String, double[]> appCache = new HashMap<>();

    public static double appMinutes(Context ctx, String pkg, long since, long until) {
        double[] cached = appCache.get(pkg + "|" + since + "|" + until);
        long now = System.currentTimeMillis();
        if (cached != null && now - (long) cached[1] < 20_000) return cached[0];
        long total = 0;
        List<UsageReader.AppSession> list = new UsageReader(ctx).sessions(since, Math.min(until, now + 1));
        for (UsageReader.AppSession s : list) if (s.pkg.equals(pkg)) total += s.duration();
        double m = total / 60000.0;
        appCache.put(pkg + "|" + since + "|" + until, new double[]{m, now});
        return m;
    }

    public static double longestOff(Context ctx, long day) {
        long dayEnd = Store.addDays(day, 1);
        // Nachtschlaf zählt nicht: erst ab 6 Uhr
        long from = day + 6 * 3600_000L;
        long best = 0;
        JSONArray a = Store.get(ctx).arr(Store.SCREEN_OFF);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            long s = Math.max(o.optLong("s"), from), e = Math.min(o.optLong("e"), dayEnd);
            if (e > s) best = Math.max(best, e - s);
        }
        return best / 60000.0;
    }

    public static boolean isCharging(Context ctx) {
        Intent b = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b == null) return false;
        int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        int plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        return plugged != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
    }

    static String fmt(double v) {
        if (v >= 10 || Math.abs(v - Math.round(v)) < 0.05) return String.valueOf(Math.round(v));
        return String.format(Locale.GERMANY, "%.1f", v);
    }
}
