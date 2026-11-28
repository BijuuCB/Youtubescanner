package de.paul.youtubescanner;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.List;
import java.util.Locale;

/** Startseite des Blockers: was gerade gilt, Fokus, Tageswerte, Regeln, Strafen, Verlauf. */
public final class BlockerTab {

    private BlockerTab() {
    }

    public static void render(Activity a, LinearLayout content, Runnable refresh) {
        Store st = Store.get(a);
        BlockEngine e = BlockEngine.get(a);
        e.cleanup();
        long now = System.currentTimeMillis();

        // ------------------------------------------------ Jetzt
        LinearLayout now1 = Ui.card(a);
        now1.addView(Ui.title(a, "Gerade"));
        int shown = 0;
        JSONArray act = st.arr(Store.ACTIVE);
        for (int i = 0; i < act.length(); i++) {
            JSONObject p = act.optJSONObject(i);
            if (p == null) continue;
            boolean future = p.optLong("start") > now;
            String line = (p.optBoolean("focus") ? "🎯 " : "⚠️ ") + p.optString("name") + ": "
                    + Ui.targetsText(a, p.optJSONArray("targets"), p.optBoolean("invert")) + (future ? " ab " + BlockEngine.time(p.optLong("start")) : "")
                    + " bis " + BlockEngine.time(p.optLong("until")) + (p.optBoolean("strict") ? " 🔒" : "");
            TextView t = Ui.text(a, line, 15, p.optBoolean("focus") ? Ui.ACCENT : Ui.RED, false);
            now1.addView(t);
            if (!p.optString("reason").isEmpty() && !p.optBoolean("focus")) now1.addView(Ui.muted(a, "Grund: " + p.optString("reason")));
            if (!future) {
                Button open = Ui.small(a, p.optJSONArray("buyout") != null && p.optJSONArray("buyout").length() > 0
                        ? "Freikaufen …" : "Details / Ausstieg", Ui.CHIP);
                BlockEngine.Result r = new BlockEngine.Result();
                r.kind = "penalty";
                r.id = p.optString("id");
                r.name = p.optString("name");
                r.reason = "bis " + BlockEngine.time(p.optLong("until"));
                JSONArray tg = p.optJSONArray("targets");
                String first = tg != null && tg.length() > 0 ? tg.optString(0) : null;
                open.setOnClickListener(v -> a.startActivity(BlockActivity.intent(a, r, first)));
                LinearLayout btns = Ui.row(a);
                btns.addView(open);
                if (!e.isStrictNow(p, "p:" + p.optString("id"), now) && p.optBoolean("focus")) {
                    Button end = Ui.small(a, "Fokus beenden", Ui.CHIP);
                    end.setOnClickListener(v -> {
                        e.endActive(p.optString("id"), "von Hand");
                        refresh.run();
                    });
                    btns.addView(end);
                }
                now1.addView(btns);
            }
            shown++;
        }
        JSONArray rules = st.arr(Store.RULES);
        for (int i = 0; i < rules.length(); i++) {
            JSONObject r = rules.optJSONObject(i);
            if (r == null || !r.optBoolean("enabled", true)) continue;
            long end = BlockEngine.periodEnd(r, now);
            if (end < 0) continue;
            String status = status(a, e, r, now, end);
            if (status == null) continue;
            now1.addView(Ui.text(a, status, 15, Ui.TEXT, false));
            shown++;
        }
        if (shown == 0) now1.addView(Ui.muted(a, "Nichts gesperrt. Alles frei."));
        if (!WatchdogJob.isServiceRunning(a)) {
            now1.addView(Ui.text(a, "⚠️ Der Blocker braucht die Bedienungshilfe „Fokus Scanner“ – ohne sie wird nichts gesperrt.", 14, Ui.RED, true));
        }
        content.addView(now1);

        // ------------------------------------------------ Fokus
        LinearLayout f = Ui.card(a);
        f.addView(Ui.title(a, "🎯 Fokus jetzt"));
        f.addView(Ui.muted(a, "Sperrt deine Ablenkungs-Apps sofort (in den Einstellungen wählbar)."));
        Switch strictF = Ui.sw(a, "strikt", st.settings().getBoolean("focus_strict", true));
        strictF.setOnCheckedChangeListener((x, on) -> st.settings().edit().putBoolean("focus_strict", on).apply());
        LinearLayout fr = Ui.row(a);
        for (int m : new int[]{25, 50, 90, 120, 240}) {
            Button b = Ui.small(a, m < 120 ? m + " Min" : (m / 60) + " Std", Ui.ACCENT);
            b.setOnClickListener(v -> {
                e.startFocus(m, st.settings().getBoolean("focus_strict", true));
                Ui.toast(a, "Fokus läuft – " + m + " Min");
                refresh.run();
            });
            fr.addView(b);
        }
        f.addView(Ui.hscroll(a, fr));
        f.addView(strictF);
        content.addView(f);

        // ------------------------------------------------ Heute
        renderToday(a, content, refresh);

        // ------------------------------------------------ Regeln
        LinearLayout rc = Ui.card(a);
        rc.addView(Ui.title(a, "Regeln"));
        if (rules.length() == 0) rc.addView(Ui.muted(a, "Noch keine Regeln. Starte mit einer Vorlage."));
        for (int i = 0; i < rules.length(); i++) {
            JSONObject r = rules.optJSONObject(i);
            if (r == null) continue;
            boolean locked = e.ruleLocked(r);
            LinearLayout row = Ui.row(a);
            row.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(Ui.text(a, (r.optBoolean("strict") ? "🔒 " : "") + r.optString("name"), 16, Ui.TEXT, true));
            col.addView(Ui.muted(a, modeName(r.optString("mode")) + " · " + Ui.targetsText(a, r.optJSONArray("targets"), r.optBoolean("invert"))
                    + " · " + BlockEngine.windowsText(r)));
            JSONArray cs = r.optJSONArray("conds");
            if (cs != null && cs.length() > 0 && !"pause".equals(r.optString("mode"))) {
                StringBuilder sb = new StringBuilder("budget".equals(r.optString("mode")) ? "verdienen: " : "frei durch: ");
                for (int k = 0; k < cs.length(); k++) {
                    if (k > 0) sb.append(r.optBoolean("condAll", true) ? " + " : " oder ");
                    sb.append(Cond.describe(a, cs.optJSONObject(k)));
                }
                col.addView(Ui.muted(a, sb.toString()));
            }
            col.setOnClickListener(v -> a.startActivity(RuleEditActivity.edit(a, r.optString("id"))));
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Switch on = new Switch(a);
            on.setChecked(r.optBoolean("enabled", true));
            on.setEnabled(!locked);
            on.setOnCheckedChangeListener((x, v) -> {
                try {
                    JSONObject cur = st.find(Store.RULES, r.optString("id"));
                    if (cur == null) return;
                    if (e.ruleLocked(cur)) {
                        x.setChecked(true);
                        Ui.toast(a, "Strikt – gerade nicht abschaltbar");
                        return;
                    }
                    cur.put("enabled", v);
                    st.upsert(Store.RULES, cur);
                    st.log("rule", "Regel " + (v ? "an" : "aus") + ": " + cur.optString("name"));
                } catch (Exception ignored) {
                }
            });
            row.addView(on);
            rc.addView(row);
        }
        Button addR = Ui.button(a, "+ Regel");
        addR.setOnClickListener(v -> {
            String[] items = new String[Templates.RULES.length + 1];
            items[0] = "✏️ Leere Regel\nalles selbst einstellen";
            for (int i = 0; i < Templates.RULES.length; i++) items[i + 1] = Templates.RULES[i][1] + "\n" + Templates.RULES[i][2];
            Ui.choose(a, "Neue Regel", items, w -> a.startActivity(w == 0 ? RuleEditActivity.create(a, null)
                    : RuleEditActivity.create(a, Templates.RULES[w - 1][0])));
        });
        rc.addView(addR);
        content.addView(rc);

        // ------------------------------------------------ Strafen
        boolean strictNow = e.strictActive();
        LinearLayout pc = Ui.card(a);
        pc.addView(Ui.title(a, "Strafen"));
        JSONArray ps = st.arr(Store.PENALTIES);
        if (ps.length() == 0) pc.addView(Ui.muted(a, "Keine Strafen eingestellt."));
        for (int i = 0; i < ps.length(); i++) {
            JSONObject p = ps.optJSONObject(i);
            if (p == null) continue;
            LinearLayout row = Ui.row(a);
            row.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(Ui.text(a, p.optString("name"), 16, Ui.TEXT, true));
            col.addView(Ui.muted(a, Penalties.describeTrigger(a, p.optJSONObject("trigger") == null ? new JSONObject() : p.optJSONObject("trigger"))
                    + " → " + Penalties.describeCons(a, p.optJSONObject("cons") == null ? new JSONObject() : p.optJSONObject("cons"))));
            col.addView(Ui.muted(a, "geprüft " + BlockEngine.daysText(p.optInt("days", 127)) + " um " + BlockEngine.hm(p.optInt("checkAt", 1410))));
            col.setOnClickListener(v -> {
                if (strictNow) {
                    Ui.toast(a, "Während des strikten Modus lassen sich Strafen nicht ändern");
                    return;
                }
                a.startActivity(PenaltyEditActivity.edit(a, p.optString("id")));
            });
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Switch on = new Switch(a);
            on.setChecked(p.optBoolean("enabled", true));
            on.setEnabled(!strictNow || !p.optBoolean("enabled", true));
            on.setOnCheckedChangeListener((x, v) -> {
                try {
                    JSONObject cur = st.find(Store.PENALTIES, p.optString("id"));
                    if (cur == null) return;
                    cur.put("enabled", v);
                    st.upsert(Store.PENALTIES, cur);
                    if (v) Penalties.initEval(a, cur);
                } catch (Exception ignored) {
                }
            });
            row.addView(on);
            pc.addView(row);
        }
        Button addP = Ui.button(a, "+ Strafe");
        addP.setOnClickListener(v -> {
            String[] items = new String[Templates.PENALTIES.length];
            for (int i = 0; i < items.length; i++) items[i] = Templates.PENALTIES[i][1] + "\n" + Templates.PENALTIES[i][2];
            Ui.choose(a, "Neue Strafe (danach frei anpassbar)", items,
                    w -> a.startActivity(PenaltyEditActivity.create(a, Templates.PENALTIES[w][0])));
        });
        pc.addView(addP);
        content.addView(pc);

        // ------------------------------------------------ Verlauf
        LinearLayout lc = Ui.card(a);
        lc.addView(Ui.title(a, "Verlauf"));
        int streak = cleanStreak(a);
        lc.addView(Ui.text(a, "🔥 " + streak + (streak == 1 ? " Tag" : " Tage") + " ohne Strafe und ohne Ausstieg", 15, Ui.GOLD, true));
        JSONArray log = st.arr(Store.LOG);
        SimpleDateFormat fmt = new SimpleDateFormat("EE HH:mm", Locale.GERMANY);
        for (int i = 0; i < Math.min(20, log.length()); i++) {
            JSONObject o = log.optJSONObject(i);
            if (o == null) continue;
            lc.addView(Ui.text(a, fmt.format(o.optLong("ts")) + "  " + o.optString("text"), 13,
                    "penalty".equals(o.optString("kind")) || "escape".equals(o.optString("kind")) ? Ui.RED : Ui.MUTED, false));
        }
        content.addView(lc);

        Button set = Ui.soft(a, "⚙️ Einstellungen: Schutz, Passwort, Geräte, Orte, Todoist/Toggl");
        set.setOnClickListener(v -> a.startActivity(new Intent(a, SettingsActivity.class)));
        content.addView(set);
        Ui.space(content, 12);
    }

    private static String modeName(String m) {
        for (String[] x : BlockEngine.MODES) if (x[0].equals(m)) return x[1];
        return m;
    }

    private static String status(Activity a, BlockEngine e, JSONObject r, long now, long end) {
        String id = r.optString("id");
        String name = r.optString("name");
        long grant = e.grantUntil(id), pause = e.pausedUntil(id);
        if (grant > now) return "✓ " + name + ": frei bis " + BlockEngine.time(grant);
        if (pause > now) return "⏸ " + name + ": pausiert bis " + BlockEngine.time(pause);
        switch (r.optString("mode", "block")) {
            case "block":
                return "🔒 " + name + ": gesperrt bis " + BlockEngine.time(end);
            case "limit": {
                double used = e.usedMinutes(r), allowed = r.optInt("limitMin", 30) + e.bonus(id);
                return (used >= allowed ? "🔒 " : "⏳ ") + name + ": " + Math.round(used) + " / " + Math.round(allowed) + " Min";
            }
            case "budget": {
                double used = e.usedMinutes(r), have = e.budgetMinutes(r);
                if (Double.isNaN(have)) return "💰 " + name + ": wird berechnet …";
                return (used >= have ? "🔒 " : "💰 ") + name + ": " + Math.max(0, Math.round(have - used)) + " Min übrig ("
                        + Math.round(have) + " verdient)";
            }
            case "opens": {
                int n = e.opens(id), max = r.optInt("maxOpens", 5) + (int) Math.round(e.bonus(id));
                return (n >= max ? "🔒 " : "🔢 ") + name + ": " + n + " / " + max + " Öffnungen";
            }
            default:
                return null;
        }
    }

    private static void renderToday(Activity a, LinearLayout content, Runnable refresh) {
        Store st = Store.get(a);
        long day = Store.dayStart();
        LinearLayout c = Ui.card(a);
        c.addView(Ui.title(a, "Heute"));

        // Werte
        JSONObject w = Weights.latest(a);
        String weight = w == null ? "–" : String.format(Locale.GERMANY, "%.1f kg", w.optDouble("kg"));
        double loss = Weights.lossGrams(a, day, 7);
        String trend = Double.isNaN(loss) ? "" : String.format(Locale.GERMANY, " (%+.0f g/7 T)", -loss);
        c.addView(Ui.text(a, "🚴 " + Cond.fmt(Cond.bikeMinutes(a, day, 0)) + " Min Fahrrad   👣 " + Steps.today(a)
                + " Schritte   ⚖️ " + weight + trend, 14, Ui.TEXT, false));
        LinearLayout row = Ui.row(a);
        Button bike = Ui.small(a, BikeService.live != null ? "🚴 Session läuft" : "🚴 Fahrrad starten", Ui.ACCENT);
        bike.setOnClickListener(v -> a.startActivity(new Intent(a, BikeActivity.class)));
        Button weigh = Ui.small(a, "⚖️ Wiegen", Ui.ACCENT);
        weigh.setOnClickListener(v -> a.startActivity(new Intent(a, WeighActivity.class).putExtra("manual", true)));
        row.addView(bike);
        row.addView(weigh);
        c.addView(Ui.hscroll(a, row));

        // Gewohnheiten
        Ui.space(c, 6);
        c.addView(Ui.text(a, "Gewohnheiten", 15, Ui.TEXT, true));
        JSONArray hs = st.arr(Store.HABITS);
        int[] cnt = Habits.todayCount(a);
        if (hs.length() == 0) c.addView(Ui.muted(a, "Leg Gewohnheiten an – sie können Apps freischalten oder Strafen auslösen."));
        else c.addView(Ui.muted(a, cnt[0] + " von " + cnt[1] + " heute erledigt"));
        for (int i = 0; i < hs.length(); i++) {
            JSONObject h = hs.optJSONObject(i);
            if (h == null) continue;
            boolean today = Habits.scheduled(h, day);
            LinearLayout hr = Ui.row(a);
            CheckBox cb = new CheckBox(a);
            cb.setText(h.optString("name") + (today ? "" : "  (heute frei)"));
            cb.setTextColor(today ? Ui.TEXT : Ui.MUTED);
            cb.setChecked(Habits.isDone(a, h.optString("id"), day));
            cb.setOnCheckedChangeListener((x, on) -> Habits.setDone(a, h.optString("id"), on));
            hr.addView(cb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button edit = Ui.small(a, "✎", Ui.CHIP);
            edit.setOnClickListener(v -> editHabit(a, h, refresh));
            hr.addView(edit);
            c.addView(hr);
        }
        Button add = Ui.soft(a, "+ Gewohnheit");
        add.setOnClickListener(v -> editHabit(a, null, refresh));
        c.addView(add);
        content.addView(c);
    }

    private static void editHabit(Activity a, JSONObject h, Runnable refresh) {
        Store st = Store.get(a);
        if (h != null) {
            new AlertDialog.Builder(a).setTitle(h.optString("name"))
                    .setItems(new String[]{"Umbenennen / Wochentage", "Löschen"}, (d, w) -> {
                        if (w == 0) habitForm(a, h, refresh);
                        else {
                            st.remove(Store.HABITS, h.optString("id"));
                            refresh.run();
                        }
                    })
                    .setNegativeButton("Abbrechen", null).show();
            return;
        }
        habitForm(a, null, refresh);
    }

    private static void habitForm(Activity a, JSONObject h, Runnable refresh) {
        Store st = Store.get(a);
        Ui.askText(a, h == null ? "Neue Gewohnheit" : "Gewohnheit", h == null ? "" : h.optString("name"),
                "z. B. Meditation, Zähne, Vitamine", false, name -> {
                    if (name.trim().isEmpty()) return;
                    Ui.askDays(a, h == null ? 127 : h.optInt("days", 127), days -> {
                        try {
                            JSONObject o = h == null ? new JSONObject().put("id", Store.newId()) : new JSONObject(h.toString());
                            o.put("name", name.trim()).put("days", days);
                            st.upsert(Store.HABITS, o);
                        } catch (Exception ignored) {
                        }
                        refresh.run();
                    });
                });
    }

    /** Tage in Folge (bis gestern) ohne neue Strafe und ohne Ausstieg aus dem strikten Modus. */
    private static int cleanStreak(Activity a) {
        JSONArray log = Store.get(a).arr(Store.LOG);
        long today = Store.dayStart();
        long lastBad = -1;
        for (int i = 0; i < log.length(); i++) {
            JSONObject o = log.optJSONObject(i);
            if (o == null) continue;
            String k = o.optString("kind");
            if ("penalty".equals(k) || "escape".equals(k)) {
                lastBad = Math.max(lastBad, o.optLong("ts"));
            }
        }
        long first = log.length() > 0 ? log.optJSONObject(log.length() - 1).optLong("ts") : System.currentTimeMillis();
        long from = lastBad > 0 ? Store.addDays(Store.dayStart(lastBad), 1) : Store.dayStart(first);
        int days = 0;
        for (long d = from; d < today; d = Store.addDays(d, 1)) days++;
        return days;
    }

    @SuppressWarnings("unused")
    private static int color(String s) {
        return Color.parseColor(s);
    }

    @SuppressWarnings("unused")
    private static void noop(List<?> l) {
    }
}
