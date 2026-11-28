package de.paul.youtubescanner;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** Fertige Vorlagen für Regeln und Strafen – alles danach frei änderbar. */
public final class Templates {

    public static final String YT = "com.google.android.youtube";
    public static final String SPOTIFY = "com.spotify.music";

    private static final String[] DISTRACTIONS = {
            YT, "com.instagram.android", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
            "com.facebook.katana", "com.twitter.android", "com.reddit.frontpage", "com.snapchat.android",
            "tv.twitch.android.app", "com.netflix.mediaclient", "com.google.android.apps.youtube.music",
    };

    private Templates() {
    }

    public static boolean installed(Context ctx, String pkg) {
        try {
            ctx.getPackageManager().getApplicationInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    public static JSONArray distractions(Context ctx) {
        JSONArray a = new JSONArray();
        for (String p : DISTRACTIONS) if (installed(ctx, p)) a.put(p);
        if (a.length() == 0) a.put(YT);
        return a;
    }

    /** Sucht eine installierte App über ihren Namen (z. B. "RemNote"). */
    public static String findByLabel(Context ctx, String label) {
        PackageManager pm = ctx.getPackageManager();
        String l = label.toLowerCase(Locale.ROOT);
        for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            CharSequence n = ri.loadLabel(pm);
            if (n != null && n.toString().toLowerCase(Locale.ROOT).contains(l)) return ri.activityInfo.packageName;
        }
        return null;
    }

    private static JSONArray arr(String... s) {
        JSONArray a = new JSONArray();
        for (String x : s) a.put(x);
        return a;
    }

    private static JSONArray win(int s, int e) throws Exception {
        return new JSONArray().put(new JSONObject().put("s", s).put("e", e));
    }

    private static JSONObject rule(String name, JSONArray targets, String mode) throws Exception {
        return new JSONObject().put("id", Store.newId()).put("name", name).put("enabled", true)
                .put("targets", targets).put("invert", false).put("days", 127).put("windows", new JSONArray())
                .put("mode", mode).put("limitMin", 30).put("maxOpens", 5).put("baseMin", 0)
                .put("conds", new JSONArray()).put("condAll", true).put("reward", 0)
                .put("strict", false).put("exitCharge", false).put("exitPassword", true).put("exitEmergency", true);
    }

    public static String[][] RULES = {
            {"night", "🌙 Abends & nachts kein YouTube", "21:30–07:00 gesperrt, strikt, endet beim Laden"},
            {"bike", "🚴 YouTube erst nach dem Fahrrad", "gesperrt, bis du 30 Min über 120 Puls gefahren bist"},
            {"remnote", "📚 Erst Karteikarten, dann YouTube", "20 Min RemNote schaltet 60 Min YouTube frei"},
            {"budget", "💰 Zeitkonto: YouTube verdienen", "1 Min Fahrrad / Lernen = 1 Min YouTube, 15 Min gratis"},
            {"shorts", "▶ Shorts immer gesperrt", "nur der Shorts-Bereich, YouTube selbst bleibt offen"},
            {"morning", "☀️ Handy-freier Morgen", "bis 10 Uhr alles außer Telefon gesperrt, bis Gewohnheiten erledigt"},
            {"social", "📸 Social Media 20 Min/Tag", "Instagram, TikTok & Co. zusammen 20 Min"},
            {"opens", "🔢 YouTube max. 5× am Tag öffnen", "jede Öffnung zählt"},
            {"breath", "🫁 Atempause vor jeder Ablenkung", "30 Sek atmen + Absicht eintippen, dann 10 Min frei"},
            {"gym", "🏋️ Spotify nur im Gym", "Spotify nur freigeschaltet, wenn du im Studio bist"},
    };

    public static JSONObject makeRule(Context ctx, String key) {
        try {
            JSONArray yt = arr(YT);
            switch (key) {
                case "night": {
                    JSONObject r = rule("Abends kein YouTube", yt, "block");
                    r.put("windows", win(21 * 60 + 30, 7 * 60)).put("strict", true).put("exitCharge", true);
                    return r;
                }
                case "bike": {
                    JSONObject r = rule("YouTube erst nach dem Fahrrad", yt, "block");
                    r.put("conds", new JSONArray().put(new JSONObject().put("type", Cond.HR).put("min", 30).put("bpm", 120)));
                    r.put("reward", 0).put("strict", true);
                    return r;
                }
                case "remnote": {
                    JSONObject r = rule("Erst Karteikarten, dann YouTube", yt, "block");
                    String rem = findByLabel(ctx, "RemNote");
                    r.put("conds", new JSONArray().put(new JSONObject().put("type", Cond.APP)
                            .put("pkg", rem == null ? "" : rem).put("label", "RemNote").put("min", 20)));
                    r.put("reward", 60);
                    return r;
                }
                case "budget": {
                    JSONObject r = rule("YouTube verdienen", yt, "budget");
                    r.put("baseMin", 15);
                    JSONArray c = new JSONArray();
                    c.put(new JSONObject().put("type", Cond.HR).put("min", 1).put("bpm", 110).put("earn", 1.0));
                    String rem = findByLabel(ctx, "RemNote");
                    if (rem != null) c.put(new JSONObject().put("type", Cond.APP).put("pkg", rem).put("label", "RemNote").put("min", 1).put("earn", 1.0));
                    c.put(new JSONObject().put("type", Cond.STEPS).put("n", 1000).put("earn", 3.0).put("cap", 30));
                    r.put("conds", c);
                    return r;
                }
                case "shorts": {
                    JSONObject r = rule("Shorts gesperrt", arr(BlockEngine.SHORTS), "block");
                    r.put("strict", true);
                    return r;
                }
                case "morning": {
                    JSONObject r = rule("Handy-freier Morgen", new JSONArray(), "block");
                    r.put("invert", true).put("windows", win(5 * 60, 10 * 60));
                    r.put("conds", new JSONArray().put(new JSONObject().put("type", Cond.HABIT).put("habit", "all")));
                    r.put("reward", 0);
                    return r;
                }
                case "social": {
                    JSONArray t = new JSONArray();
                    for (String p : new String[]{"com.instagram.android", "com.zhiliaoapp.musically", "com.facebook.katana",
                            "com.snapchat.android", "com.twitter.android", "com.reddit.frontpage"}) {
                        if (installed(ctx, p)) t.put(p);
                    }
                    JSONObject r = rule("Social Media 20 Min", t, "limit");
                    r.put("limitMin", 20);
                    return r;
                }
                case "opens": {
                    JSONObject r = rule("YouTube max. 5×", yt, "opens");
                    r.put("maxOpens", 5);
                    return r;
                }
                case "breath": {
                    JSONObject r = rule("Atempause", distractions(ctx), "pause");
                    r.put("conds", new JSONArray().put(new JSONObject().put("type", Cond.PAUSE).put("sec", 30).put("intent", true)));
                    r.put("reward", 10);
                    return r;
                }
                case "gym": {
                    JSONObject r = rule("Spotify nur im Gym", arr(SPOTIFY), "block");
                    JSONArray places = Store.get(ctx).arr(Store.PLACES);
                    String pid = places.length() > 0 ? places.optJSONObject(0).optString("id") : "";
                    r.put("conds", new JSONArray().put(new JSONObject().put("type", Cond.PLACE).put("place", pid).put("mode", "now")));
                    r.put("reward", 90);
                    return r;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static String[][] PENALTIES = {
            {"weight", "⚖️ < 500 g abgenommen → 1 Tag kein YouTube", "sonntags 20 Uhr: Wochenvergleich der Waage"},
            {"habits", "✅ Gewohnheiten nicht gemacht → 1 Tag kein YouTube", "täglich 23:30"},
            {"shorts", "▶ Über 20 Min Shorts → morgen keine Shorts", "täglich 23:55"},
            {"weigh", "📏 Nicht gewogen → morgen kein Spotify", "täglich 12:00"},
            {"strict", "🚨 Strikt gebrochen → 2 Tage kein YouTube", "täglich 23:59"},
            {"learn", "📚 Unter 30 Min gelernt → morgen kein YouTube", "Mo–Fr 22:00, RemNote oder Toggl"},
    };

    private static JSONObject penalty(String name, JSONObject trigger, int checkAt, JSONArray targets, int hours) throws Exception {
        JSONObject cons = new JSONObject().put("targets", targets).put("invert", false).put("hours", hours)
                .put("startNextDay", true).put("strict", true).put("exitCharge", false)
                .put("exitPassword", true).put("exitEmergency", true).put("buyout", new JSONArray()).put("buyoutAll", true);
        return new JSONObject().put("id", Store.newId()).put("name", name).put("enabled", true)
                .put("days", 127).put("checkAt", checkAt).put("trigger", trigger).put("cons", cons);
    }

    public static JSONObject makePenalty(Context ctx, String key) {
        try {
            JSONArray yt = arr(YT);
            switch (key) {
                case "weight": {
                    JSONObject p = penalty("Zu wenig abgenommen", new JSONObject().put("kind", "weight").put("grams", 500).put("days", 7)
                            .put("missingPunish", true), 20 * 60, yt, 24);
                    p.put("days", 64); // Sonntag
                    // Freikaufen: 60 Min Fahrrad
                    p.getJSONObject("cons").put("buyout", new JSONArray().put(new JSONObject().put("type", Cond.HR).put("min", 60).put("bpm", 120)));
                    return p;
                }
                case "habits":
                    return penalty("Gewohnheiten verpasst", new JSONObject().put("kind", "cond")
                            .put("cond", new JSONObject().put("type", Cond.HABIT).put("habit", "all")), 23 * 60 + 30, yt, 24);
                case "shorts":
                    return penalty("Zu viele Shorts", new JSONObject().put("kind", "shorts").put("min", 20), 23 * 60 + 55,
                            arr(BlockEngine.SHORTS), 24);
                case "weigh":
                    return penalty("Nicht gewogen", new JSONObject().put("kind", "cond")
                            .put("cond", new JSONObject().put("type", Cond.WEIGH).put("manual", false)), 12 * 60, arr(SPOTIFY), 24);
                case "strict":
                    return penalty("Strikt gebrochen", new JSONObject().put("kind", "strict"), 23 * 60 + 59, yt, 48);
                case "learn": {
                    String rem = findByLabel(ctx, "RemNote");
                    JSONObject cond = rem != null
                            ? new JSONObject().put("type", Cond.APP).put("pkg", rem).put("label", "RemNote").put("min", 30)
                            : new JSONObject().put("type", Cond.TOGGL).put("min", 30).put("project", "");
                    JSONObject p = penalty("Zu wenig gelernt", new JSONObject().put("kind", "cond").put("cond", cond), 22 * 60, yt, 24);
                    p.put("days", 31);
                    return p;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }
}
