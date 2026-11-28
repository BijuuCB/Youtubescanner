package de.paul.youtubescanner;

import android.app.admin.DeviceAdminReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Geräteadministrator: Solange aktiv, lässt sich die App nicht einfach
 * deinstallieren. Das Deaktivieren in den Einstellungen wird im strikten
 * Modus vom Blocker abgefangen.
 */
public class AdminReceiver extends DeviceAdminReceiver {
    @Override
    public CharSequence onDisableRequested(Context context, Intent intent) {
        return "Damit kann der Blocker wieder deinstalliert werden.";
    }

    @Override
    public void onDisabled(Context context, Intent intent) {
        Store.get(context).log(BlockEngine.get(context).strictActive() ? "escape" : "info", "Geräteadministrator deaktiviert");
    }
}
