package de.paul.youtubescanner;

import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import org.json.JSONArray;
import org.json.JSONObject;

/** Kachel in den Schnelleinstellungen: ein Tipp startet 50 Minuten Fokus (strikt laut Einstellung). */
public class FocusTile extends TileService {

    private JSONObject running() {
        JSONArray a = Store.get(this).arr(Store.ACTIVE);
        long now = System.currentTimeMillis();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && o.optBoolean("focus") && o.optLong("until") > now) return o;
        }
        return null;
    }

    @Override
    public void onStartListening() {
        Tile t = getQsTile();
        if (t == null) return;
        JSONObject f = running();
        t.setState(f != null ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setLabel("Fokus");
        if (Build.VERSION.SDK_INT >= 29) t.setSubtitle(f != null ? "bis " + BlockEngine.time(f.optLong("until")) : "50 Min starten");
        t.updateTile();
    }

    @Override
    public void onClick() {
        if (running() == null) {
            BlockEngine.get(this).startFocus(50, Store.get(this).settings().getBoolean("focus_strict", true));
        }
        onStartListening();
    }
}
