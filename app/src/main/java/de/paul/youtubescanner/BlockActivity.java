package de.paul.youtubescanner;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/**
 * Sperrbildschirm: zeigt, warum etwas gesperrt ist, den Fortschritt der
 * Freischalt-Bedingungen (mit direkten Aktionen: Fahrrad starten, wiegen,
 * Gewohnheiten abhaken, Atempause …) und die erlaubten Ausstiege.
 */
public class BlockActivity extends Activity {

    private String kind, id, pkg;
    private JSONObject item;          // Regel oder aktive Strafe
    private LinearLayout content;
    private final Handler h = new Handler(Looper.getMainLooper());
    private CountDownTimer timer;
    private boolean pauseRunning = false;

    public static Intent intent(Context c, BlockEngine.Result r, String pkg) {
        return new Intent(c, BlockActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                .putExtra("kind", r.kind).putExtra("id", r.id).putExtra("pkg", pkg)
                .putExtra("reason", r.reason).putExtra("mode", r.mode);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.parseColor("#1D1B18"));
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.parseColor("#1D1B18"));
        sv.setFitsSystemWindows(true);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 18);
        content.setPadding(p, Ui.dp(this, 36), p, Ui.dp(this, 40));
        sv.addView(content);
        setContentView(sv);
        load(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        load(i);
    }

    @Override
    protected void onResume() {
        super.onResume();
        BlockEngine.get(this).fgPkg = getPackageName();
        if (item != null && !pauseRunning) render(false);
    }

    private void load(Intent i) {
        kind = i.getStringExtra("kind");
        id = i.getStringExtra("id");
        pkg = i.getStringExtra("pkg");
        item = Store.get(this).find("penalty".equals(kind) ? Store.ACTIVE : Store.RULES, id);
        if (item == null) {
            finish();
            return;
        }
        render(false);
    }

    private boolean isPenalty() {
        return "penalty".equals(kind);
    }

    private String key() {
        return isPenalty() ? "p:" + id : id;
    }

    private JSONArray conds() {
        JSONArray c = item.optJSONArray(isPenalty() ? "buyout" : "conds");
        return c == null ? new JSONArray() : c;
    }

    private TextView t(String s, int sp, int color, boolean bold) {
        TextView v = Ui.text(this, s, sp, color, bold);
        return v;
    }

    private void render(boolean fresh) {
        if (isFinishing()) return;
        content.removeAllViews();
        BlockEngine e = BlockEngine.get(this);
        String mode = isPenalty() ? "block" : item.optString("mode", "block");
        String target = pkg == null ? "" : Ui.appLabel(this, pkg);
        long now = System.currentTimeMillis();

        // Ist es überhaupt noch gesperrt?
        BlockEngine.Result still = pkg == null ? null : e.check(pkg, false);
        boolean gate = "pause".equals(mode);
        if (!gate && still == null && pkg != null && !BlockEngine.SHORTS.equals(pkg)) {
            showFree("✓ " + target + " ist frei");
            return;
        }

        TextView big = t(gate ? "🫁 Kurz durchatmen" : "🔒 " + target, 28, Color.WHITE, true);
        content.addView(big);
        content.addView(t(item.optString("name"), 17, Color.parseColor("#E9E5DC"), true));
        String reason = getIntent().getStringExtra("reason");
        if (still != null) reason = still.reason;
        if (reason != null) content.addView(t(reason, 15, Color.parseColor("#BDB7AC"), false));
        Ui.space(content, 14);

        // Zeitkonto-Info
        if ("budget".equals(mode)) {
            LinearLayout c = darkCard();
            double used = e.usedMinutes(item), have = e.budgetMinutes(item);
            if (Double.isNaN(have)) have = item.optInt("baseMin", 0);
            c.addView(t("Zeitkonto heute", 16, Color.WHITE, true));
            c.addView(t(Math.round(used) + " von " + Math.round(have) + " Min verbraucht", 15, Color.parseColor("#E9E5DC"), false));
            c.addView(Ui.bar(this, have <= 0 ? 1 : used / have, Ui.RED));
            c.addView(t("Mehr Zeit verdienst du mit:", 14, Color.parseColor("#BDB7AC"), false));
            JSONArray cs = conds();
            for (int i = 0; i < cs.length(); i++) {
                JSONObject cc = cs.optJSONObject(i);
                c.addView(t("• " + Cond.typeName(cc.optString("type")) + ": " + Cond.fmt(cc.optDouble("earn", 1)) + " Min pro "
                        + Cond.earnUnit(cc.optString("type")), 14, Color.WHITE, false));
                actionFor(c, cc);
            }
            content.addView(c);
        }

        // Bedingungen
        JSONArray cs = conds();
        if (cs.length() > 0 && !"budget".equals(mode)) {
            LinearLayout c = darkCard();
            c.addView(t(isPenalty() ? "Freikaufen" : gate ? "So geht's weiter" : "Freischalten", 18, Color.WHITE, true));
            boolean all = item.optBoolean(isPenalty() ? "buyoutAll" : "condAll", true);
            if (cs.length() > 1) c.addView(t(all ? "Alles erfüllen:" : "Eins davon reicht:", 13, Color.parseColor("#BDB7AC"), false));
            LinearLayout list = new LinearLayout(this);
            list.setOrientation(LinearLayout.VERTICAL);
            c.addView(list);
            for (int i = 0; i < cs.length(); i++) {
                JSONObject cc = cs.optJSONObject(i);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
                row.addView(t(Cond.describe(this, cc), 16, Color.WHITE, false));
                TextView prog = t("…", 14, Color.parseColor("#BDB7AC"), false);
                prog.setTag("prog" + i);
                row.addView(prog);
                actionFor(row, cc);
                list.addView(row);
            }
            Button check = Ui.button(this, "Jetzt prüfen");
            check.setTag("check");
            check.setOnClickListener(v -> evaluate(true));
            c.addView(check);
            content.addView(c);
            evaluate(fresh);
        } else if (!"budget".equals(mode) && !isPenalty()) {
            LinearLayout c = darkCard();
            c.addView(t("Keine Freischalt-Bedingung – diese Sperre lässt sich nur über die Ausstiege lösen.", 14,
                    Color.parseColor("#BDB7AC"), false));
            content.addView(c);
        }

        // Ausstiege (bei der Atempause unnötig)
        if (!gate) renderExits(e, now);

        Button home = Ui.soft(this, "Zum Startbildschirm");
        home.setOnClickListener(v -> goHome());
        content.addView(home);
    }

    private LinearLayout darkCard() {
        LinearLayout c = Ui.card(this);
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(Color.parseColor("#2A2723"));
        d.setCornerRadius(Ui.dp(this, 14));
        c.setBackground(d);
        return c;
    }

    /** Direkte Aktion passend zur Bedingung. */
    private void actionFor(LinearLayout parent, JSONObject c) {
        String type = c.optString("type");
        LinearLayout row = Ui.row(this);
        switch (type) {
            case Cond.HR: {
                Button b = Ui.small(this, BikeService.live != null ? "🚴 Session läuft – ansehen" : "🚴 Fahrrad-Session starten", Ui.ACCENT);
                b.setOnClickListener(v -> startActivity(new Intent(this, BikeActivity.class).putExtra("autostart", true)));
                row.addView(b);
                break;
            }
            case Cond.WEIGH: {
                Button b = Ui.small(this, "⚖️ Jetzt wiegen", Ui.ACCENT);
                b.setOnClickListener(v -> startActivity(new Intent(this, WeighActivity.class)
                        .putExtra("manual", c.optBoolean("manual", false))));
                row.addView(b);
                break;
            }
            case Cond.APP: {
                String p = c.optString("pkg");
                Intent li = p.isEmpty() ? null : getPackageManager().getLaunchIntentForPackage(p);
                if (li != null) {
                    Button b = Ui.small(this, "Öffne " + c.optString("label", "App"), Ui.ACCENT);
                    b.setOnClickListener(v -> startActivity(li));
                    row.addView(b);
                }
                break;
            }
            case Cond.HABIT: {
                JSONArray hs = Store.get(this).arr(Store.HABITS);
                String which = c.optString("habit", "all");
                long day = Store.dayStart();
                LinearLayout col = new LinearLayout(this);
                col.setOrientation(LinearLayout.VERTICAL);
                for (int i = 0; i < hs.length(); i++) {
                    JSONObject hb = hs.optJSONObject(i);
                    if (hb == null || !Habits.scheduled(hb, day)) continue;
                    if (!"all".equals(which) && !which.equals(hb.optString("id"))) continue;
                    CheckBox cb = new CheckBox(this);
                    cb.setText(hb.optString("name"));
                    cb.setTextColor(Color.WHITE);
                    cb.setChecked(Habits.isDone(this, hb.optString("id"), day));
                    cb.setOnCheckedChangeListener((x, on) -> {
                        Habits.setDone(this, hb.optString("id"), on);
                        evaluate(false);
                    });
                    col.addView(cb);
                }
                parent.addView(col);
                break;
            }
            case Cond.PLACE: {
                Button b = Ui.small(this, "📍 Standort prüfen", Ui.ACCENT);
                b.setOnClickListener(v -> {
                    if (!Places.hasPermission(this)) {
                        requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,
                                android.Manifest.permission.ACCESS_COARSE_LOCATION}, 31);
                        return;
                    }
                    evaluate(true);
                });
                row.addView(b);
                break;
            }
            case Cond.PAUSE: {
                Button b = Ui.small(this, "🫁 Atempause starten (" + c.optInt("sec", 30) + " Sek)", Ui.ACCENT);
                b.setOnClickListener(v -> breathe(c));
                row.addView(b);
                break;
            }
            case Cond.CHARGING:
            default:
                break;
        }
        if (row.getChildCount() > 0) parent.addView(row);
    }

    // ------------------------------------------------------------ Auswertung

    private void evaluate(boolean fresh) {
        JSONArray cs = conds();
        if (cs.length() == 0) return;
        final JSONObject snapshot = item;
        Button check = content.findViewWithTag("check");
        if (check != null) {
            check.setEnabled(false);
            check.setText("Prüfe …");
        }
        BlockEngine e = BlockEngine.get(this);
        new Thread(() -> {
            Cond.Progress[] res = new Cond.Progress[cs.length()];
            double[] amounts = new double[cs.length()];
            for (int i = 0; i < cs.length(); i++) {
                JSONObject c = cs.optJSONObject(i);
                double consumed = isPenalty() ? 0 : e.consumed(id, i);
                res[i] = Cond.eval(this, c, consumed, id, fresh);
                amounts[i] = res[i].have + consumed;
            }
            runOnUiThread(() -> showProgress(snapshot, res, amounts));
        }).start();
    }

    private void showProgress(JSONObject snapshot, Cond.Progress[] res, double[] amounts) {
        if (snapshot != item || isFinishing()) return;
        boolean all = item.optBoolean(isPenalty() ? "buyoutAll" : "condAll", true);
        boolean ok = all;
        for (int i = 0; i < res.length; i++) {
            TextView tv = content.findViewWithTag("prog" + i);
            if (tv != null) {
                tv.setText((res[i].met ? "✓ " : "○ ") + res[i].text);
                tv.setTextColor(res[i].met ? Color.parseColor("#7BC9A6") : Color.parseColor("#BDB7AC"));
            }
            if (all) ok &= res[i].met;
            else ok |= res[i].met;
        }
        Button check = content.findViewWithTag("check");
        if (check == null) return;
        check.setEnabled(true);
        if (ok) {
            check.setText(isPenalty() ? "✓ Strafe beenden" : "✓ Freischalten");
            android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
            d.setColor(Color.parseColor("#3C8D6B"));
            d.setCornerRadius(Ui.dp(this, 10));
            check.setBackground(d);
            check.setOnClickListener(v -> unlock(amounts));
        } else {
            check.setText("Jetzt prüfen");
            check.setOnClickListener(v -> evaluate(true));
        }
    }

    private void unlock(double[] amounts) {
        BlockEngine e = BlockEngine.get(this);
        String msg;
        if (isPenalty()) {
            e.endActive(id, "freigekauft");
            msg = "Strafe beendet – gut gemacht!";
        } else if ("pause".equals(item.optString("mode"))) {
            int min = Math.max(1, item.optInt("reward", 10));
            e.grantMinutes(item, min);
            msg = min + " Minuten frei";
            Ui.toast(this, msg);
            finish(); // zurück in die App darunter
            return;
        } else {
            msg = e.grant(item, amounts);
        }
        showFree("✓ " + msg);
    }

    private void showFree(String msg) {
        content.removeAllViews();
        content.addView(t(msg, 26, Color.WHITE, true));
        Ui.space(content, 16);
        Intent li = pkg == null || pkg.startsWith(BlockEngine.WEB) || BlockEngine.SHORTS.equals(pkg) ? null
                : getPackageManager().getLaunchIntentForPackage(pkg);
        if (li != null) {
            Button open = Ui.button(this, Ui.appLabel(this, pkg) + " öffnen");
            open.setOnClickListener(v -> {
                startActivity(li);
                finish();
            });
            content.addView(open);
        }
        Button close = Ui.soft(this, "Schließen");
        close.setOnClickListener(v -> finish());
        content.addView(close);
    }

    // ------------------------------------------------------------ Atempause

    private void breathe(JSONObject c) {
        pauseRunning = true;
        content.removeAllViews();
        int sec = Math.max(5, c.optInt("sec", 30));
        TextView title = t("Einatmen …", 30, Color.WHITE, true);
        title.setGravity(Gravity.CENTER);
        content.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 120)));
        View circle = new View(this);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(Color.parseColor("#5E8A7D"));
        circle.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 160), Ui.dp(this, 160));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        content.addView(circle, lp);
        TextView left = t(sec + " Sek", 16, Color.parseColor("#BDB7AC"), false);
        left.setGravity(Gravity.CENTER);
        content.addView(left);
        EditText intent = Ui.edit(this, "", "Warum willst du " + (pkg == null ? "die App" : Ui.appLabel(this, pkg)) + " öffnen?", false);
        intent.setTextColor(Color.WHITE);
        intent.setHintTextColor(Color.parseColor("#77726A"));
        intent.setSingleLine(false);
        boolean needIntent = c.optBoolean("intent", true);
        if (needIntent) {
            Ui.space(content, 16);
            content.addView(intent);
        }
        Button done = Ui.button(this, "Weiter");
        done.setEnabled(false);
        done.setAlpha(0.4f);
        content.addView(done);
        Button cancel = Ui.soft(this, "Doch nicht – zum Startbildschirm");
        cancel.setOnClickListener(v -> {
            if (timer != null) timer.cancel();
            Store.get(this).log("pause_skip", "Atempause → doch nicht geöffnet: " + Ui.appLabel(this, pkg == null ? "" : pkg));
            goHome();
        });
        content.addView(cancel);

        timer = new CountDownTimer(sec * 1000L, 100) {
            @Override
            public void onTick(long ms) {
                long el = sec * 1000L - ms;
                double phase = (el % 8000) / 8000.0; // 4 s ein, 4 s aus
                boolean in = phase < 0.5;
                float s = (float) (in ? 0.6 + 0.4 * (phase * 2) : 1.0 - 0.4 * ((phase - 0.5) * 2));
                circle.setScaleX(s);
                circle.setScaleY(s);
                title.setText(in ? "Einatmen …" : "Ausatmen …");
                left.setText((ms / 1000 + 1) + " Sek");
            }

            @Override
            public void onFinish() {
                title.setText("Gut. Bewusste Entscheidung:");
                left.setText("");
                done.setEnabled(true);
                done.setAlpha(1f);
            }
        }.start();

        done.setOnClickListener(v -> {
            String why = intent.getText().toString().trim();
            if (needIntent && why.length() < 3) {
                Ui.toast(this, "Schreib kurz auf, warum.");
                return;
            }
            if (!why.isEmpty()) Store.get(this).log("intent", "Absicht (" + Ui.appLabel(this, pkg == null ? "" : pkg) + "): " + why);
            Cond.pauseDone.put(id, System.currentTimeMillis());
            pauseRunning = false;
            if ("pause".equals(item.optString("mode"))) {
                unlock(null);
            } else {
                render(false);
            }
        });
    }

    // ------------------------------------------------------------ Ausstiege

    private void renderExits(BlockEngine e, long now) {
        boolean strict = e.isStrictNow(item, key(), now);
        LinearLayout c = darkCard();
        if (!strict) {
            c.addView(t("Ausnahme", 16, Color.WHITE, true));
            c.addView(t("Nicht strikt – du kannst pausieren. Erst 10 Sekunden überlegen.", 13, Color.parseColor("#BDB7AC"), false));
            LinearLayout row = Ui.row(this);
            for (int min : new int[]{5, 15, 60}) {
                Button b = Ui.small(this, min + " Min Pause", Ui.CHIP);
                b.setOnClickListener(v -> delayed(b, 10, () -> {
                    e.pause(key(), min, item.optString("name"), false);
                    finishTo();
                }));
                row.addView(b);
            }
            c.addView(Ui.hscroll(this, row));
            content.addView(c);
            return;
        }
        c.addView(t("Strikter Modus", 16, Color.WHITE, true));
        boolean any = false;
        if (item.optBoolean("exitCharge", false)) {
            any = true;
            if (Cond.isCharging(this)) {
                Button b = Ui.small(this, "🔌 Lädt – strikten Modus beenden", Ui.ACCENT);
                b.setOnClickListener(v -> {
                    e.escape(key(), until(e, now), item.optString("name"), "Ladekabel");
                    render(false);
                });
                c.addView(b);
            } else {
                c.addView(t("🔌 Steck das Ladekabel ein, dann endet der strikte Modus.", 14, Color.parseColor("#E9E5DC"), false));
            }
        }
        if (item.optBoolean("exitPassword", false) && Store.get(this).hasPassword()) {
            any = true;
            Button b = Ui.small(this, "🔑 Passwort", Ui.CHIP);
            b.setOnClickListener(v -> Ui.askText(this, "Passwort", "", "", true, pw -> {
                if (Store.get(this).checkPassword(pw)) {
                    e.escape(key(), until(e, now), item.optString("name"), "Passwort");
                    render(false);
                } else {
                    Store.get(this).log("blocked", "Falsches Passwort eingegeben");
                    Ui.toast(this, "Falsches Passwort");
                }
            }));
            c.addView(b);
        }
        if (item.optBoolean("exitEmergency", true)) {
            any = true;
            int left = e.emergencyLeft();
            if (left > 0) {
                Button b = Ui.small(this, "🚨 Notfall (noch " + left + "× in 30 Tagen) – 3 Min warten", Ui.DANGER);
                b.setOnClickListener(v -> delayed(b, 180, () -> {
                    e.useEmergency();
                    e.pause(key(), 15, item.optString("name"), true);
                    finishTo();
                }));
                c.addView(b);
            } else {
                c.addView(t("🚨 Notfall-Freigaben für diesen Monat aufgebraucht.", 14, Color.parseColor("#BDB7AC"), false));
            }
        }
        if (!any) c.addView(t("Kein Ausstieg eingestellt. Halte durch – bis " + BlockEngine.time(until(e, now)) + ".", 14,
                Color.parseColor("#E9E5DC"), false));
        content.addView(c);
    }

    private long until(BlockEngine e, long now) {
        if (isPenalty()) return item.optLong("until");
        long end = BlockEngine.periodEnd(item, now);
        return end < 0 ? Store.addDays(Store.dayStart(now), 1) : end;
    }

    /** Knopf erst nach einer Wartezeit wirksam (Reibung gegen Impulse). */
    private void delayed(Button b, int seconds, Runnable action) {
        b.setEnabled(false);
        String label = b.getText().toString();
        new CountDownTimer(seconds * 1000L, 1000) {
            @Override
            public void onTick(long ms) {
                b.setText("noch " + (ms / 1000 + 1) + " s …");
            }

            @Override
            public void onFinish() {
                b.setText(label);
                b.setEnabled(true);
                action.run();
            }
        }.start();
    }

    private void finishTo() {
        Intent li = pkg == null || pkg.startsWith(BlockEngine.WEB) || BlockEngine.SHORTS.equals(pkg) ? null
                : getPackageManager().getLaunchIntentForPackage(pkg);
        if (li != null && !"pause".equals(item.optString("mode"))) startActivity(li);
        finish();
    }

    private void goHome() {
        startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }

    @Override
    public void onBackPressed() {
        goHome();
    }

    @Override
    protected void onDestroy() {
        if (timer != null) timer.cancel();
        h.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @SuppressWarnings("unused")
    private static String join(List<String> l) {
        return String.join(", ", l);
    }
}
