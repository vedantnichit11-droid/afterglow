package app.musicbox;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.PowerManager;
import android.provider.Settings;

/** What Android has to allow, and the settings pages where that is done. */
final class Allow {
    private Allow() {}

    static boolean seesSongs(Context c) { return MediaWatcher.hasAccess(c); }

    static boolean opensByItself(Context c) { return Settings.canDrawOverlays(c); }

    static boolean staysAwake(Context c) {
        return c.getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(c.getPackageName());
    }

    /** The store's copy comes without it. */
    static boolean mayOpenInstantly(Context c) {
        try {
            c.getPackageManager().getServiceInfo(new ComponentName(c, Cover.class), PackageManager.ComponentInfoFlags.of(0));
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static boolean opensInstantly(Context c) {
        String on = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (on == null) return false;
        ComponentName cover = new ComponentName(c, Cover.class);
        for (String name : on.split(":")) if (cover.equals(ComponentName.unflattenFromString(name))) return true;
        return false;
    }

    /** Only a list: Android keeps the page of a single service to itself. */
    static void toOpenInstantly(Activity a) { open(a, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }

    static boolean installsUpdates(Context c) { return c.getPackageManager().canRequestPackageInstalls(); }

    static void toSeeSongs(Activity a) {
        open(a, new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, MediaWatcher.component(a).flattenToString()),
                new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
    }

    /** Android blocks notification access for apps that didn't come from a store until this page allows it. */
    static void appInfo(Activity a) {
        open(a);
    }

    static void toOpenByItself(Activity a) {
        open(a, new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app(a)), new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
    }

    /** Asks right away where that is allowed, otherwise opens Android's list of apps. */
    @SuppressLint("BatteryLife")
    static void toStayAwake(Activity a) {
        Intent list = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
        open(a, Updater.asksFor(a, Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                ? new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app(a)) : list, list);
    }

    static void toInstallUpdates(Activity a) {
        open(a, new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, app(a)), new Intent(Settings.ACTION_SECURITY_SETTINGS));
    }

    static boolean isFromPlayStore(Context c) {
        try {
            return "com.android.vending".equals(c.getPackageManager().getInstallSourceInfo(c.getPackageName()).getInstallingPackageName());
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** By Android's "restricted settings", for apps that don't come from a store. */
    static boolean mayBeBlocked(Context c) { return !isFromPlayStore(c); }

    private static Uri app(Context c) { return Uri.parse("package:" + c.getPackageName()); }

    /** Not every phone has the exact settings page, nor the one with all apps. */
    private static void open(Activity a, Intent... pages) {
        for (Intent page : pages) if (opens(a, page)) return;
        if (!opens(a, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app(a)))) opens(a, new Intent(Settings.ACTION_SETTINGS));
    }

    private static boolean opens(Activity a, Intent page) {
        try {
            a.startActivity(page);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }
}
