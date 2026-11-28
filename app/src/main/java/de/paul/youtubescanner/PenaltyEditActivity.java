package de.paul.youtubescanner;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;

import org.json.JSONArray;
import org.json.JSONObject;

/** Strafe anlegen/bearbeiten: Auslöser → Folge (Sperre), optional Freikaufen. */
public class PenaltyEditActivity extends Activity {

    private JSONObject p;
    private boolean isNew;
    private LinearLayout content;

    public static Intent edit(Context c, String id) {
        return new Intent(c, PenaltyEditActivity.class).putExtra("id", id);
    }

    public static Intent create(Context c, String template) {
        return new Intent(c, PenaltyEditActivity.class).putExtra("template", template);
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
                JSONObject f = Store.get(this).find(Store.PENALTIES, id);
                p = f == null ? null : new JSONObject(f.toString());
            }
            if (p == null) {
                isNew = true;
                p = tpl != null ? Templates.makePenalty(this, tpl) : null;
                if (p == null) {
                    p = Templates.makePenalty(this, "habits");
                    p.put("name", "Neue Strafe");
                }
            }
        } catch (Exception e) {
            finish();
            return;
        }
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        sv.setFitsSystemWindows(true);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 16);
        content.setPadding(pad, pad, pad, Ui.dp(this, 40));
        sv.addView(content);
        setContentView(sv);
        render();
    }

    private JSONObject trig() {
        JSONObject t = p.optJSONObject("trigger");
        if (t == null) {
            t = new JSONObject();
            try {
                p.put("trigger", t);
            } catch (Exception ignored) {
            }
        }
        return t;
    }

    private JSONObject cons() {
        JSONObject c = p.optJSONObject("cons");
        if (c == null) {
            c = new JSONObject();
            try {
                p.put("cons", c);
            } catch (Exception ignored) {
            }
        }
        return c;
    }

    private void put(JSONObject o, String k, Object v) {
        try {
            o.put(k, v);
        } catch (Exception ignored) {
        }
        render();
    }

    private void render() {
        content.removeAllViews();
        content.addView(Ui.text(this, isNew ? "Neue Strafe" : "Strafe bearbeiten", 22, Ui.TEXT, true));
        content.addView(Ui.muted(this, "Wird jeden (gewählten) Tag zur Prüfzeit ausgewertet. Trifft der Auslöser zu, startet die Sperre."));
        Ui.space(content, 8);

        LinearLayout c1 = Ui.card(this);
        c1.addView(Ui.muted(this, "Name"));
        EditText name = Ui.edit(this, p.optString("name"), "z. B. Gewohnheiten verpasst", false);
        name.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
                try {
                    p.put("name", s.toString());
                } catch (Exception ignored) {
                }
            }

            public void afterTextChanged(Editable s) {
            }
        });
        c1.addView(name);
        content.addView(c1);

        // Auslöser
        JSONObject t = trig();
        String kind = t.optString("kind", "cond");
        LinearLayout c2 = Ui.card(this);
        c2.addView(Ui.title(this, "Wenn …"));
        Button kb = Ui.soft(this, Penalties.triggerName(kind) + " ▾");
        kb.setOnClickListener(v -> {
            String[] items = new String[Penalties.TRIGGERS.length];
            for (int i = 0; i < items.length; i++) items[i] = Penalties.TRIGGERS[i][1] + " – " + Penalties.TRIGGERS[i][2];
            Ui.choose(this, "Auslöser", items, w -> {
                try {
                    p.put("trigger", new JSONObject().put("kind", Penalties.TRIGGERS[w][0]));
                } catch (Exception ignored) {
                }
                render();
            });
        });
        c2.addView(kb);
        c2.addView(Ui.text(this, Penalties.describeTrigger(this, t), 15, Ui.TEXT, false));
        switch (kind) {
            case "cond": {
                JSONObject c = t.optJSONObject("cond");
                Button cb = Ui.soft(this, c == null ? "Bedingung wählen …" : "Bedingung ändern ✎");
                cb.setOnClickListener(v -> CondEditor.edit(this, c, false, nc -> put(t, "cond", nc)));
                c2.addView(cb);
                break;
            }
            case "weight":
                num(c2, t, "Mindestens abnehmen (Gramm)", "grams", 500);
                num(c2, t, "Zeitraum (Tage)", "days", 7);
                Switch miss = Ui.sw(this, "Fehlende Messung zählt als nicht geschafft", t.optBoolean("missingPunish", true));
                miss.setOnCheckedChangeListener((x, on) -> put(t, "missingPunish", on));
                c2.addView(miss);
                c2.addView(Ui.muted(this, "Verglichen wird der Schnitt der letzten 3 Tage mit dem Schnitt rund um den Tag vor X Tagen – "
                        + "so verfälschen Wasserschwankungen das Ergebnis weniger."));
                break;
            case "shorts":
                num(c2, t, "Erlaubte Minuten Shorts", "min", 30);
                break;
            case "apps": {
                JSONArray tt = t.optJSONArray("targets") == null ? new JSONArray() : t.optJSONArray("targets");
                Button ab = Ui.soft(this, "Apps: " + Ui.targetsText(this, tt, false));
                ab.setOnClickListener(v -> Ui.pickTargets(this, tt, false, sel -> put(t, "targets", sel)));
                c2.addView(ab);
                num(c2, t, "Erlaubte Minuten", "min", 60);
                break;
            }
            case "screen":
                num(c2, t, "Erlaubte Bildschirmzeit (Minuten)", "min", 240);
                break;
            case "overdue":
                num(c2, t, "Erlaubte überfällige Aufgaben", "n", 0);
                break;
            case "blocked":
                num(c2, t, "Erlaubte Versuche", "n", 10);
                break;
        }
        Button test = Ui.soft(this, "🔍 Heute testen (ohne Strafe)");
        test.setOnClickListener(v -> {
            Ui.toast(this, "Prüfe …");
            JSONObject copy;
            try {
                copy = new JSONObject(t.toString());
            } catch (Exception e) {
                return;
            }
            new Thread(() -> {
                String res = Penalties.triggered(this, copy, Store.dayStart(), 24 * 60);
                runOnUiThread(() -> new AlertDialog.Builder(this).setTitle("Stand heute")
                        .setMessage(res == null ? "Würde keine Strafe auslösen ✓" : "Würde auslösen: " + res)
                        .setPositiveButton("OK", null).show());
            }).start();
        });
        c2.addView(test);
        content.addView(c2);

        // Wann prüfen
        LinearLayout c3 = Ui.card(this);
        c3.addView(Ui.title(this, "Wann prüfen?"));
        Button days = Ui.soft(this, "Tage: " + BlockEngine.daysText(p.optInt("days", 127)));
        days.setOnClickListener(v -> Ui.askDays(this, p.optInt("days", 127), d -> put(p, "days", d)));
        c3.addView(days);
        Button at = Ui.soft(this, "Uhrzeit: " + BlockEngine.hm(p.optInt("checkAt", 23 * 60 + 30)));
        at.setOnClickListener(v -> Ui.askTime(this, p.optInt("checkAt", 23 * 60 + 30), m -> put(p, "checkAt", m)));
        c3.addView(at);
        content.addView(c3);

        // Folge
        JSONObject c = cons();
        LinearLayout c4 = Ui.card(this);
        c4.addView(Ui.title(this, "… dann gesperrt:"));
        JSONArray targets = c.optJSONArray("targets") == null ? new JSONArray() : c.optJSONArray("targets");
        c4.addView(Ui.text(this, Penalties.describeCons(this, c), 15, Ui.TEXT, false));
        Button tb = Ui.button(this, "Apps / Shorts / Webseiten wählen");
        tb.setOnClickListener(v -> Ui.pickTargets(this, targets, true, sel -> put(c, "targets", sel)));
        c4.addView(tb);
        Switch inv = Ui.sw(this, "Umkehren: alles AUSSER den gewählten", c.optBoolean("invert", false));
        inv.setOnCheckedChangeListener((x, on) -> put(c, "invert", on));
        c4.addView(inv);
        Button hours = Ui.soft(this, "Dauer: " + c.optInt("hours", 24) + " Stunden ✎");
        hours.setOnClickListener(v -> Ui.askNumber(this, "Dauer in Stunden (24 = 1 Tag)", c.optInt("hours", 24),
                d -> put(c, "hours", (int) Math.max(1, Math.round(d)))));
        c4.addView(hours);
        Switch next = Ui.sw(this, "Erst ab dem nächsten Tag (0 Uhr) statt sofort", c.optBoolean("startNextDay", true));
        next.setOnCheckedChangeListener((x, on) -> put(c, "startNextDay", on));
        c4.addView(next);
        Switch strict = Ui.sw(this, "Strikt", c.optBoolean("strict", true));
        strict.setOnCheckedChangeListener((x, on) -> put(c, "strict", on));
        c4.addView(strict);
        if (c.optBoolean("strict", true)) {
            Switch ch = Ui.sw(this, "🔌 Ladekabel beendet strikt", c.optBoolean("exitCharge", false));
            ch.setOnCheckedChangeListener((x, on) -> put(c, "exitCharge", on));
            c4.addView(ch);
            Switch pw = Ui.sw(this, "🔑 Passwort", c.optBoolean("exitPassword", true));
            pw.setOnCheckedChangeListener((x, on) -> put(c, "exitPassword", on));
            c4.addView(pw);
            Switch em = Ui.sw(this, "🚨 Notfall-Freigabe", c.optBoolean("exitEmergency", true));
            em.setOnCheckedChangeListener((x, on) -> put(c, "exitEmergency", on));
            c4.addView(em);
        }
        content.addView(c4);

        // Freikaufen
        LinearLayout c5 = Ui.card(this);
        c5.addView(Ui.title(this, "Freikaufen (optional)"));
        c5.addView(Ui.muted(this, "Wenn du das schaffst, endet die Strafe früher – z. B. 60 Min Fahrrad oder 10.000 Schritte."));
        JSONArray buy = c.optJSONArray("buyout");
        if (buy == null) {
            buy = new JSONArray();
            try {
                c.put("buyout", buy);
            } catch (Exception ignored) {
            }
        }
        final JSONArray fb = buy;
        CondEditor.renderList(this, c5, fb, false, false, this::render);
        Button add = Ui.soft(this, "+ Bedingung zum Freikaufen");
        add.setOnClickListener(v -> CondEditor.edit(this, null, false, nc -> {
            fb.put(nc);
            render();
        }));
        c5.addView(add);
        if (fb.length() > 1) {
            Switch all = Ui.sw(this, c.optBoolean("buyoutAll", true) ? "Alle nötig" : "Eine reicht", c.optBoolean("buyoutAll", true));
            all.setOnCheckedChangeListener((x, on) -> put(c, "buyoutAll", on));
            c5.addView(all);
        }
        content.addView(c5);

        Button save = Ui.button(this, isNew ? "Strafe anlegen" : "Speichern");
        save.setOnClickListener(v -> {
            if (targets.length() == 0 && !c.optBoolean("invert")) {
                Ui.toast(this, "Bitte wählen, was gesperrt wird");
                return;
            }
            if ("cond".equals(trig().optString("kind")) && trig().optJSONObject("cond") == null) {
                Ui.toast(this, "Bitte eine Bedingung wählen");
                return;
            }
            Store.get(this).upsert(Store.PENALTIES, p);
            Penalties.initEval(this, p);
            Store.get(this).log("rule", (isNew ? "Strafe angelegt: " : "Strafe geändert: ") + p.optString("name"));
            finish();
        });
        content.addView(save);
        if (!isNew) {
            Button del = Ui.button(this, "Strafe löschen", Ui.DANGER);
            del.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Strafe löschen?")
                    .setMessage("Bereits laufende Sperren aus dieser Strafe bleiben bestehen.")
                    .setPositiveButton("Löschen", (d, x) -> {
                        Store.get(this).remove(Store.PENALTIES, p.optString("id"));
                        finish();
                    }).setNegativeButton("Abbrechen", null).show());
            content.addView(del);
        }
    }

    private void num(LinearLayout parent, JSONObject o, String label, String key, int def) {
        Button b = Ui.soft(this, label + ": " + o.optInt(key, def) + " ✎");
        b.setOnClickListener(v -> Ui.askNumber(this, label, o.optInt(key, def), d -> put(o, key, (int) Math.round(Math.max(0, d)))));
        parent.addView(b);
    }
}
