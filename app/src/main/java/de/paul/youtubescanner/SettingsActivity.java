package de.paul.youtubescanner;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.location.Location;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** Einstellungen des Blockers: Schutz, Passwort, Geräte, Orte, Konten, Berechtigungen. */
public class SettingsActivity extends Activity {

    private LinearLayout content;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        sv.setFitsSystemWindows(true);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        content.setPadding(p, p, p, Ui.dp(this, 40));
        sv.addView(content);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        content.removeAllViews();
        Store st = Store.get(this);
        SharedPreferences s = st.settings();
        BlockEngine e = BlockEngine.get(this);
        boolean strict = e.strictActive();
        content.addView(Ui.text(this, "Einstellungen", 22, Ui.TEXT, true));
        if (strict) {
            content.addView(Ui.text(this, "🔒 Strikter Modus läuft – Schutz-Einstellungen sind bis dahin gesperrt.", 14, Ui.RED, false));
        }
        Ui.space(content, 8);

        // ---------------- Schutz
        LinearLayout c = Ui.card(this);
        c.addView(Ui.title(this, "🛡 Schutz im strikten Modus"));
        Switch prot = Ui.sw(this, "Deinstallieren, Bedienungshilfe-Aus und Beenden erzwingen abfangen", s.getBoolean("protect", true));
        prot.setEnabled(!strict);
        prot.setOnCheckedChangeListener((x, on) -> s.edit().putBoolean("protect", on).apply());
        c.addView(prot);
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        ComponentName admin = new ComponentName(this, AdminReceiver.class);
        boolean isAdmin = dpm != null && dpm.isAdminActive(admin);
        Button ad = Ui.button(this, isAdmin ? "✓ Geräteadministrator aktiv" : "Geräteadministrator aktivieren (Deinstallations-Schutz)",
                isAdmin ? Ui.ACCENT2 : Ui.ACCENT);
        ad.setOnClickListener(v -> {
            if (isAdmin) {
                if (strict) {
                    Ui.toast(this, "Im strikten Modus nicht möglich");
                    return;
                }
                dpm.removeActiveAdmin(admin);
                render();
                return;
            }
            Intent i = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                    .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                    .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            "Verhindert, dass du den Blocker in einem schwachen Moment einfach deinstallierst.");
            startActivity(i);
        });
        c.addView(ad);
        c.addView(Ui.muted(this, "Während des strikten Modus sind die Einstellungsseiten dieser App (App-Info, Bedienungshilfe, "
                + "Geräteadministrator) gesperrt. Ein Verstellen der Uhrzeit wird erkannt und zählt als „strikt gebrochen“."));
        content.addView(c);

        // ---------------- Passwort & Notfall
        c = Ui.card(this);
        c.addView(Ui.title(this, "🔑 Passwort & Notfall"));
        c.addView(Ui.muted(this, "Idee: Lass jemand anderen (z. B. Laura) das Passwort setzen – dann kennst du es selbst nicht."));
        Button pw = Ui.soft(this, st.hasPassword() ? "Passwort ändern" : "Passwort festlegen");
        pw.setOnClickListener(v -> {
            if (st.hasPassword() && strict) {
                Ui.toast(this, "Im strikten Modus nicht änderbar");
                return;
            }
            Runnable setNew = () -> Ui.askText(this, "Neues Passwort", "", "", true, n -> {
                if (n.length() < 4) {
                    Ui.toast(this, "Mindestens 4 Zeichen");
                    return;
                }
                st.setPassword(n);
                Ui.toast(this, "Passwort gespeichert");
                render();
            });
            if (st.hasPassword()) {
                Ui.askText(this, "Altes Passwort", "", "", true, old -> {
                    if (st.checkPassword(old)) setNew.run();
                    else Ui.toast(this, "Falsch");
                });
            } else setNew.run();
        });
        c.addView(pw);
        Button em = Ui.soft(this, "Notfall-Freigaben pro 30 Tage: " + s.getInt("emergency_per_month", 3) + " ✎");
        em.setOnClickListener(v -> {
            if (strict) {
                Ui.toast(this, "Im strikten Modus nicht änderbar");
                return;
            }
            Ui.askNumber(this, "Notfall-Freigaben pro 30 Tage", s.getInt("emergency_per_month", 3),
                    d -> {
                        s.edit().putInt("emergency_per_month", (int) Math.max(0, Math.round(d))).apply();
                        render();
                    });
        });
        c.addView(em);
        c.addView(Ui.muted(this, "Noch " + e.emergencyLeft() + " verfügbar. Jede Freigabe: 3 Min warten, dann 15 Min frei – und sie zählt als „strikt gebrochen“."));
        content.addView(c);

        // ---------------- Fokus
        c = Ui.card(this);
        c.addView(Ui.title(this, "🎯 Fokus-Sitzung"));
        JSONArray ft;
        try {
            ft = new JSONArray(s.getString("focus_targets", "[]"));
        } catch (Exception ex) {
            ft = new JSONArray();
        }
        if (ft.length() == 0) ft = Templates.distractions(this);
        c.addView(Ui.text(this, "Gesperrt wird: " + Ui.targetsText(this, ft, false), 14, Ui.TEXT, false));
        final JSONArray fft = ft;
        Button fb = Ui.soft(this, "Ablenkungs-Apps wählen");
        fb.setOnClickListener(v -> Ui.pickTargets(this, fft, true, sel -> {
            s.edit().putString("focus_targets", sel.toString()).apply();
            render();
        }));
        c.addView(fb);
        Switch fc = Ui.sw(this, "Fokus endet beim Einstecken des Ladekabels", s.getBoolean("focus_exit_charge", false));
        fc.setOnCheckedChangeListener((x, on) -> s.edit().putBoolean("focus_exit_charge", on).apply());
        c.addView(fc);
        content.addView(c);

        // ---------------- Geräte
        c = Ui.card(this);
        c.addView(Ui.title(this, "📡 Geräte"));
        String hr = s.getString("hr_name", "");
        Button hb = Ui.soft(this, hr.isEmpty() ? "Pulsgurt / Smart-Bike koppeln" : "Puls/Bike: " + hr + " (ändern)");
        hb.setOnClickListener(v -> startActivity(new Intent(this, DevicesActivity.class)));
        c.addView(hb);
        Switch scale = Ui.sw(this, "Xiaomi-Waage im Hintergrund erkennen (ohne App zu öffnen)", s.getBoolean("scale_bg", false));
        scale.setOnCheckedChangeListener((x, on) -> {
            if (on && !Ble.hasPermission(this)) {
                Ble.request(this);
                x.setChecked(false);
                return;
            }
            boolean ok = Ble.setBackgroundScale(this, on);
            s.edit().putBoolean("scale_bg", on && ok).apply();
            if (on && !ok) {
                Ui.toast(this, "Ging nicht – ist Bluetooth an?");
                x.setChecked(false);
            }
        });
        c.addView(scale);
        Button test = Ui.soft(this, "Waage testen / jetzt wiegen");
        test.setOnClickListener(v -> startActivity(new Intent(this, WeighActivity.class).putExtra("manual", true)));
        c.addView(test);
        c.addView(Ui.muted(this, "Unterstützt: Mi Smart Scale 2 und Mi Body Composition Scale 2 (senden das Gewicht offen). "
                + "Andere Waagen: Gewicht von Hand eintragen."));
        content.addView(c);

        // ---------------- Orte
        c = Ui.card(this);
        c.addView(Ui.title(this, "📍 Orte"));
        JSONArray places = st.arr(Store.PLACES);
        for (int i = 0; i < places.length(); i++) {
            JSONObject pl = places.optJSONObject(i);
            LinearLayout r = Ui.row(this);
            r.addView(Ui.text(this, pl.optString("name") + "  ·  " + pl.optInt("r", 150) + " m  ·  heute "
                    + Cond.fmt(Places.minutesToday(this, pl.optString("id"))) + " Min", 15, Ui.TEXT, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button x = Ui.small(this, "✕", Ui.CHIP);
            x.setOnClickListener(v -> {
                st.remove(Store.PLACES, pl.optString("id"));
                render();
            });
            r.addView(x);
            c.addView(r);
        }
        Button add = Ui.soft(this, "+ Ort hier, wo ich gerade bin");
        add.setOnClickListener(v -> addPlaceHere());
        c.addView(add);
        Button bgLoc = Ui.soft(this, "Ortung auch im Hintergrund erlauben (für „heute X Min dort“)");
        bgLoc.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= 29) requestPermissions(new String[]{"android.permission.ACCESS_BACKGROUND_LOCATION"}, 33);
        });
        if (Build.VERSION.SDK_INT >= 29 && checkSelfPermission("android.permission.ACCESS_BACKGROUND_LOCATION")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) c.addView(bgLoc);
        content.addView(c);

        // ---------------- Konten
        c = Ui.card(this);
        c.addView(Ui.title(this, "🔗 Todoist & Toggl"));
        c.addView(Ui.muted(this, "Todoist: Einstellungen → Integrationen → Entwickler → API-Token.\n"
                + "Toggl Track: Profil → API Token. Die Tokens bleiben nur auf diesem Handy."));
        tokenButton(c, "todoist_token", "Todoist-Token", true);
        tokenButton(c, "toggl_token", "Toggl-Token", false);
        content.addView(c);

        // ---------------- Berechtigungen
        c = Ui.card(this);
        c.addView(Ui.title(this, "✅ Berechtigungen"));
        perm(c, "Schrittzähler", Steps.hasPermission(this), () -> {
            if (Build.VERSION.SDK_INT >= 29) requestPermissions(new String[]{"android.permission.ACTIVITY_RECOGNITION"}, 34);
        });
        perm(c, "Bluetooth (Puls, Fahrrad, Waage)", Ble.hasPermission(this), () -> Ble.request(this));
        perm(c, "Standort (Orte)", Places.hasPermission(this), () -> requestPermissions(new String[]{
                android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION}, 35));
        if (Build.VERSION.SDK_INT >= 33) {
            perm(c, "Benachrichtigungen (Strafen, Fahrrad)", checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    == android.content.pm.PackageManager.PERMISSION_GRANTED,
                    () -> requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 36));
        }
        String brand = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(Locale.ROOT);
        if (brand.contains("xiaomi") || brand.contains("redmi") || brand.contains("poco")) {
            Button pop = Ui.soft(this, "Xiaomi: „Pop-up-Fenster im Hintergrund“ erlauben");
            pop.setOnClickListener(v -> {
                try {
                    Intent i = new Intent("miui.intent.action.APP_PERM_EDITOR");
                    i.setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity");
                    i.putExtra("extra_pkgname", getPackageName());
                    startActivity(i);
                } catch (Exception ex) {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(Uri.parse("package:" + getPackageName())));
                }
            });
            c.addView(pop);
            c.addView(Ui.muted(this, "Damit der Sperrbildschirm sofort erscheint. Ohne diese Erlaubnis zeigt der Blocker eine dunkle Einblendung."));
        }
        content.addView(c);
    }

    private void perm(LinearLayout c, String label, boolean ok, Runnable ask) {
        Button b = Ui.soft(this, (ok ? "✓ " : "○ ") + label + (ok ? "" : " – erlauben"));
        b.setEnabled(!ok);
        b.setOnClickListener(v -> ask.run());
        c.addView(b);
    }

    private void tokenButton(LinearLayout c, String key, String label, boolean todoist) {
        SharedPreferences s = Store.get(this).settings();
        boolean has = !s.getString(key, "").isEmpty();
        Button b = Ui.soft(this, (has ? "✓ " : "") + label + (has ? " (ändern)" : " eintragen"));
        b.setOnClickListener(v -> Ui.askText(this, label, s.getString(key, ""), "Token", false, t -> {
            s.edit().putString(key, t.trim()).apply();
            render();
            new Thread(() -> {
                String res = Integrations.test(this, todoist);
                runOnUiThread(() -> Ui.toast(this, res));
            }).start();
        }));
        c.addView(b);
    }

    private void addPlaceHere() {
        if (!Places.hasPermission(this)) {
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,
                    android.Manifest.permission.ACCESS_COARSE_LOCATION}, 35);
            return;
        }
        Ui.toast(this, "Suche Standort …");
        new Thread(() -> {
            Location loc = Places.current(this, 15000);
            runOnUiThread(() -> {
                if (loc == null) {
                    Ui.toast(this, "Kein Standort – ist die Ortung an?");
                    return;
                }
                Ui.askText(this, String.format(Locale.GERMANY, "Name für diesen Ort (±%.0f m)", loc.getAccuracy()), "", "z. B. Gym",
                        false, name -> {
                            if (name.trim().isEmpty()) return;
                            Ui.askNumber(this, "Umkreis in Metern", 150, r -> {
                                try {
                                    JSONObject pl = new JSONObject().put("id", Store.newId()).put("name", name.trim())
                                            .put("lat", loc.getLatitude()).put("lon", loc.getLongitude())
                                            .put("r", Math.max(50, Math.round(r)));
                                    Store.get(this).upsert(Store.PLACES, pl);
                                    Places.record(this, loc);
                                    render();
                                } catch (Exception ignored) {
                                }
                            });
                        });
            });
        }).start();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        render();
    }

    @SuppressWarnings("unused")
    private void confirm(String q, Runnable r) {
        new AlertDialog.Builder(this).setMessage(q).setPositiveButton("OK", (d, w) -> r.run()).setNegativeButton("Abbrechen", null).show();
    }
}
