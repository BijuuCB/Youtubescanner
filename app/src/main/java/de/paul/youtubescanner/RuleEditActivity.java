package de.paul.youtubescanner;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;

import org.json.JSONArray;
import org.json.JSONObject;

/** Regel anlegen/bearbeiten. Alles frei einstellbar; im strikten Zeitraum gesperrt. */
public class RuleEditActivity extends Activity {

    private JSONObject r;
    private boolean isNew;
    private boolean locked;
    private LinearLayout content;

    public static Intent edit(Context c, String id) {
        return new Intent(c, RuleEditActivity.class).putExtra("id", id);
    }

    public static Intent create(Context c, String template) {
        return new Intent(c, RuleEditActivity.class).putExtra("template", template);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        String id = getIntent().getStringExtra("id");
        String tpl = getIntent().getStringExtra("template");
        try {
            if (id != null) {
                JSONObject found = Store.get(this).find(Store.RULES, id);
                r = found == null ? null : new JSONObject(found.toString());
            }
            if (r == null) {
                isNew = true;
                r = tpl != null ? Templates.makeRule(this, tpl) : null;
                if (r == null) {
                    r = new JSONObject().put("id", Store.newId()).put("name", "Neue Regel").put("enabled", true)
                            .put("targets", new JSONArray()).put("invert", false).put("days", 127).put("windows", new JSONArray())
                            .put("mode", "block").put("limitMin", 30).put("maxOpens", 5).put("baseMin", 0)
                            .put("conds", new JSONArray()).put("condAll", true).put("reward", 0)
                            .put("strict", false).put("exitCharge", false).put("exitPassword", true).put("exitEmergency", true);
                }
            }
        } catch (Exception e) {
            finish();
            return;
        }
        locked = !isNew && BlockEngine.get(this).ruleLocked(Store.get(this).find(Store.RULES, r.optString("id")));

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        sv.setFitsSystemWindows(true);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        content.setPadding(p, p, p, Ui.dp(this, 40));
        sv.addView(content);
        setContentView(sv);
        render();
    }

    private JSONArray arr(String k) {
        JSONArray a = r.optJSONArray(k);
        if (a == null) {
            a = new JSONArray();
            try {
                r.put(k, a);
            } catch (Exception ignored) {
            }
        }
        return a;
    }

    private void set(String k, Object v) {
        try {
            r.put(k, v);
        } catch (Exception ignored) {
        }
        render();
    }

    private void render() {
        content.removeAllViews();
        String mode = r.optString("mode", "block");
        content.addView(Ui.text(this, isNew ? "Neue Regel" : "Regel bearbeiten", 22, Ui.TEXT, true));
        if (locked) {
            LinearLayout warn = Ui.card(this);
            warn.addView(Ui.text(this, "🔒 Strikter Modus läuft", 16, Ui.RED, true));
            warn.addView(Ui.muted(this, "Diese Regel ist gerade aktiv und strikt. Ändern kannst du sie erst nach dem Zeitraum "
                    + "oder nach einem Ausstieg (Ladekabel / Passwort) im Sperrbildschirm."));
            content.addView(warn);
        }

        // Name
        LinearLayout c1 = Ui.card(this);
        c1.addView(Ui.muted(this, "Name"));
        EditText name = Ui.edit(this, r.optString("name"), "z. B. Abends kein YouTube", false);
        name.setEnabled(!locked);
        name.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
                try {
                    r.put("name", s.toString());
                } catch (Exception ignored) {
                }
            }

            public void afterTextChanged(Editable s) {
            }
        });
        c1.addView(name);
        content.addView(c1);

        // Was
        LinearLayout c2 = Ui.card(this);
        c2.addView(Ui.title(this, "Was wird gesperrt?"));
        c2.addView(Ui.text(this, Ui.targetsText(this, arr("targets"), r.optBoolean("invert")), 15, Ui.TEXT, false));
        Button pick = Ui.button(this, "Apps / Shorts / Webseiten wählen");
        pick.setEnabled(!locked);
        pick.setOnClickListener(v -> Ui.pickTargets(this, arr("targets"), true, t -> set("targets", t)));
        c2.addView(pick);
        Switch inv = Ui.sw(this, "Umkehren: alle Apps AUSSER den gewählten", r.optBoolean("invert"));
        inv.setEnabled(!locked);
        inv.setOnCheckedChangeListener((x, on) -> set("invert", on));
        c2.addView(inv);
        c2.addView(Ui.muted(this, "Telefon, Wecker, Kamera, Einstellungen, Startbildschirm und diese App werden nie gesperrt."));
        content.addView(c2);

        // Art
        LinearLayout c3 = Ui.card(this);
        c3.addView(Ui.title(this, "Art der Regel"));
        String modeName = mode, modeDesc = "";
        for (String[] m : BlockEngine.MODES) if (m[0].equals(mode)) { modeName = m[1]; modeDesc = m[2]; }
        Button mb = Ui.soft(this, modeName + " ▾");
        mb.setEnabled(!locked);
        mb.setOnClickListener(v -> {
            String[] items = new String[BlockEngine.MODES.length];
            for (int i = 0; i < items.length; i++) items[i] = BlockEngine.MODES[i][1] + " – " + BlockEngine.MODES[i][2];
            Ui.choose(this, "Art der Regel", items, w -> {
                String nm = BlockEngine.MODES[w][0];
                try {
                    r.put("mode", nm);
                    if ("pause".equals(nm) && arr("conds").length() == 0) {
                        arr("conds").put(new JSONObject().put("type", Cond.PAUSE).put("sec", 30).put("intent", true));
                        if (r.optInt("reward") == 0) r.put("reward", 10);
                    }
                } catch (Exception ignored) {
                }
                render();
            });
        });
        c3.addView(mb);
        c3.addView(Ui.muted(this, modeDesc));
        if ("limit".equals(mode)) numberRow(c3, "Minuten pro Tag", "limitMin", 30);
        if ("opens".equals(mode)) numberRow(c3, "Öffnungen pro Tag", "maxOpens", 5);
        if ("budget".equals(mode)) numberRow(c3, "Gratis-Minuten pro Tag", "baseMin", 0);
        content.addView(c3);

        // Wann
        LinearLayout c4 = Ui.card(this);
        c4.addView(Ui.title(this, "Wann gilt die Regel?"));
        c4.addView(Ui.text(this, BlockEngine.windowsText(r), 15, Ui.TEXT, false));
        Button days = Ui.soft(this, "Wochentage: " + BlockEngine.daysText(r.optInt("days", 127)));
        days.setEnabled(!locked);
        days.setOnClickListener(v -> Ui.askDays(this, r.optInt("days", 127), d -> set("days", d)));
        c4.addView(days);
        JSONArray w = arr("windows");
        for (int i = 0; i < w.length(); i++) {
            final int idx = i;
            JSONObject o = w.optJSONObject(i);
            LinearLayout row = Ui.row(this);
            Button from = Ui.small(this, "von " + BlockEngine.hm(o.optInt("s")), Ui.CHIP);
            Button to = Ui.small(this, "bis " + BlockEngine.hm(o.optInt("e")), Ui.CHIP);
            Button del = Ui.small(this, "✕", Ui.CHIP);
            from.setEnabled(!locked);
            to.setEnabled(!locked);
            del.setEnabled(!locked);
            from.setOnClickListener(v -> Ui.askTime(this, o.optInt("s"), m -> { try { o.put("s", m); } catch (Exception ignored) { } render(); }));
            to.setOnClickListener(v -> Ui.askTime(this, o.optInt("e"), m -> { try { o.put("e", m); } catch (Exception ignored) { } render(); }));
            del.setOnClickListener(v -> { w.remove(idx); render(); });
            row.addView(from);
            row.addView(to);
            row.addView(del);
            c4.addView(row);
        }
        Button addW = Ui.soft(this, "+ Zeitfenster");
        addW.setEnabled(!locked);
        addW.setOnClickListener(v -> {
            try {
                w.put(new JSONObject().put("s", 21 * 60).put("e", 7 * 60));
            } catch (Exception ignored) {
            }
            render();
        });
        c4.addView(addW);
        c4.addView(Ui.muted(this, "Ohne Zeitfenster gilt die Regel den ganzen Tag. Fenster über Mitternacht (z. B. 22–6 Uhr) gehen."));
        content.addView(c4);

        // Bedingungen
        LinearLayout c5 = Ui.card(this);
        boolean budget = "budget".equals(mode);
        boolean pause = "pause".equals(mode);
        c5.addView(Ui.title(this, budget ? "Womit verdienst du Zeit?" : pause ? "Atempause" : "Freischalten durch …"));
        c5.addView(Ui.muted(this, budget
                ? "Jede Aktivität schreibt Minuten aufs Konto. Was du in den Apps verbrauchst, wird abgezogen."
                : pause ? "Vor jedem Öffnen kommt die Pause. Danach ist die App für die eingestellte Zeit frei."
                : "Wenn du diese Bedingungen erfüllst, wird die Regel freigeschaltet. Ohne Bedingungen geht sie nur über den Ausstieg auf."));
        CondEditor.renderList(this, c5, arr("conds"), budget, locked, this::render);
        Button addC = Ui.soft(this, "+ Bedingung");
        addC.setEnabled(!locked);
        addC.setOnClickListener(v -> CondEditor.edit(this, null, budget, nc -> {
            arr("conds").put(nc);
            render();
        }));
        c5.addView(addC);
        if (!budget && arr("conds").length() > 1) {
            Switch all = Ui.sw(this, r.optBoolean("condAll", true) ? "Alle müssen erfüllt sein" : "Eine reicht", r.optBoolean("condAll", true));
            all.setEnabled(!locked);
            all.setOnCheckedChangeListener((x, on) -> set("condAll", on));
            c5.addView(all);
        }
        if (!budget && arr("conds").length() > 0) {
            int rew = r.optInt("reward", 0);
            String rt;
            if ("limit".equals(mode)) rt = "Belohnung: +" + (rew > 0 ? rew : 30) + " Minuten Limit";
            else if ("opens".equals(mode)) rt = "Belohnung: +" + (rew > 0 ? rew : 3) + " Öffnungen";
            else rt = rew > 0 ? "Belohnung: " + rew + " Min frei (danach neu erfüllen)" : "Belohnung: frei bis zum Ende des Zeitraums";
            Button rb = Ui.soft(this, rt + " ✎");
            rb.setEnabled(!locked);
            rb.setOnClickListener(v -> Ui.askNumber(this, "limit".equals(mode) ? "Extra-Minuten pro Erfüllung"
                            : "opens".equals(mode) ? "Extra-Öffnungen pro Erfüllung"
                            : "Minuten frei pro Erfüllung (0 = bis Ende des Zeitraums)",
                    rew, d -> set("reward", (int) Math.round(d))));
            c5.addView(rb);
        }
        content.addView(c5);

        // Strikt
        LinearLayout c6 = Ui.card(this);
        c6.addView(Ui.title(this, "Strikter Modus"));
        Switch strict = Ui.sw(this, "Strikt: im Zeitraum nicht pausieren, ändern oder löschen", r.optBoolean("strict"));
        strict.setEnabled(!locked);
        strict.setOnCheckedChangeListener((x, on) -> set("strict", on));
        c6.addView(strict);
        if (r.optBoolean("strict")) {
            c6.addView(Ui.muted(this, "Ausstiege – damit hebst du den strikten Modus für den aktuellen Zeitraum auf:"));
            Switch ch = Ui.sw(this, "🔌 Ladekabel einstecken beendet den strikten Modus", r.optBoolean("exitCharge"));
            ch.setEnabled(!locked);
            ch.setOnCheckedChangeListener((x, on) -> set("exitCharge", on));
            c6.addView(ch);
            Switch pw = Ui.sw(this, "🔑 Passwort" + (Store.get(this).hasPassword() ? "" : " (erst in den Einstellungen festlegen)"), r.optBoolean("exitPassword", true));
            pw.setEnabled(!locked);
            pw.setOnCheckedChangeListener((x, on) -> set("exitPassword", on));
            c6.addView(pw);
            Switch em = Ui.sw(this, "🚨 Notfall-Freigabe (begrenzt pro Monat, mit Wartezeit)", r.optBoolean("exitEmergency", true));
            em.setEnabled(!locked);
            em.setOnCheckedChangeListener((x, on) -> set("exitEmergency", on));
            c6.addView(em);
            c6.addView(Ui.muted(this, "Im strikten Modus schützt die App außerdem sich selbst: Deinstallieren, Bedienungshilfe ausschalten "
                    + "und Beenden erzwingen werden abgefangen."));
        }
        content.addView(c6);

        // Speichern
        if (!locked) {
            Button save = Ui.button(this, isNew ? "Regel anlegen" : "Speichern");
            save.setOnClickListener(v -> save());
            content.addView(save);
            if (!isNew) {
                Button del = Ui.button(this, "Regel löschen", Ui.DANGER);
                del.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Regel löschen?")
                        .setPositiveButton("Löschen", (d, x) -> {
                            Store.get(this).remove(Store.RULES, r.optString("id"));
                            Store.get(this).log("rule", "Regel gelöscht: " + r.optString("name"));
                            finish();
                        }).setNegativeButton("Abbrechen", null).show());
                content.addView(del);
            }
        } else {
            Button back = Ui.soft(this, "Zurück");
            back.setOnClickListener(v -> finish());
            content.addView(back);
        }
    }

    private void numberRow(LinearLayout parent, String label, String key, int def) {
        Button b = Ui.soft(this, label + ": " + r.optInt(key, def) + " ✎");
        b.setEnabled(!locked);
        b.setOnClickListener(v -> Ui.askNumber(this, label, r.optInt(key, def), d -> set(key, (int) Math.round(Math.max(0, d)))));
        parent.addView(b);
    }

    private void save() {
        if (arr("targets").length() == 0 && !r.optBoolean("invert")) {
            Ui.toast(this, "Bitte zuerst Apps auswählen");
            return;
        }
        if (r.optBoolean("strict") && r.optBoolean("exitPassword") && !Store.get(this).hasPassword()
                && !r.optBoolean("exitCharge") && !r.optBoolean("exitEmergency")) {
            Ui.toast(this, "Hinweis: noch kein Passwort festgelegt – ohne Ausstieg kommst du im Zeitraum nicht heraus.");
        }
        Store.get(this).upsert(Store.RULES, r);
        Store.get(this).log("rule", (isNew ? "Regel angelegt: " : "Regel geändert: ") + r.optString("name"));
        finish();
    }

    @SuppressWarnings("unused")
    private static ViewGroup.LayoutParams wrap() {
        return new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }
}
