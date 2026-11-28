package de.paul.youtubescanner;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Entscheidet, ob eine App, ein App-Bereich (YouTube Shorts) oder eine Webseite
 * gerade gesperrt ist – aus Regeln (Zeitplan, Tageslimit, Öffnungslimit,
 * Zeitkonto, Atempause), aktiven Strafen und Fokus-Sitzungen.
 *
 * Regel (JSON):
 *  id, name, enabled, targets[], invert, days (Bitmaske Mo=1 … So=64), windows[{s,e}] (Minuten),
 *  mode: block | limit | opens | budget | pause, limitMin, maxOpens, baseMin,
 *  conds[], condAll, reward (Minuten, 0 = bis Ende des Zeitraums),
 *  strict, exitCharge, exitPassword, exitEmergency
 */
public final class BlockEngine {

    public static final String SHORTS = "shorts";
    public static final String WEB = "web:";

    public static final String[][] MODES = {
            {"block", "Sperren", "In den Zeitfenstern komplett gesperrt"},
            {"limit", "Tageslimit", "X Minuten pro Tag, danach gesperrt"},
            {"opens", "Öffnungslimit", "höchstens X-mal pro Tag öffnen"},
            {"budget", "Zeitkonto", "Zeit muss verdient werden (z. B. 1 Min Fahrrad = 1 Min YouTube)"},
            {"pause", "Atempause", "nicht gesperrt, aber vor jedem Öffnen eine Pause"},
    };

    public static class Result {
        public String kind;      // rule | penalty
        public String id;
        public String name;
        public String reason;
        public String mode = "block";
        public long until;       // 0 = unbekannt
        public boolean strict;
        public String target;    // gesperrte App / Bereich
    }

    private static BlockEngine instance;
    private final Context ctx;
    private final Store st;
    private final Set<String> neverBlock = new HashSet<>();
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    // Nutzung heute (ms) je App, im Hintergrund aktualisiert
    private volatile Map<String, Long> usage = new HashMap<>();
    private volatile long usageAt = 0;
    private volatile long usageDay = 0;
    private volatile boolean usageLoading = false;
    // Aktuelle Vordergrund-App (vom Dienst gesetzt)
    public volatile String fgPkg = "";
    public volatile long fgSince = 0;

    // Zeitkonto: verdiente Minuten je Regel (im Hintergrund berechnet)
    private final Map<String, double[]> earned = new HashMap<>();

    private BlockEngine(Context c) {
        ctx = c.getApplicationContext();
        st = Store.get(ctx);
        neverBlock.add(ctx.getPackageName());
        neverBlock.add("com.android.systemui");
        neverBlock.add("android");
        neverBlock.add("com.android.phone");
        neverBlock.add("com.android.dialer");
        neverBlock.add("com.google.android.dialer");
        neverBlock.add("com.android.incallui");
        neverBlock.add("com.android.emergency");
        neverBlock.add("com.android.server.telecom");
        neverBlock.add("com.android.settings");
        neverBlock.add("com.miui.securitycenter");
        neverBlock.add("com.android.permissioncontroller");
        neverBlock.add("com.google.android.permissioncontroller");
        neverBlock.add("com.google.android.packageinstaller");
        neverBlock.add("com.android.packageinstaller");
        neverBlock.add("com.android.deskclock");
        neverBlock.add("com.google.android.deskclock");
        neverBlock.add("com.android.camera");
        PackageManager pm = ctx.getPackageManager();
        for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)) {
            if (ri.activityInfo != null) neverBlock.add(ri.activityInfo.packageName);
        }
    }

    public static synchronized BlockEngine get(Context c) {
        if (instance == null) instance = new BlockEngine(c);
        return instance;
    }

    public boolean isNeverBlocked(String pkg) {
        return pkg == null || neverBlock.contains(pkg) || pkg.contains("inputmethod") || pkg.contains("keyboard");
    }

    public void runBg(Runnable r) {
        bg.execute(() -> {
            try {
                r.run();
            } catch (Exception ignored) {
            }
        });
    }

    // ================================================================ Zeiträume

    /** Ende des aktuellen aktiven Zeitraums einer Regel, oder -1, wenn sie gerade nicht gilt. */
    public static long periodEnd(JSONObject r, long now) {
        int days = r.optInt("days", 127);
        long day = Store.dayStart(now);
        int m = Store.minuteOfDay(now);
        int wd = Store.weekday(now);
        JSONArray w = r.optJSONArray("windows");
        if (w == null || w.length() == 0) {
            return (days & (1 << wd)) != 0 ? Store.addDays(day, 1) : -1;
        }
        long best = -1;
        for (int i = 0; i < w.length(); i++) {
            JSONObject o = w.optJSONObject(i);
            if (o == null) continue;
            int s = o.optInt("s"), e = o.optInt("e");
            if (s == e) continue;
            if (s < e) {
                if ((days & (1 << wd)) != 0 && m >= s && m < e) best = Math.max(best, day + e * 60_000L);
            } else {
                // über Mitternacht: gehört zum Tag, an dem das Fenster beginnt
                if (m >= s && (days & (1 << wd)) != 0) best = Math.max(best, Store.addDays(day, 1) + e * 60_000L);
                int prev = (wd + 6) % 7;
                if (m < e && (days & (1 << prev)) != 0) best = Math.max(best, day + e * 60_000L);
            }
        }
        return best;
    }

    public static String windowsText(JSONObject r) {
        JSONArray w = r.optJSONArray("windows");
        StringBuilder sb = new StringBuilder(daysText(r.optInt("days", 127)));
        if (w == null || w.length() == 0) return sb.append(", ganztägig").toString();
        for (int i = 0; i < w.length(); i++) {
            JSONObject o = w.optJSONObject(i);
            if (o == null) continue;
            sb.append(i == 0 ? ", " : " und ").append(hm(o.optInt("s"))).append("–").append(hm(o.optInt("e")));
        }
        return sb.toString();
    }

    public static String daysText(int days) {
        if (days == 127) return "täglich";
        if (days == 31) return "Mo–Fr";
        if (days == 96) return "Sa+So";
        String[] n = {"Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"};
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 7; i++) if ((days & (1 << i)) != 0) sb.append(sb.length() > 0 ? "," : "").append(n[i]);
        return sb.length() == 0 ? "nie" : sb.toString();
    }

    public static String hm(int minutes) {
        return String.format(Locale.GERMANY, "%02d:%02d", (minutes / 60) % 24, minutes % 60);
    }

    public static String time(long ts) {
        long day = Store.dayStart();
        SimpleDateFormat f = new SimpleDateFormat(ts >= Store.addDays(day, 1) && ts < Store.addDays(day, 2) ? "'morgen' HH:mm"
                : ts >= Store.addDays(day, 2) ? "EE d.M. HH:mm" : "HH:mm", Locale.GERMANY);
        return f.format(ts);
    }

    // ================================================================ Ziele

    public boolean matchesPkg(JSONArray targets, boolean invert, String pkg) {
        if (isNeverBlocked(pkg)) return false;
        boolean in = contains(targets, pkg);
        return invert ? !in : in;
    }

    public static boolean contains(JSONArray a, String s) {
        if (a == null) return false;
        for (int i = 0; i < a.length(); i++) if (s.equals(a.optString(i))) return true;
        return false;
    }

    public static boolean matchesWeb(JSONArray targets, String host) {
        if (targets == null || host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        for (int i = 0; i < targets.length(); i++) {
            String t = targets.optString(i);
            if (!t.startsWith(WEB)) continue;
            String d = t.substring(WEB.length()).toLowerCase(Locale.ROOT);
            if (!d.isEmpty() && (h.equals(d) || h.endsWith("." + d) || h.contains(d))) return true;
        }
        return false;
    }

    // ================================================================ Abfragen

    /**
     * @param target Paketname, "shorts" oder "web:host"
     * @param opening true, wenn die App gerade neu geöffnet wurde (für Öffnungslimit und Atempause)
     */
    public Result check(String target, boolean opening) {
        long now = System.currentTimeMillis();
        boolean isArea = SHORTS.equals(target);
        boolean isWeb = target.startsWith(WEB);
        if (!isArea && !isWeb && isNeverBlocked(target)) return null;

        // 1) Strafen und Fokus-Sitzungen
        JSONArray act = st.arr(Store.ACTIVE);
        for (int i = 0; i < act.length(); i++) {
            JSONObject a = act.optJSONObject(i);
            if (a == null || a.optLong("until") <= now || a.optLong("start") > now) continue;
            if (!matches(a, target) || neededFor(a.optJSONArray("buyout"), target)) continue;
            if (pausedUntil("p:" + a.optString("id")) > now) continue;
            Result r = new Result();
            r.kind = "penalty";
            r.id = a.optString("id");
            r.name = a.optString("name");
            r.until = a.optLong("until");
            r.reason = (a.optBoolean("focus") ? "Fokus-Sitzung" : "Strafe: " + a.optString("reason")) + " – bis " + time(r.until);
            r.strict = isStrictNow(a, "p:" + r.id, now);
            r.target = target;
            return r;
        }

        // 2) Regeln
        JSONArray rules = st.arr(Store.RULES);
        for (int i = 0; i < rules.length(); i++) {
            JSONObject r = rules.optJSONObject(i);
            if (r == null || !r.optBoolean("enabled", true)) continue;
            if (!matches(r, target) || neededFor(r.optJSONArray("conds"), target)) continue;
            long end = periodEnd(r, now);
            if (end < 0) continue;
            String id = r.optString("id");
            if (grantUntil(id) > now || pausedUntil(id) > now) continue;
            String mode = r.optString("mode", "block");
            Result res = new Result();
            res.kind = "rule";
            res.id = id;
            res.name = r.optString("name");
            res.mode = mode;
            res.strict = isStrictNow(r, id, now);
            res.target = target;
            switch (mode) {
                case "block":
                    res.until = end;
                    res.reason = "Gesperrt bis " + time(end);
                    return res;
                case "limit": {
                    double used = usedMinutes(r);
                    double allowed = r.optInt("limitMin", 30) + bonus(id);
                    if (used >= allowed) {
                        res.until = Store.addDays(Store.dayStart(now), 1);
                        res.reason = "Tageslimit erreicht (" + Math.round(used) + " von " + Math.round(allowed) + " Min)";
                        return res;
                    }
                    break;
                }
                case "budget": {
                    double used = usedMinutes(r);
                    double have = budgetMinutes(r);
                    if (Double.isNaN(have)) break; // noch nicht berechnet – beim nächsten Takt
                    if (used >= have) {
                        res.until = 0;
                        res.reason = "Zeitkonto leer (" + Math.round(used) + " von " + Math.round(have) + " Min verbraucht)";
                        return res;
                    }
                    break;
                }
                case "opens": {
                    if (!opening || isArea) break;
                    int n = opens(id);
                    int max = r.optInt("maxOpens", 5) + (int) Math.round(bonus(id));
                    if (n >= max) {
                        res.until = Store.addDays(Store.dayStart(now), 1);
                        res.reason = "Heute schon " + n + "× geöffnet (Limit " + max + ")";
                        return res;
                    }
                    break;
                }
                case "pause": {
                    if (!opening) break;
                    res.reason = "Erst kurz durchatmen";
                    return res;
                }
            }
        }
        return null;
    }

    /** Eine App, die für eine Freischalt-Bedingung gebraucht wird (z. B. RemNote), bleibt immer offen. */
    private static boolean neededFor(JSONArray conds, String target) {
        if (conds == null) return false;
        for (int i = 0; i < conds.length(); i++) {
            JSONObject c = conds.optJSONObject(i);
            if (c == null) continue;
            String t = c.optString("type");
            if (Cond.APP.equals(t) && target.equals(c.optString("pkg"))) return true;
            if (Cond.TOGGL.equals(t) && target.contains("toggl")) return true;
            if ((Cond.TODO_DONE.equals(t) || Cond.TODO_CLEAR.equals(t)) && target.equals("com.todoist")) return true;
        }
        return false;
    }

    private boolean matches(JSONObject r, String target) {
        JSONArray t = r.optJSONArray("targets");
        if (SHORTS.equals(target)) return contains(t, SHORTS);
        if (target.startsWith(WEB)) return matchesWeb(t, target.substring(WEB.length()));
        return matchesPkg(t, r.optBoolean("invert", false), target);
    }

    /** Zählt eine Öffnung für alle passenden Öffnungslimit-Regeln. */
    public void countOpen(String pkg) {
        try {
            JSONArray rules = st.arr(Store.RULES);
            long now = System.currentTimeMillis();
            JSONObject o = st.obj(Store.OPENS);
            String day = Store.dayKey(now);
            boolean changed = false;
            for (int i = 0; i < rules.length(); i++) {
                JSONObject r = rules.optJSONObject(i);
                if (r == null || !r.optBoolean("enabled", true) || !"opens".equals(r.optString("mode"))) continue;
                if (!matches(r, pkg) || periodEnd(r, now) < 0) continue;
                String k = day + "|" + r.optString("id");
                o.put(k, o.optInt(k) + 1);
                changed = true;
            }
            if (changed) {
                JSONObject keep = new JSONObject();
                java.util.Iterator<String> it = o.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    if (k.startsWith(day)) keep.put(k, o.get(k));
                }
                st.put(Store.OPENS, keep);
            }
        } catch (Exception ignored) {
        }
    }

    public int opens(String ruleId) {
        return st.obj(Store.OPENS).optInt(Store.dayKey(System.currentTimeMillis()) + "|" + ruleId);
    }

    // ================================================================ Nutzung

    /** Minuten, die heute in den Ziel-Apps einer Regel verbracht wurden. */
    public double usedMinutes(JSONObject r) {
        refreshUsageIfStale();
        long now = System.currentTimeMillis();
        JSONArray t = r.optJSONArray("targets");
        boolean inv = r.optBoolean("invert", false);
        long ms = 0;
        Map<String, Long> u = usage;
        for (Map.Entry<String, Long> e : u.entrySet()) {
            if (matchesPkg(t, inv, e.getKey())) ms += e.getValue();
        }
        // laufende Sitzung seit der letzten Aktualisierung dazurechnen
        String fg = fgPkg;
        if (!fg.isEmpty() && matchesPkg(t, inv, fg) && fgSince > 0) {
            ms += Math.max(0, now - Math.max(fgSince, usageAt));
        }
        return ms / 60000.0;
    }

    public void refreshUsageIfStale() {
        long now = System.currentTimeMillis();
        long day = Store.dayStart(now);
        if (usageDay != day) {
            usage = new HashMap<>();
            usageDay = day;
            usageAt = day;
        }
        if (now - usageAt < 30_000 || usageLoading) return;
        usageLoading = true;
        runBg(() -> {
            try {
                Map<String, Long> m = new HashMap<>();
                long t0 = System.currentTimeMillis();
                for (UsageReader.AppSession s : new UsageReader(ctx).sessions(day, t0 + 1)) {
                    m.merge(s.pkg, s.duration(), Long::sum);
                }
                usage = m;
                usageAt = t0;
            } finally {
                usageLoading = false;
            }
        });
    }

    /** Verfügbare Minuten im Zeitkonto: Grundguthaben + verdiente Zeit. */
    public double budgetMinutes(JSONObject r) {
        String id = r.optString("id");
        double[] e;
        synchronized (earned) {
            e = earned.get(id);
        }
        long now = System.currentTimeMillis();
        if (e == null || now - (long) e[1] > 60_000 || (long) e[2] != Store.dayStart(now)) {
            final JSONObject rule = r;
            runBg(() -> {
                double v = computeEarned(rule);
                synchronized (earned) {
                    earned.put(rule.optString("id"), new double[]{v, System.currentTimeMillis(), Store.dayStart()});
                }
            });
        }
        if (e == null) return Double.NaN;
        return r.optInt("baseMin", 0) + e[0] + bonus(id);
    }

    /** Verdiente Zeit (blockierend, im Hintergrund aufrufen). */
    public double computeEarned(JSONObject r) {
        JSONArray conds = r.optJSONArray("conds");
        double sum = 0;
        if (conds == null) return 0;
        for (int i = 0; i < conds.length(); i++) {
            JSONObject c = conds.optJSONObject(i);
            if (c == null) continue;
            double earn = c.optDouble("earn", 1);
            double amount = Cond.amountForEarn(ctx, c);
            double v = amount * earn;
            double cap = c.optDouble("cap", 0);
            if (cap > 0) v = Math.min(v, cap);
            sum += v;
        }
        return sum;
    }

    // ================================================================ Freischaltungen

    public long grantUntil(String ruleId) {
        JSONObject g = st.obj(Store.GRANTS).optJSONObject(ruleId);
        return g == null ? 0 : g.optLong("until");
    }

    public double bonus(String ruleId) {
        JSONObject g = st.obj(Store.GRANTS).optJSONObject(ruleId);
        if (g == null || !Store.dayKey(System.currentTimeMillis()).equals(g.optString("day"))) return 0;
        return g.optDouble("bonus", 0);
    }

    /** Bereits für Freischaltungen verbrauchte Menge einer Bedingung (heute). */
    public double consumed(String ruleId, int condIndex) {
        JSONObject g = st.obj(Store.GRANTS).optJSONObject(ruleId);
        if (g == null || !Store.dayKey(System.currentTimeMillis()).equals(g.optString("day"))) return 0;
        JSONObject c = g.optJSONObject("consumed");
        return c == null ? 0 : c.optDouble(String.valueOf(condIndex), 0);
    }

    /**
     * Schaltet eine Regel frei, nachdem ihre Bedingungen erfüllt sind.
     * amounts: aktuelle Tagesmengen der Bedingungen (werden als verbraucht markiert).
     */
    public String grant(JSONObject r, double[] amounts) {
        try {
            long now = System.currentTimeMillis();
            String id = r.optString("id");
            JSONObject all = st.obj(Store.GRANTS);
            JSONObject g = all.optJSONObject(id);
            String day = Store.dayKey(now);
            if (g == null || !day.equals(g.optString("day"))) {
                g = new JSONObject().put("day", day).put("bonus", 0).put("consumed", new JSONObject());
            }
            JSONObject consumed = g.optJSONObject("consumed");
            if (consumed == null) consumed = new JSONObject();
            JSONArray conds = r.optJSONArray("conds");
            if (conds != null && amounts != null) {
                for (int i = 0; i < conds.length() && i < amounts.length; i++) {
                    JSONObject c = conds.optJSONObject(i);
                    if (c != null && Cond.isQuantity(c.optString("type"))) consumed.put(String.valueOf(i), amounts[i]);
                }
            }
            g.put("consumed", consumed);
            int reward = r.optInt("reward", 0);
            String mode = r.optString("mode", "block");
            String msg;
            if ("limit".equals(mode) || "opens".equals(mode)) {
                int add = reward > 0 ? reward : ("opens".equals(mode) ? 3 : 30);
                g.put("bonus", g.optDouble("bonus", 0) + add);
                msg = "opens".equals(mode) ? "+" + add + " Öffnungen" : "+" + add + " Minuten";
            } else {
                long end = periodEnd(r, now);
                if (end < 0) end = Store.addDays(Store.dayStart(now), 1);
                long until = reward > 0 ? Math.min(end, now + reward * 60_000L) : end;
                g.put("until", until).put("at", now);
                msg = "frei bis " + time(until);
            }
            all.put(id, g);
            st.put(Store.GRANTS, all);
            st.log("unlock", r.optString("name") + ": " + msg);
            return msg;
        } catch (Exception e) {
            return "Fehler: " + e.getMessage();
        }
    }

    /** Atempause im Modus "pause": für X Minuten frei. */
    public void grantMinutes(JSONObject r, int minutes) {
        try {
            JSONObject all = st.obj(Store.GRANTS);
            JSONObject g = all.optJSONObject(r.optString("id"));
            if (g == null) g = new JSONObject().put("day", Store.dayKey(System.currentTimeMillis()));
            g.put("until", System.currentTimeMillis() + minutes * 60_000L);
            all.put(r.optString("id"), g);
            st.put(Store.GRANTS, all);
        } catch (Exception ignored) {
        }
    }

    // ================================================================ Strikt / Pause / Ausstiege

    public long pausedUntil(String key) {
        return st.obj(Store.PAUSES).optLong(key, 0);
    }

    public void pause(String key, int minutes, String name, boolean emergency) {
        try {
            JSONObject p = st.obj(Store.PAUSES);
            p.put(key, System.currentTimeMillis() + minutes * 60_000L);
            st.put(Store.PAUSES, p);
            st.log(emergency ? "escape" : "pause", (emergency ? "🚨 Notfall-Freigabe: " : "Pause: ") + name + " für " + minutes + " Min");
        } catch (Exception ignored) {
        }
    }

    public boolean isEscaped(String key, long now) {
        return st.obj(Store.ESCAPES).optLong(key, 0) > now;
    }

    public boolean isStrictNow(JSONObject item, String key, long now) {
        return item.optBoolean("strict", false) && !isEscaped(key, now);
    }

    /** Hebt den strikten Modus bis zum Ende des aktuellen Zeitraums auf. */
    public void escape(String key, long until, String name, String how) {
        try {
            JSONObject e = st.obj(Store.ESCAPES);
            e.put(key, until);
            st.put(Store.ESCAPES, e);
            st.log("escape", "Strikter Modus aufgehoben (" + how + "): " + name);
        } catch (Exception ignored) {
        }
    }

    public static class StrictItem {
        public String key, name;
        public long until;
        public boolean charge, password, emergency;
        public JSONObject src;
    }

    /** Alles, was gerade strikt ist (Regeln in ihrem Zeitraum, strikte Strafen, Fokus). */
    public List<StrictItem> strictItems() {
        long now = System.currentTimeMillis();
        List<StrictItem> out = new ArrayList<>();
        JSONArray rules = st.arr(Store.RULES);
        for (int i = 0; i < rules.length(); i++) {
            JSONObject r = rules.optJSONObject(i);
            if (r == null || !r.optBoolean("enabled", true)) continue;
            long end = periodEnd(r, now);
            if (end < 0 || !isStrictNow(r, r.optString("id"), now)) continue;
            out.add(item(r, r.optString("id"), end));
        }
        JSONArray act = st.arr(Store.ACTIVE);
        for (int i = 0; i < act.length(); i++) {
            JSONObject a = act.optJSONObject(i);
            if (a == null || a.optLong("until") <= now || a.optLong("start") > now) continue;
            String key = "p:" + a.optString("id");
            if (!isStrictNow(a, key, now)) continue;
            out.add(item(a, key, a.optLong("until")));
        }
        return out;
    }

    private static StrictItem item(JSONObject o, String key, long until) {
        StrictItem s = new StrictItem();
        s.key = key;
        s.name = o.optString("name");
        s.until = until;
        s.charge = o.optBoolean("exitCharge", false);
        s.password = o.optBoolean("exitPassword", false);
        s.emergency = o.optBoolean("exitEmergency", true);
        s.src = o;
        return s;
    }

    public boolean strictActive() {
        return !strictItems().isEmpty();
    }

    /** Ist diese Regel gerade gesperrt gegen Bearbeiten (strikt und in ihrem Zeitraum)? */
    public boolean ruleLocked(JSONObject r) {
        long now = System.currentTimeMillis();
        return r.optBoolean("enabled", true) && periodEnd(r, now) >= 0 && isStrictNow(r, r.optString("id"), now);
    }

    /** Ladekabel eingesteckt: alle strikten Einträge mit diesem Ausstieg werden normal. */
    public int onCharging() {
        int n = 0;
        for (StrictItem s : strictItems()) {
            if (s.charge) {
                escape(s.key, s.until, s.name, "Ladekabel");
                n++;
            }
        }
        return n;
    }

    public int emergencyLeft() {
        int per = st.settings().getInt("emergency_per_month", 3);
        JSONArray a = st.arr(Store.EMERGENCY);
        long since = System.currentTimeMillis() - 30L * 86400_000L;
        int used = 0;
        for (int i = 0; i < a.length(); i++) if (a.optLong(i) > since) used++;
        return Math.max(0, per - used);
    }

    public void useEmergency() {
        JSONArray a = st.arr(Store.EMERGENCY);
        JSONArray keep = new JSONArray();
        long since = System.currentTimeMillis() - 31L * 86400_000L;
        for (int i = 0; i < a.length(); i++) if (a.optLong(i) > since) keep.put(a.optLong(i));
        keep.put(System.currentTimeMillis());
        st.put(Store.EMERGENCY, keep);
    }

    // ================================================================ Fokus-Sitzung

    public void startFocus(int minutes, boolean strict) {
        try {
            long now = System.currentTimeMillis();
            JSONArray targets = new JSONArray(st.settings().getString("focus_targets", "[]"));
            if (targets.length() == 0) targets = Templates.distractions(ctx);
            JSONObject a = new JSONObject()
                    .put("id", Store.newId()).put("pid", "focus").put("focus", true)
                    .put("name", "Fokus " + minutes + " Min").put("reason", "Fokus")
                    .put("start", now).put("until", now + minutes * 60_000L)
                    .put("targets", targets).put("strict", strict)
                    .put("exitCharge", st.settings().getBoolean("focus_exit_charge", false))
                    .put("exitPassword", true).put("exitEmergency", true);
            JSONArray act = st.arr(Store.ACTIVE);
            act.put(a);
            st.put(Store.ACTIVE, act);
            st.log("focus", "Fokus-Sitzung gestartet: " + minutes + " Min" + (strict ? " (strikt)" : ""));
        } catch (Exception ignored) {
        }
    }

    /** Abgelaufene Strafen/Sitzungen aufräumen. */
    public void cleanup() {
        long now = System.currentTimeMillis();
        JSONArray act = st.arr(Store.ACTIVE);
        JSONArray keep = new JSONArray();
        for (int i = 0; i < act.length(); i++) {
            JSONObject a = act.optJSONObject(i);
            if (a != null && a.optLong("until") > now) keep.put(a);
        }
        if (keep.length() != act.length()) st.put(Store.ACTIVE, keep);
    }

    public void endActive(String id, String why) {
        JSONObject a = st.find(Store.ACTIVE, id);
        st.remove(Store.ACTIVE, id);
        if (a != null) st.log("penalty_end", a.optString("name") + " beendet: " + why);
    }
}
