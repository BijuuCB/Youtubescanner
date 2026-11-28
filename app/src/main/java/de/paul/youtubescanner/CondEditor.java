package de.paul.youtubescanner;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** Dialog zum Anlegen und Bearbeiten einer Bedingung. */
public final class CondEditor {

    private CondEditor() {
    }

    /** @param earn true = im Zeitkonto (Gutschrift statt Ziel) */
    public static void edit(Activity a, JSONObject existing, boolean earn, Ui.Done<JSONObject> cb) {
        if (existing != null) {
            form(a, existing, earn, cb);
            return;
        }
        String[] items = new String[Cond.TYPES.length];
        for (int i = 0; i < items.length; i++) items[i] = Cond.TYPES[i][1] + "\n" + Cond.TYPES[i][2];
        Ui.choose(a, "Welche Bedingung?", items, w -> {
            try {
                JSONObject c = new JSONObject().put("type", Cond.TYPES[w][0]);
                if (earn) c.put("earn", 1.0);
                form(a, c, earn, cb);
            } catch (Exception ignored) {
            }
        });
    }

    private static int i(EditText e, int def) {
        try {
            return (int) Math.round(Double.parseDouble(e.getText().toString().replace(',', '.').trim()));
        } catch (Exception ex) {
            return def;
        }
    }

    private static double d(EditText e, double def) {
        try {
            return Double.parseDouble(e.getText().toString().replace(',', '.').trim());
        } catch (Exception ex) {
            return def;
        }
    }

    private static EditText field(LinearLayout box, String label, String value, boolean number) {
        box.addView(Ui.muted(box.getContext(), label));
        EditText e = Ui.edit(box.getContext(), value, "", number);
        box.addView(e);
        return e;
    }

    private static void form(Activity a, JSONObject c, boolean earn, Ui.Done<JSONObject> cb) {
        String type = c.optString("type");
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(a, 20);
        box.setPadding(p, Ui.dp(a, 8), p, 0);
        ScrollView sv = new ScrollView(a);
        sv.addView(box);

        EditText min = null, bpm = null, n = null, text = null, sec = null, earnF = null, cap = null;
        Switch sw = null;
        final String[] pick = {c.optString("pkg"), c.optString("label"), c.optString("place"), c.optString("habit", "all"),
                c.optString("mode", "now")};

        switch (type) {
            case Cond.HR:
                if (!earn) min = field(box, "Minuten", String.valueOf(c.optInt("min", 30)), true);
                bpm = field(box, "mindestens Puls (0 = jede Bewegung zählt, z. B. Trittfrequenz)", String.valueOf(c.optInt("bpm", 120)), true);
                box.addView(Ui.muted(a, "Gerät koppeln: Einstellungen → Pulsgurt / Smart-Bike."));
                break;
            case Cond.APP: {
                Button b = Ui.soft(a, pick[1].isEmpty() ? "App wählen …" : "App: " + pick[1]);
                b.setOnClickListener(v -> Ui.pickApp(a, ap -> {
                    pick[0] = ap[0];
                    pick[1] = ap[1];
                    b.setText("App: " + ap[1]);
                }));
                box.addView(b);
                if (!earn) min = field(box, "Minuten in der App", String.valueOf(c.optInt("min", 20)), true);
                box.addView(Ui.muted(a, "Zählt die Zeit, in der die App wirklich im Vordergrund war."));
                break;
            }
            case Cond.TOGGL:
                if (!earn) min = field(box, "Minuten", String.valueOf(c.optInt("min", 30)), true);
                text = field(box, "Projekt oder Beschreibung enthält (leer = alles)", c.optString("project", ""), false);
                break;
            case Cond.PLACE: {
                JSONArray places = Store.get(a).arr(Store.PLACES);
                if (places.length() == 0) {
                    box.addView(Ui.text(a, "Noch keine Orte. Lege sie in den Einstellungen an („Orte“ – dort, wo du gerade bist).", 14, Ui.RED, false));
                }
                String[] names = new String[places.length()];
                for (int k = 0; k < places.length(); k++) names[k] = places.optJSONObject(k).optString("name");
                JSONObject cur = Store.get(a).find(Store.PLACES, pick[2]);
                if (cur == null && places.length() > 0) {
                    pick[2] = places.optJSONObject(0).optString("id");
                    cur = places.optJSONObject(0);
                }
                Button b = Ui.soft(a, "Ort: " + (cur == null ? "–" : cur.optString("name")));
                b.setOnClickListener(v -> {
                    if (names.length == 0) return;
                    Ui.choose(a, "Ort", names, w -> {
                        pick[2] = places.optJSONObject(w).optString("id");
                        b.setText("Ort: " + names[w]);
                    });
                });
                box.addView(b);
                Button m = Ui.soft(a, "now".equals(pick[4]) ? "Gerade dort sein" : "Heute X Minuten dort");
                box.addView(m);
                EditText mm = field(box, "Minuten dort (nur bei „Heute X Minuten“)", String.valueOf(c.optInt("min", 30)), true);
                m.setOnClickListener(v -> {
                    pick[4] = "now".equals(pick[4]) ? "today" : "now";
                    m.setText("now".equals(pick[4]) ? "Gerade dort sein" : "Heute X Minuten dort");
                });
                min = mm;
                break;
            }
            case Cond.WEIGH:
                sw = Ui.sw(a, "Auch von Hand eingetragenes Gewicht zählen", c.optBoolean("manual", false));
                box.addView(sw);
                box.addView(Ui.muted(a, "Ohne diesen Schalter zählt nur eine echte Messung der Bluetooth-Waage."));
                break;
            case Cond.HABIT: {
                JSONArray hs = Store.get(a).arr(Store.HABITS);
                String[] names = new String[hs.length() + 1];
                names[0] = "Alle heutigen Gewohnheiten";
                for (int k = 0; k < hs.length(); k++) names[k + 1] = hs.optJSONObject(k).optString("name");
                JSONObject cur = Store.get(a).find(Store.HABITS, pick[3]);
                Button b = Ui.soft(a, cur == null ? names[0] : cur.optString("name"));
                b.setOnClickListener(v -> Ui.choose(a, "Gewohnheit", names, w -> {
                    pick[3] = w == 0 ? "all" : hs.optJSONObject(w - 1).optString("id");
                    b.setText(names[w]);
                }));
                box.addView(b);
                if (hs.length() == 0) box.addView(Ui.text(a, "Noch keine Gewohnheiten – leg sie im Blocker-Tab an.", 14, Ui.RED, false));
                break;
            }
            case Cond.STEPS:
                if (!earn) n = field(box, "Schritte", String.valueOf(c.optInt("n", 6000)), true);
                break;
            case Cond.TODO_DONE:
                if (!earn) n = field(box, "Erledigte Aufgaben heute", String.valueOf(c.optInt("n", 3)), true);
                break;
            case Cond.TODO_CLEAR:
                text = field(box, "Todoist-Filter, der leer sein muss", c.optString("query", "today | overdue"), false);
                box.addView(Ui.muted(a, "Beispiele: „today | overdue“, „#Uni & today“, „@morgens & today“"));
                break;
            case Cond.OFFLINE:
                min = field(box, "Minuten am Stück (Bildschirm aus, ab 6 Uhr)", String.valueOf(c.optInt("min", 60)), true);
                break;
            case Cond.PAUSE:
                sec = field(box, "Sekunden atmen", String.valueOf(c.optInt("sec", 30)), true);
                sw = Ui.sw(a, "Absicht eintippen („Warum öffne ich das?“)", c.optBoolean("intent", true));
                box.addView(sw);
                break;
            case Cond.CHARGING:
                box.addView(Ui.muted(a, "Erfüllt, solange das Handy am Ladekabel hängt – z. B. damit YouTube nur am Schreibtisch geht."));
                break;
        }

        if (earn) {
            box.addView(Ui.divider(a));
            earnF = field(box, "Gutschrift: Minuten pro " + Cond.earnUnit(type), Cond.fmt(c.optDouble("earn", 1)), true);
            cap = field(box, "Höchstens so viele Minuten am Tag (0 = unbegrenzt)", Cond.fmt(c.optDouble("cap", 0)), true);
        }

        final EditText fMin = min, fBpm = bpm, fN = n, fText = text, fSec = sec, fEarn = earnF, fCap = cap;
        final Switch fSw = sw;
        AlertDialog dlg = new AlertDialog.Builder(a).setTitle(Cond.typeName(type)).setView(sv)
                .setPositiveButton("Speichern", (dd, w) -> {
                    try {
                        JSONObject o = new JSONObject(c.toString());
                        if (fMin != null) o.put("min", i(fMin, 20));
                        if (earn && fMin == null && (Cond.HR.equals(type) || Cond.APP.equals(type) || Cond.TOGGL.equals(type))) o.put("min", 1);
                        if (fBpm != null) o.put("bpm", i(fBpm, 0));
                        if (fN != null) o.put("n", i(fN, 1));
                        if (earn && fN == null && (Cond.STEPS.equals(type) || Cond.TODO_DONE.equals(type))) o.put("n", 1);
                        if (fSec != null) o.put("sec", Math.max(5, i(fSec, 30)));
                        if (fText != null) o.put(Cond.TOGGL.equals(type) ? "project" : "query", fText.getText().toString().trim());
                        if (fSw != null) o.put(Cond.WEIGH.equals(type) ? "manual" : "intent", fSw.isChecked());
                        if (Cond.APP.equals(type)) o.put("pkg", pick[0]).put("label", pick[1]);
                        if (Cond.PLACE.equals(type)) o.put("place", pick[2]).put("mode", pick[4]);
                        if (Cond.HABIT.equals(type)) o.put("habit", pick[3]);
                        if (fEarn != null) o.put("earn", d(fEarn, 1));
                        if (fCap != null) o.put("cap", d(fCap, 0));
                        if (Cond.APP.equals(type) && pick[0].isEmpty()) {
                            Ui.toast(a, "Bitte eine App wählen");
                            return;
                        }
                        cb.done(o);
                    } catch (Exception ignored) {
                    }
                })
                .setNegativeButton("Abbrechen", null)
                .create();
        dlg.show();
    }

    /** Liste von Bedingungen in einer Karte darstellen, mit Bearbeiten/Löschen. */
    public static void renderList(Activity a, LinearLayout parent, JSONArray conds, boolean earn, boolean locked, Runnable changed) {
        for (int k = 0; k < conds.length(); k++) {
            final int idx = k;
            JSONObject c = conds.optJSONObject(k);
            if (c == null) continue;
            LinearLayout r = Ui.row(a);
            r.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 4));
            String label = earn
                    ? Cond.typeName(c.optString("type")) + ": " + Cond.fmt(c.optDouble("earn", 1)) + " Min pro " + Cond.earnUnit(c.optString("type"))
                    + (c.optDouble("cap", 0) > 0 ? " (max " + Cond.fmt(c.optDouble("cap")) + ")" : "")
                    : Cond.describe(a, c);
            TextView t = Ui.text(a, "• " + label, 15, Ui.TEXT, false);
            r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (!locked) {
                Button e = Ui.small(a, "✎", Ui.CHIP);
                e.setOnClickListener(v -> edit(a, c, earn, nc -> {
                    try {
                        conds.put(idx, nc);
                        changed.run();
                    } catch (Exception ignored) {
                    }
                }));
                Button x = Ui.small(a, "✕", Ui.CHIP);
                x.setOnClickListener(v -> {
                    conds.remove(idx);
                    changed.run();
                });
                r.addView(e);
                r.addView(x);
            }
            parent.addView(r);
        }
    }
}
