package de.paul.youtubescanner;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Der eigentliche Blocker im Bedienungshilfe-Dienst:
 * - erkennt jede neu geöffnete App und fragt die BlockEngine,
 * - sperrt YouTube Shorts (zurück-Geste) und Webseiten in Chrome,
 * - schützt im strikten Modus die eigene App in den Einstellungen (Deinstallieren,
 *   Bedienungshilfe aus, Beenden erzwingen),
 * - beendet den strikten Modus beim Einstecken des Ladekabels (falls eingestellt),
 * - zählt Bildschirm-aus-Zeiten, Schritte und Aufenthaltsorte und wertet Strafen aus.
 */
public class BlockerGuard {

    private static final String[] GUARDED = {
            "com.android.settings", "com.miui.securitycenter", "com.google.android.packageinstaller",
            "com.android.packageinstaller", "com.miui.packageinstaller", "com.android.vending",
    };
    private static final String[] UNINSTALL_WORDS = {"deinstall", "uninstall", "entfernen", "beenden erzwingen",
            "force stop", "stopp erzwingen", "deaktivieren", "turn off", "ausschalten"};

    private final AccessibilityService svc;
    private final BlockEngine engine;
    private final Store st;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Steps steps;
    private final String appLabel;
    private final String a11yLabel;
    private final Map<String, Long> lastBlockLog = new HashMap<>();

    private View overlay;
    private long lastWebCheck = 0, lastGuardCheck = 0, lastShortsBlock = 0;
    private long lastPenaltyEval = 0, lastLocation = 0;
    private long screenOffAt = 0;
    private long wallAnchor, elapsedAnchor;
    private BroadcastReceiver receiver;

    public BlockerGuard(AccessibilityService svc) {
        this.svc = svc;
        this.engine = BlockEngine.get(svc);
        this.st = Store.get(svc);
        this.steps = new Steps(svc);
        this.appLabel = svc.getApplicationInfo().loadLabel(svc.getPackageManager()).toString();
        this.a11yLabel = svc.getString(R.string.a11y_label);
        wallAnchor = System.currentTimeMillis();
        elapsedAnchor = SystemClock.elapsedRealtime();
    }

    public void start() {
        steps.start();
        receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                String a = i.getAction();
                if (a == null) return;
                switch (a) {
                    case Intent.ACTION_POWER_CONNECTED: {
                        int n = engine.onCharging();
                        if (n > 0) {
                            toast("🔌 Ladekabel: strikter Modus ist jetzt aus (" + n + ")");
                            Penalties.notify(svc, "Strikter Modus aus", "Ladekabel eingesteckt – Sperren lassen sich jetzt pausieren oder ändern.");
                        }
                        break;
                    }
                    case Intent.ACTION_SCREEN_OFF:
                        screenOffAt = System.currentTimeMillis();
                        engine.fgPkg = "";
                        break;
                    case Intent.ACTION_SCREEN_ON:
                    case Intent.ACTION_USER_PRESENT:
                        recordScreenOff();
                        break;
                    case Intent.ACTION_TIME_CHANGED: {
                        long expected = wallAnchor + (SystemClock.elapsedRealtime() - elapsedAnchor);
                        long jump = System.currentTimeMillis() - expected;
                        if (Math.abs(jump) > 3 * 60_000L && engine.strictActive()) {
                            st.log("escape", "Uhrzeit um " + (jump / 60000) + " Min verstellt, während der strikte Modus lief");
                            Penalties.notify(svc, "Uhr verstellt", "Das zählt als „strikten Modus gebrochen“.");
                        }
                        wallAnchor = System.currentTimeMillis();
                        elapsedAnchor = SystemClock.elapsedRealtime();
                        break;
                    }
                }
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        svc.registerReceiver(receiver, f);
        h.postDelayed(ticker, 5000);
    }

    public void stop() {
        steps.stop();
        h.removeCallbacksAndMessages(null);
        removeOverlay();
        if (receiver != null) {
            try {
                svc.unregisterReceiver(receiver);
            } catch (Exception ignored) {
            }
        }
    }

    private void recordScreenOff() {
        long s = screenOffAt;
        screenOffAt = 0;
        long e = System.currentTimeMillis();
        if (s <= 0 || e - s < 60_000) return;
        try {
            JSONArray a = st.arr(Store.SCREEN_OFF);
            JSONArray keep = new JSONArray();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && o.optLong("e") > e - 3 * 86400_000L) keep.put(o);
            }
            keep.put(new JSONObject().put("s", s).put("e", e));
            st.put(Store.SCREEN_OFF, keep);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------ Ereignisse

    public void onEvent(AccessibilityEvent e, String pkg) {
        int type = e.getEventType();
        long now = System.currentTimeMillis();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (ignorable(pkg)) return;
            boolean opening = !pkg.equals(engine.fgPkg);
            if (opening) {
                engine.fgPkg = pkg;
                engine.fgSince = now;
                if (!pkg.equals(svc.getPackageName())) removeOverlay();
            }
            BlockEngine.Result r = engine.check(pkg, opening);
            if (r != null) block(r, pkg);
            else if (opening) engine.countOpen(pkg);
        }
        // Strikter Schutz in den Einstellungen
        boolean launcher = pkg.contains("launcher") || pkg.equals("com.miui.home");
        if (isGuarded(pkg) && now - lastGuardCheck > 700
                && (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || (!launcher && type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED))) {
            lastGuardCheck = now;
            if (st.settings().getBoolean("protect", true) && engine.strictActive()) guard(pkg);
        }
        // Webseiten in Chrome
        if (ContentWatcher.CHROME.equals(pkg) && now - lastWebCheck > 1500 && hasWebRules()) {
            lastWebCheck = now;
            checkChrome();
        }
    }

    private boolean ignorable(String pkg) {
        return pkg.equals("com.android.systemui") || pkg.contains("inputmethod") || pkg.contains("keyboard")
                || pkg.equals("android");
    }

    private boolean isGuarded(String pkg) {
        for (String g : GUARDED) if (g.equals(pkg)) return true;
        return pkg.contains("launcher") || pkg.equals("com.miui.home");
    }

    /** Vom Shorts-Erkenner aufgerufen, solange Shorts sichtbar sind. */
    public void onShortsVisible() {
        BlockEngine.Result r = engine.check(BlockEngine.SHORTS, false);
        if (r == null) return;
        long now = System.currentTimeMillis();
        if (now - lastShortsBlock < 900) return;
        lastShortsBlock = now;
        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
        logBlocked("YouTube Shorts", r);
        toast("▶ Shorts gesperrt – " + r.reason);
    }

    private boolean hasWebRules() {
        String all = st.arr(Store.RULES).toString() + st.arr(Store.ACTIVE).toString();
        return all.contains("\"" + BlockEngine.WEB) || all.contains("\\\"web:") || all.contains("web:");
    }

    private void checkChrome() {
        AccessibilityNodeInfo root = svc.getRootInActiveWindow();
        if (root == null) return;
        List<AccessibilityNodeInfo> bars = root.findAccessibilityNodeInfosByViewId(ContentWatcher.CHROME + ":id/url_bar");
        if (bars == null || bars.isEmpty() || bars.get(0).getText() == null) return;
        if (bars.get(0).isFocused()) return; // tippt gerade
        String url = bars.get(0).getText().toString().trim();
        String host = url;
        try {
            Uri u = Uri.parse(url.contains("://") ? url : "https://" + url);
            if (u.getHost() != null) host = u.getHost();
        } catch (Exception ignored) {
        }
        BlockEngine.Result r = engine.check(BlockEngine.WEB + host, false);
        if (r == null) return;
        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
        logBlocked(host, r);
        toast("🌐 " + host + " gesperrt – " + r.reason);
    }

    // ------------------------------------------------------------ Sperren

    private long lastBlockAt = 0;
    private String lastBlockPkg = "";

    private void block(BlockEngine.Result r, String pkg) {
        long now = System.currentTimeMillis();
        if (pkg.equals(lastBlockPkg) && now - lastBlockAt < 2000) return;
        lastBlockPkg = pkg;
        lastBlockAt = now;
        String label = new UsageReader(svc).label(pkg);
        logBlocked(label, r);
        boolean gate = "pause".equals(r.mode);
        if (!gate) svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
        Intent i = BlockActivity.intent(svc, r, pkg);
        h.postDelayed(() -> {
            try {
                svc.startActivity(i);
            } catch (Exception ignored) {
            }
        }, gate ? 0 : 250);
        // Falls Android das Öffnen aus dem Hintergrund verhindert (z. B. Xiaomi), ein Overlay zeigen.
        h.postDelayed(() -> {
            if (!svc.getPackageName().equals(engine.fgPkg)) {
                if (gate) svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
                showOverlay(label, r, i);
            }
        }, 1500);
    }

    private void logBlocked(String what, BlockEngine.Result r) {
        long now = System.currentTimeMillis();
        Long last = lastBlockLog.get(what);
        if (last != null && now - last < 60_000) return;
        lastBlockLog.put(what, now);
        st.log("blocked", what + " gesperrt (" + r.name + ")");
    }

    private void guard(String pkg) {
        AccessibilityNodeInfo root = svc.getRootInActiveWindow();
        if (root == null) return;
        String text = collectText(root).toLowerCase(Locale.GERMANY);
        boolean mentionsUs = text.contains(appLabel.toLowerCase(Locale.GERMANY)) || text.contains(a11yLabel.toLowerCase(Locale.GERMANY));
        if (!mentionsUs) return;
        boolean launcher = pkg.contains("launcher") || pkg.equals("com.miui.home");
        if (launcher) {
            boolean danger = false;
            for (String w : UNINSTALL_WORDS) if (text.contains(w)) danger = true;
            if (!danger) return;
        }
        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
        h.postDelayed(() -> svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME), 150);
        st.log("blocked", "Einstellungen der App geschützt (strikter Modus)");
        toast("🔒 Strikter Modus: diese Einstellung ist gerade geschützt");
    }

    private static String collectText(AccessibilityNodeInfo root) {
        StringBuilder sb = new StringBuilder();
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        int n = 0;
        while (!q.isEmpty() && n < 500) {
            AccessibilityNodeInfo x = q.poll();
            n++;
            if (x == null) continue;
            if (x.getText() != null) sb.append(x.getText()).append(' ');
            if (x.getContentDescription() != null) sb.append(x.getContentDescription()).append(' ');
            for (int i = 0; i < x.getChildCount(); i++) {
                AccessibilityNodeInfo c = x.getChild(i);
                if (c != null) q.add(c);
            }
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ Takt

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            long now = System.currentTimeMillis();
            try {
                engine.refreshUsageIfStale();
                steps.startIfNeeded();
                String fg = engine.fgPkg;
                if (!fg.isEmpty() && !fg.equals(svc.getPackageName())) {
                    BlockEngine.Result r = engine.check(fg, false);
                    if (r != null) block(r, fg);
                }
                if (now - lastPenaltyEval > 3 * 60_000L) {
                    lastPenaltyEval = now;
                    engine.runBg(() -> {
                        engine.cleanup();
                        Penalties.evaluateDue(svc);
                    });
                }
                if (now - lastLocation > 10 * 60_000L && st.arr(Store.PLACES).length() > 0) {
                    lastLocation = now;
                    Places.record(svc, Places.current(svc, 0));
                }
            } catch (Exception ignored) {
            }
            h.postDelayed(this, 10_000);
        }
    };

    // ------------------------------------------------------------ Anzeige

    private void toast(String s) {
        h.post(() -> Toast.makeText(svc, s, Toast.LENGTH_LONG).show());
    }

    private void removeOverlay() {
        if (overlay == null) return;
        try {
            ((WindowManager) svc.getSystemService(Context.WINDOW_SERVICE)).removeView(overlay);
        } catch (Exception ignored) {
        }
        overlay = null;
    }

    private void showOverlay(String label, BlockEngine.Result r, Intent open) {
        removeOverlay();
        WindowManager wm = (WindowManager) svc.getSystemService(Context.WINDOW_SERVICE);
        float d = svc.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(svc);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(Color.parseColor("#F21D1B18"));
        int p = (int) (28 * d);
        box.setPadding(p, p, p, p);

        TextView t = new TextView(svc);
        t.setText("🔒 " + label);
        t.setTextColor(Color.WHITE);
        t.setTextSize(26);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        TextView s = new TextView(svc);
        s.setText(r.name + "\n" + r.reason);
        s.setTextColor(Color.parseColor("#DDDDDD"));
        s.setTextSize(16);
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, (int) (10 * d), 0, (int) (24 * d));
        box.addView(s);

        Button unlock = new Button(svc);
        unlock.setText("pause".equals(r.mode) ? "Atempause starten" : "Freischalten …");
        unlock.setAllCaps(false);
        unlock.setTextColor(Color.WHITE);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor("#2F5D50"));
        g.setCornerRadius(12 * d);
        unlock.setBackground(g);
        unlock.setOnClickListener(v -> {
            removeOverlay();
            try {
                svc.startActivity(open);
            } catch (Exception ignored) {
            }
        });
        box.addView(unlock, new LinearLayout.LayoutParams((int) (260 * d), (int) (50 * d)));
        Button ok = new Button(svc);
        ok.setText("OK");
        ok.setAllCaps(false);
        ok.setTextColor(Color.WHITE);
        ok.setBackgroundColor(Color.TRANSPARENT);
        ok.setOnClickListener(v -> removeOverlay());
        box.addView(ok, new LinearLayout.LayoutParams((int) (260 * d), (int) (50 * d)));

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        try {
            wm.addView(box, lp);
            overlay = box;
            h.postDelayed(this::removeOverlay, 20_000);
        } catch (Exception ignored) {
        }
    }
}
