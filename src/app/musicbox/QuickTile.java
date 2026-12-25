package app.musicbox;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** The button in the phone's quick settings panel that turns the app on and off. */
public class QuickTile extends TileService {
    static ComponentName component(Context c) { return new ComponentName(c, QuickTile.class); }

    @Override public void onTileAdded() { Prefs.set(this, Prefs.TILE_ADDED, true); }

    @Override public void onTileRemoved() { Prefs.set(this, Prefs.TILE_ADDED, false); }

    @Override public void onStartListening() { show(); }

    @Override public void onClick() {
        if (!isAllowed()) {
            openApp();
            return;
        }
        Prefs.set(this, Prefs.ENABLED, !Prefs.is(this, Prefs.ENABLED));
        show();
    }

    private boolean isAllowed() { return MediaWatcher.hasAccess(this) && Settings.canDrawOverlays(this); }

    private void show() {
        Tile t = getQsTile();
        if (t == null) return;
        boolean on = isAllowed() && Prefs.is(this, Prefs.ENABLED);
        t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setSubtitle(!isAllowed() ? "Needs setup" : on ? "On" : "Off");
        t.updateTile();
    }

    @SuppressLint("StartActivityAndCollapseDeprecated") // the only way before Android 14
    @SuppressWarnings("deprecation")
    private void openApp() {
        Intent app = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, app, PendingIntent.FLAG_IMMUTABLE));
        } else {
            startActivityAndCollapse(app);
        }
    }
}
