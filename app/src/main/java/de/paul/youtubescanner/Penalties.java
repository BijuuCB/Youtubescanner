package de.paul.youtubescanner;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/**
 * Strafen: werden täglich zur eingestellten Uhrzeit für den Tag ausgewertet.
 *
 * Strafe (JSON):
 *  id, name, enabled, days, checkAt (Minute des Tages),
 *  trigger { kind: cond | weight | shorts | apps | screen | overdue | strict | blocked, … },
 *  cons { targets[], invert, hours, startNextDay, strict, exitCharge, exitPassword, exitEmergency,
 *         buyout[] (Bedingungen zum Freikaufen), buyoutAll }
 */
public final class Penalties {

    public static final String[][] TRIGGERS = {
            {"cond", "Bedingung nicht erfüllt", "z. B. Gewohnheiten, Fahrrad, RemNote, Schritte, Gym, gewogen …"},
            {"weight", "Zu wenig abgenommen", "Gewichtsverlust über X Tage kleiner als Y Gramm"},
            {"shorts", "Zu viele Shorts", "mehr als X Minuten YouTube Shorts"},
            {"apps", "App-Zeit überschritten", "mehr als X Minuten in bestimmten Apps"},
            {"screen", "Bildschirmzeit überschritten", "mehr als X Minuten Handy insgesamt"},
            {"overdue", "Überfällige Todoist-Aufgaben", "mehr als X überfällige Aufgaben"},
            {"blocked", "Zu oft an der Sperre", "mehr als X Versuche, gesperrte Apps zu öffnen"},
            {"strict", "Strikten Modus gebrochen", "Notfall, Ladekabel- oder Passwort-Ausstieg genutzt"},
    };

    private Penalties() {
    }

    public static String triggerName(String kind) {
        for (String[] t : TRIGGERS) if (t[0].equals(kind)) return t[1];
        return kind;
    }

    public static String describeTrigger(Context ctx, JSONObject t) {
        String k = t.optString("kind");
        switch (k) {
            case "cond": {
                JSONObject c = t.optJSONObject("cond");
                return "Nicht geschafft: " + (c == null ? "?" : Cond.describe(ctx, c));
            }
            case "weight":
                return "Weniger als " + t.optInt("grams", 500) + " g in " + t.optInt("days", 7) + " Tagen abgenommen";
            case "shorts":
                return "Mehr als " + t.optInt("min", 30) + " Min Shorts";
            case "apps":
                return "Mehr als " + t.optInt("min", 60) + " Min in " + Ui.targetsText(ctx, t.optJSONArray("targets"), false);
            case "screen":
                return "Mehr als " + t.optInt("min", 240) + " Min Bildschirmzeit";
            case "overdue":
                return "Mehr als " + t.optInt("n", 0) + " überfällige Todoist-Aufgaben";
            case "blocked":
                return "Mehr als " + t.optInt("n", 10) + " Versuche an der Sperre";
            case "strict":
                return "Strikten Modus gebrochen";
        }
        return k;
    }

    public static String describeCons(Context ctx, JSONObject c) {
        int h = c.optInt("hours", 24);
        String dur = h % 24 == 0 ? (h / 24) + (h == 24 ? " Tag" : " Tage") : h + " Std";
        return dur + " " + Ui.targetsText(ctx, c.optJSONArray("targets"), c.optBoolean("invert", false)) + " gesperrt"
                + (c.optBoolean("startNextDay", true) ? " (ab dem nächsten Tag)" : " (sofort)")
                + (c.optBoolean("strict", true) ? ", strikt" : "");
    }

    /** Letzter ausgewerteter Tag für eine neue Strafe setzen, damit sie nicht rückwirkend greift. */
    public static void initEval(Context ctx, JSONObject p) {
        try {
            Store st = Store.get(ctx);
            JSONObject ev = st.obj(Store.PENALTY_EVAL);
            if (ev.has(p.optString("id"))) return;
            long now = System.currentTimeMillis();
            long today = Store.dayStart(now);
            boolean pastCheck = Store.minuteOfDay(now) >= p.optInt("checkAt", 23 * 60 + 30);
            ev.put(p.optString("id"), Store.dayKey(pastCheck ? today : Store.addDays(today, -1)));
            st.put(Store.PENALTY_EVAL, ev);
        } catch (Exception ignored) {
        }
    }

    /** Wertet fällige Strafen aus. Blockierend (Netzwerk) – im Hintergrund aufrufen. */
    public static synchronized void evaluateDue(Context ctx) {
        Store st = Store.get(ctx);
        JSONArray ps = st.arr(Store.PENALTIES);
        JSONObject ev = st.obj(Store.PENALTY_EVAL);
        long now = System.currentTimeMillis();
        long today = Store.dayStart(now);
        boolean changed = false;
        for (int i = 0; i < ps.length(); i++) {
            JSONObject p = ps.optJSONObject(i);
            if (p == null || !p.optBoolean("enabled", true)) continue;
            String id = p.optString("id");
            String last = ev.optString(id, "");
            if (last.isEmpty()) {
                initEval(ctx, p);
                ev = st.obj(Store.PENALTY_EVAL);
                continue;
            }
            int checkAt = p.optInt("checkAt", 23 * 60 + 30);
            // gestern (falls verpasst) und heute
            for (int back = 1; back >= 0; back--) {
                long day = Store.addDays(today, -back);
                String key = Store.dayKey(day);
                if (key.compareTo(last) <= 0) continue;
                if (now < day + checkAt * 60_000L) continue;
                if ((p.optInt("days", 127) & (1 << Store.weekday(day))) != 0) {
                    String reason = triggered(ctx, p.optJSONObject("trigger"), day, checkAt);
                    if (reason != null) activate(ctx, p, day, reason);
                }
                try {
                    ev.put(id, key);
                } catch (Exception ignored) {
                }
                last = key;
                changed = true;
            }
        }
        if (changed) st.put(Store.PENALTY_EVAL, ev);
    }

    /** null = nicht ausgelöst, sonst Begründung. */
    public static String triggered(Context ctx, JSONObject t, long day, int checkAt) {
        if (t == null) return null;
        long dayEnd = Store.addDays(day, 1);
        long until = Math.min(dayEnd, day + checkAt * 60_000L);
        try {
            switch (t.optString("kind")) {
                case "cond": {
                    JSONObject c = t.optJSONObject("cond");
                    if (c == null) return null;
                    if (Cond.PLACE.equals(c.optString("type")) && "now".equals(c.optString("mode", "now"))) {
                        // Für Strafen zählt: heute dort gewesen
                        c = new JSONObject(c.toString()).put("mode", "today").put("min", Math.max(1, c.optInt("min", 1)));
                    }
                    Cond.Progress pr = Cond.evalDay(ctx, c, 0, null, true, day);
                    if (pr.text != null && (pr.text.contains("nicht erreichbar") || pr.text.startsWith("Fehler"))) return null;
                    return pr.met ? null : Cond.describe(ctx, c) + " nicht geschafft (" + pr.text + ")";
                }
                case "weight": {
                    double loss = Weights.lossGrams(ctx, day, t.optInt("days", 7));
                    if (Double.isNaN(loss)) {
                        return t.optBoolean("missingPunish", true) ? "keine Vergleichsmessung (bitte regelmäßig wiegen)" : null;
                    }
                    int need = t.optInt("grams", 500);
                    return loss < need ? String.format(Locale.GERMANY, "nur %.0f g abgenommen (Ziel %d g)", loss, need) : null;
                }
                case "shorts": {
                    long ms = 0;
                    for (ShortsDb.Session s : ShortsDb.get(ctx).between(day, until)) {
                        ms += Math.max(0, Math.min(s.end, until) - Math.max(s.start, day));
                    }
                    int max = t.optInt("min", 30);
                    return ms / 60000 > max ? (ms / 60000) + " Min Shorts (erlaubt " + max + ")" : null;
                }
                case "apps":
                case "screen": {
                    boolean all = "screen".equals(t.optString("kind"));
                    JSONArray targets = t.optJSONArray("targets");
                    long ms = 0;
                    BlockEngine e = BlockEngine.get(ctx);
                    for (UsageReader.AppSession s : new UsageReader(ctx).sessions(day, until)) {
                        if (all || e.matchesPkg(targets, false, s.pkg)) ms += s.duration();
                    }
                    int max = t.optInt("min", all ? 240 : 60);
                    return ms / 60000 > max ? (ms / 60000) + " Min (erlaubt " + max + ")" : null;
                }
                case "overdue": {
                    if (day != Store.dayStart()) return null;
                    int n = Integrations.todoistOpenCount(ctx, "overdue", true);
                    int max = t.optInt("n", 0);
                    return n > max ? n + " überfällige Aufgaben" : null;
                }
                case "blocked":
                case "strict": {
                    String kind = "blocked".equals(t.optString("kind")) ? "blocked" : "escape";
                    JSONArray log = Store.get(ctx).arr(Store.LOG);
                    int n = 0;
                    for (int i = 0; i < log.length(); i++) {
                        JSONObject o = log.optJSONObject(i);
                        if (o != null && kind.equals(o.optString("kind")) && o.optLong("ts") >= day && o.optLong("ts") < until) n++;
                    }
                    if ("strict".equals(kind) || "escape".equals(kind)) return n > 0 ? n + "× strikten Modus verlassen" : null;
                    int max = t.optInt("n", 10);
                    return n > max ? n + " Versuche an der Sperre (erlaubt " + max + ")" : null;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static void activate(Context ctx, JSONObject p, long day, String reason) {
        try {
            JSONObject c = p.optJSONObject("cons");
            if (c == null) c = new JSONObject();
            long now = System.currentTimeMillis();
            long start = c.optBoolean("startNextDay", true) ? Math.max(now, Store.addDays(day, 1)) : now;
            long until = start + c.optInt("hours", 24) * 3600_000L;
            JSONObject a = new JSONObject()
                    .put("id", Store.newId()).put("pid", p.optString("id"))
                    .put("name", p.optString("name")).put("reason", reason)
                    .put("start", start).put("until", until)
                    .put("targets", c.optJSONArray("targets") == null ? new JSONArray() : c.optJSONArray("targets"))
                    .put("invert", c.optBoolean("invert", false))
                    .put("strict", c.optBoolean("strict", true))
                    .put("exitCharge", c.optBoolean("exitCharge", false))
                    .put("exitPassword", c.optBoolean("exitPassword", true))
                    .put("exitEmergency", c.optBoolean("exitEmergency", true))
                    .put("buyout", c.optJSONArray("buyout") == null ? new JSONArray() : c.optJSONArray("buyout"))
                    .put("buyoutAll", c.optBoolean("buyoutAll", true));
            Store st = Store.get(ctx);
            JSONArray act = st.arr(Store.ACTIVE);
            act.put(a);
            st.put(Store.ACTIVE, act);
            st.log("penalty", "⚠️ Strafe „" + p.optString("name") + "“: " + reason + " → " + describeCons(ctx, c));
            notify(ctx, "Strafe: " + p.optString("name"), reason + " → " + describeCons(ctx, c));
        } catch (Exception ignored) {
        }
    }

    static void notify(Context ctx, String title, String text) {
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm == null) return;
        if (nm.getNotificationChannel("blocker") == null) {
            nm.createNotificationChannel(new NotificationChannel("blocker", "Blocker", NotificationManager.IMPORTANCE_DEFAULT));
        }
        Intent open = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(ctx, 5, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(ctx, "blocker")
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        try {
            nm.notify((int) (System.currentTimeMillis() % 100000) + 100, n);
        } catch (SecurityException ignored) {
        }
    }
}
