package de.paul.youtubescanner;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Gemeinsame Bausteine für die (bewusst ohne Bibliotheken gebaute) Oberfläche. */
public final class Ui {

    public static final int BG = Color.parseColor("#F5F3EE");
    public static final int CARD = Color.WHITE;
    public static final int TEXT = Color.parseColor("#1D1B18");
    public static final int MUTED = Color.parseColor("#77726A");
    public static final int RED = Color.parseColor("#E0352B");
    public static final int DANGER = Color.parseColor("#B23A30");
    public static final int ACCENT = Color.parseColor("#2F5D50");
    public static final int ACCENT2 = Color.parseColor("#5E8A7D");
    public static final int GOLD = Color.parseColor("#B07D1A");
    public static final int CHIP = Color.parseColor("#E9E5DC");

    private Ui() {
    }

    public static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        GradientDrawable d = new GradientDrawable();
        d.setColor(CARD);
        d.setCornerRadius(dp(c, 14));
        l.setBackground(d);
        l.setElevation(dp(c, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 12);
        l.setLayoutParams(lp);
        return l;
    }

    public static TextView text(Context c, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(c, 2), 0, dp(c, 2));
        return t;
    }

    public static TextView title(Context c, String s) {
        return text(c, s, 17, TEXT, true);
    }

    public static TextView muted(Context c, String s) {
        return text(c, s, 13, MUTED, false);
    }

    public static Button button(Context c, String s, int color) {
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, 10));
        b.setBackground(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 46));
        lp.topMargin = dp(c, 8);
        b.setLayoutParams(lp);
        return b;
    }

    public static Button button(Context c, String s) {
        return button(c, s, ACCENT);
    }

    /** Heller Knopf mit dunkler Schrift. */
    public static Button soft(Context c, String s) {
        Button b = button(c, s, CHIP);
        b.setTextColor(TEXT);
        return b;
    }

    public static Button small(Context c, String s, int color) {
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setTextColor(color == CHIP ? TEXT : Color.WHITE);
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, 18));
        b.setBackground(d);
        b.setPadding(dp(c, 12), 0, dp(c, 12), 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(c, 36));
        lp.rightMargin = dp(c, 6);
        lp.topMargin = dp(c, 6);
        b.setLayoutParams(lp);
        return b;
    }

    /** Waagerechte Reihe, die umbricht wäre schöner – hier eine scrollbare Reihe kleiner Knöpfe. */
    public static LinearLayout row(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    public static View hscroll(Context c, LinearLayout content) {
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(content);
        return hs;
    }

    public static Switch sw(Context c, String label, boolean on) {
        Switch s = new Switch(c);
        s.setText(label);
        s.setTextSize(15);
        s.setTextColor(TEXT);
        s.setChecked(on);
        s.setPadding(0, dp(c, 8), 0, dp(c, 8));
        return s;
    }

    public static EditText edit(Context c, String value, String hint, boolean number) {
        EditText e = new EditText(c);
        e.setText(value);
        e.setHint(hint);
        e.setTextSize(15);
        e.setTextColor(TEXT);
        e.setSingleLine(true);
        if (number) e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        return e;
    }

    public static void space(LinearLayout parent, int dpH) {
        View v = new View(parent.getContext());
        parent.addView(v, new LinearLayout.LayoutParams(1, dp(parent.getContext(), dpH)));
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(Color.parseColor("#ECE8E0"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.topMargin = dp(c, 8);
        lp.bottomMargin = dp(c, 8);
        v.setLayoutParams(lp);
        return v;
    }

    /** Fortschrittsbalken 0..1 */
    public static View bar(Context c, double frac, int color) {
        LinearLayout row = new LinearLayout(c);
        row.setWeightSum(1000);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CHIP);
        bg.setCornerRadius(dp(c, 4));
        row.setBackground(bg);
        View fill = new View(c);
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, 4));
        fill.setBackground(d);
        int w = (int) Math.max(0, Math.min(1000, Math.round(frac * 1000)));
        row.addView(fill, new LinearLayout.LayoutParams(0, dp(c, 8), Math.max(w, 1)));
        View rest = new View(c);
        row.addView(rest, new LinearLayout.LayoutParams(0, dp(c, 8), Math.max(1000 - w, 0)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 8));
        lp.topMargin = dp(c, 4);
        lp.bottomMargin = dp(c, 4);
        row.setLayoutParams(lp);
        return row;
    }

    public static void toast(Context c, String s) {
        android.widget.Toast.makeText(c, s, android.widget.Toast.LENGTH_LONG).show();
    }

    // ---------------------------------------------------------------- Texte

    public static String appLabel(Context ctx, String pkg) {
        if (BlockEngine.SHORTS.equals(pkg)) return "YouTube Shorts";
        if (pkg.startsWith(BlockEngine.WEB)) return "🌐 " + pkg.substring(BlockEngine.WEB.length());
        try {
            PackageManager pm = ctx.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    public static String targetsText(Context ctx, JSONArray t, boolean invert) {
        if (t == null) t = new JSONArray();
        if (invert) {
            if (t.length() == 0) return "alle Apps";
            return "alle Apps außer " + list(ctx, t, 3);
        }
        if (t.length() == 0) return "(keine Apps gewählt)";
        return list(ctx, t, 4);
    }

    private static String list(Context ctx, JSONArray t, int max) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(max, t.length()); i++) {
            if (i > 0) sb.append(", ");
            sb.append(appLabel(ctx, t.optString(i)));
        }
        if (t.length() > max) sb.append(" +").append(t.length() - max);
        return sb.toString();
    }

    // ---------------------------------------------------------------- Dialoge

    public interface Done<T> {
        void done(T value);
    }

    public static void askNumber(Activity a, String title, double value, Done<Double> cb) {
        EditText e = edit(a, Cond.fmt(value), "", true);
        e.setSelectAllOnFocus(true);
        LinearLayout box = new LinearLayout(a);
        box.setPadding(dp(a, 20), dp(a, 8), dp(a, 20), 0);
        box.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(a).setTitle(title).setView(box)
                .setPositiveButton("OK", (d, w) -> {
                    try {
                        cb.done(Double.parseDouble(e.getText().toString().replace(',', '.').trim()));
                    } catch (Exception ignored) {
                    }
                })
                .setNegativeButton("Abbrechen", null).show();
        e.requestFocus();
    }

    public static void askText(Activity a, String title, String value, String hint, boolean password, Done<String> cb) {
        EditText e = edit(a, value, hint, false);
        if (password) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout box = new LinearLayout(a);
        box.setPadding(dp(a, 20), dp(a, 8), dp(a, 20), 0);
        box.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(a).setTitle(title).setView(box)
                .setPositiveButton("OK", (d, w) -> cb.done(e.getText().toString()))
                .setNegativeButton("Abbrechen", null).show();
    }

    public static void askTime(Activity a, int minutes, Done<Integer> cb) {
        new TimePickerDialog(a, (v, hh, mm) -> cb.done(hh * 60 + mm), minutes / 60, minutes % 60, true).show();
    }

    public static void askDays(Activity a, int days, Done<Integer> cb) {
        String[] n = {"Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag", "Sonntag"};
        boolean[] on = new boolean[7];
        for (int i = 0; i < 7; i++) on[i] = (days & (1 << i)) != 0;
        new AlertDialog.Builder(a).setTitle("Wochentage")
                .setMultiChoiceItems(n, on, (d, i, c) -> on[i] = c)
                .setPositiveButton("OK", (d, w) -> {
                    int v = 0;
                    for (int i = 0; i < 7; i++) if (on[i]) v |= 1 << i;
                    cb.done(v);
                })
                .setNeutralButton("Mo–Fr", (d, w) -> cb.done(31))
                .setNegativeButton("Täglich", (d, w) -> cb.done(127)).show();
    }

    public static void choose(Activity a, String title, String[] items, Done<Integer> cb) {
        new AlertDialog.Builder(a).setTitle(title).setItems(items, (d, w) -> cb.done(w)).show();
    }

    /** Installierte Apps mit Startsymbol, nach Name sortiert: {pkg, label}. */
    public static List<String[]> launcherApps(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        List<String[]> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            String p = ri.activityInfo.packageName;
            if (p.equals(ctx.getPackageName()) || !seen.add(p)) continue;
            out.add(new String[]{p, ri.loadLabel(pm).toString()});
        }
        Collections.sort(out, (x, y) -> x[1].compareToIgnoreCase(y[1]));
        return out;
    }

    /** Mehrfachauswahl von Apps (+ YouTube Shorts + Webseiten). */
    public static void pickTargets(Activity a, JSONArray current, boolean allowSpecial, Done<JSONArray> cb) {
        Set<String> sel = new HashSet<>();
        for (int i = 0; i < current.length(); i++) sel.add(current.optString(i));
        List<String[]> apps = launcherApps(a);

        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(a, 16), dp(a, 8), dp(a, 16), 0);
        EditText search = edit(a, "", "Suchen …", false);
        root.addView(search);
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(a);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 380)));

        List<CheckBox> boxes = new ArrayList<>();
        if (allowSpecial) {
            CheckBox shorts = new CheckBox(a);
            shorts.setText("▶ YouTube Shorts (nur der Shorts-Bereich)");
            shorts.setTag(BlockEngine.SHORTS);
            shorts.setChecked(sel.contains(BlockEngine.SHORTS));
            boxes.add(shorts);
            list.addView(shorts);
            for (String s : sel) {
                if (!s.startsWith(BlockEngine.WEB)) continue;
                CheckBox w = new CheckBox(a);
                w.setText("🌐 " + s.substring(BlockEngine.WEB.length()));
                w.setTag(s);
                w.setChecked(true);
                boxes.add(w);
                list.addView(w);
            }
        }
        // ausgewählte zuerst
        List<String[]> sorted = new ArrayList<>();
        for (String[] ap : apps) if (sel.contains(ap[0])) sorted.add(ap);
        for (String[] ap : apps) if (!sel.contains(ap[0])) sorted.add(ap);
        for (String[] ap : sorted) {
            CheckBox cb2 = new CheckBox(a);
            cb2.setText(ap[1]);
            cb2.setTag(ap[0]);
            cb2.setChecked(sel.contains(ap[0]));
            cb2.setTextSize(15);
            boxes.add(cb2);
            list.addView(cb2);
        }
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int af) {
            }

            public void onTextChanged(CharSequence s, int st, int b, int c) {
                String q = s.toString().toLowerCase(Locale.GERMANY);
                for (CheckBox b2 : boxes) {
                    b2.setVisibility(b2.getText().toString().toLowerCase(Locale.GERMANY).contains(q) ? View.VISIBLE : View.GONE);
                }
            }

            public void afterTextChanged(Editable s) {
            }
        });

        AlertDialog.Builder b = new AlertDialog.Builder(a).setTitle("Apps auswählen").setView(root)
                .setPositiveButton("Übernehmen", (d, w) -> {
                    JSONArray out = new JSONArray();
                    for (CheckBox x : boxes) if (x.isChecked()) out.put((String) x.getTag());
                    cb.done(out);
                })
                .setNegativeButton("Abbrechen", null);
        if (allowSpecial) {
            b.setNeutralButton("+ Webseite", (d, w) -> askText(a, "Webseite sperren (z. B. reddit.com)", "", "domain.de", false, dom -> {
                String x = dom.trim().toLowerCase(Locale.ROOT).replace("https://", "").replace("http://", "").replace("www.", "");
                if (x.contains("/")) x = x.substring(0, x.indexOf('/'));
                JSONArray out = new JSONArray();
                for (CheckBox c2 : boxes) if (c2.isChecked()) out.put((String) c2.getTag());
                if (!x.isEmpty()) out.put(BlockEngine.WEB + x);
                cb.done(out);
            }));
        }
        b.show();
    }

    /** Eine einzelne App auswählen: {pkg, label}. */
    public static void pickApp(Activity a, Done<String[]> cb) {
        List<String[]> apps = launcherApps(a);
        String[] labels = new String[apps.size()];
        for (int i = 0; i < apps.size(); i++) labels[i] = apps.get(i)[1];
        new AlertDialog.Builder(a).setTitle("App wählen").setItems(labels, (d, w) -> cb.done(apps.get(w))).show();
    }
}
