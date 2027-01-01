package app.musicbox;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.text.format.DateFormat;

final class Prefs {
    static final String ENABLED = "enabled", CLOCK = "clock", DIM = "dim", CHARGING_ONLY = "charging_only",
            HALO = "halo", TINT = "tint", TILE_ADDED = "tile_added", GUIDE_SEEN = "guide_seen", LYRICS = "lyrics",
            HOURS24 = "hours24", MESSAGES = "messages", DATE = "date", SAVER = "saver", LOW_SAVER = "low_saver",
            SAVE_NOW = "save_now", OFFERED = "save_offered", COUNT = "count", // 3.17 had a switch for it
            LIFT = "lift", AWAKE_SKIPPED = "awake_skipped", INSTANT_ASKED = "assistant_asked", // "instant_asked" was about accessibility, before 3.20
            NOTIFY_ASKED = "notify_asked", KEPT_OFF = "kept_off", PLAIN_BAR = "plain_bar", ANIMATION = "spin"; // 3.13 only had it for the CD

    private Prefs() {}

    private static boolean begun;

    private static SharedPreferences p(Context c) {
        SharedPreferences all = c.getSharedPreferences("box", Context.MODE_PRIVATE);
        if (!begun) {
            begun = true;
            if (all.getAll().isEmpty() && isNew(c)) begin(all.edit());
        }
        return all;
    }

    /** Never updated, so nobody is used to how it looked before. */
    private static boolean isNew(Context c) {
        try {
            PackageInfo i = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return i.firstInstallTime == i.lastUpdateTime;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** What someone new gets to see first. The rest starts as it is given where it is read. */
    static void begin(SharedPreferences.Editor e) {
        e.putInt("style", BoxView.COVER).putInt("cover", CoverArt.SHADOW).putBoolean(ANIMATION, true)
                .putBoolean(HALO, true).putBoolean(LYRICS, true)
                .putBoolean(CLOCK, true).putInt("clock_face", ClockView.NEON)
                .putInt("bar", WaveView.WAVY).putInt("bar_size", WaveView.NORMAL).putInt("times", NO_TIMES)
                .putInt("buttons", MorphButton.PILLS).putInt("theme", Ui.WALLPAPER)
                .putBoolean(LIFT, true).putBoolean(SAVER, false).putInt("level", STANDARD).apply();
    }

    /**
     * Extras are off until chosen; the app itself, the halo, saving when low, the animation, the date and the
     * count start on. So does the energy saver for whoever had Afterglow before 3.18, see {@link #begin}.
     */
    static boolean is(Context c, String key) {
        return p(c).getBoolean(key, ENABLED.equals(key) || HALO.equals(key) || SAVER.equals(key) || LOW_SAVER.equals(key)
                || ANIMATION.equals(key) || DATE.equals(key) || COUNT.equals(key));
    }
    static void set(Context c, String key, boolean on) { p(c).edit().putBoolean(key, on).apply(); }

    /** Brightness setting: 0 darkest, 50 standard, 100 brightest. */
    static final int STANDARD = 50;
    private static final float DARKEST = 0.02f, NORMAL = 0.25f;

    static int level(Context c) { return p(c).getInt("level", STANDARD); }
    static void setLevel(Context c, int v) { p(c).edit().putInt("level", v).apply(); }

    /** Share of the screen's full brightness. Equal steps on the bar look equal to the eye. */
    static float brightness(int level) {
        float away = (level - STANDARD) / 50f;
        return NORMAL * (float) Math.pow(away > 0 ? 1 / NORMAL : NORMAL / DARKEST, away);
    }

    /** Close to the middle counts as the middle. */
    static int snap(int level) { return Math.abs(level - STANDARD) <= 3 ? STANDARD : level; }

    /** Shows each song for a moment, with the screen off in between. */
    static final int EACH_SONG = -1;
    /** Minutes until the box goes dark by itself, 0 for never. */
    private static final int[] OFF_AFTER = {0, EACH_SONG, 5, 15, 30};
    static int offAfter(Context c) { return is(c, SAVE_NOW) ? EACH_SONG : p(c).getInt("off_after", 0); }
    static void nextOffAfter(Context c) {
        if (is(c, SAVE_NOW)) { // back to the own choice first
            set(c, SAVE_NOW, false);
            return;
        }
        int now = offAfter(c), i = 0;
        while (i < OFF_AFTER.length - 1 && OFF_AFTER[i] != now) i++;
        p(c).edit().putInt("off_after", OFF_AFTER[(i + 1) % OFF_AFTER.length]).apply();
    }

    /** On the charger, or full enough again: the saving someone tapped for is over, and may be offered again later. */
    static void charged(Context c) {
        if (is(c, SAVE_NOW) || is(c, OFFERED)) p(c).edit().remove(SAVE_NOW).remove(OFFERED).apply();
    }

    /** One of the ClockView faces. Not "face", which numbered the four clocks before 3.9. */
    static int face(Context c) {
        int v = p(c).getInt("clock_face", ClockView.STACKED);
        return ClockView.NAMES[v] == null ? ClockView.SLENDER : v; // gone since 3.17
    }
    static void setFace(Context c, int v) { p(c).edit().putInt("clock_face", v).apply(); }

    /** Follows the phone until chosen in the app. */
    static boolean hours24(Context c) { return p(c).getBoolean(HOURS24, DateFormat.is24HourFormat(c)); }

    /** The version whose news were shown last, 0 before 3.11. */
    static long newsSeen(Context c) { return p(c).getLong("news_seen", 0); }
    static void setNewsSeen(Context c, long version) { p(c).edit().putLong("news_seen", version).apply(); }

    /** What GitHub last said about the newest version, and when. Null before the first time. */
    static String release(Context c) { return p(c).getString("release", null); }
    static long lookedAt(Context c) { return p(c).getLong("looked_at", 0); }
    static void setRelease(Context c, String answer, long at) {
        p(c).edit().putString("release", answer).putLong("looked_at", at).apply();
    }

    /** When the counter last heard from this phone, see LiveCount. It stays on the phone. */
    static long countedAt(Context c) { return p(c).getLong("counted_at", 0); }
    static void setCountedAt(Context c, long at) { p(c).edit().putLong("counted_at", at).apply(); }

    /** The newest version the user has heard of, so the box needn't point it out any more. */
    static String updateSeen(Context c) { return p(c).getString("update_seen", null); }
    static void setUpdateSeen(Context c, String version) { p(c).edit().putString("update_seen", version).apply(); }

    /** The version there was a notification for. */
    static String updateTold(Context c) { return p(c).getString("update_told", null); }
    static void setUpdateTold(Context c, String version) { p(c).edit().putString("update_told", version).apply(); }

    /** When an update was handed to Android, 0 if none is. Written at once: the app is closed for it. */
    static long updating(Context c) { return p(c).getLong("updating", 0); }
    static void setUpdating(Context c, long at) { p(c).edit().putLong("updating", at).commit(); }

    /** One of the WaveView kinds of progress bar. */
    static int bar(Context c) { return p(c).getInt("bar", WaveView.WAVY); }
    static void setBar(Context c, int v) { p(c).edit().putInt("bar", v).apply(); }

    /** One of the Ui themes, for the settings screen. The box takes its colours from the cover. */
    static int theme(Context c) { return p(c).getInt("theme", Ui.WALLPAPER); }
    static void setTheme(Context c, int v) { p(c).edit().putInt("theme", v).apply(); }

    /** One of the Entrance kinds. */
    static int entrance(Context c) { return p(c).getInt("entrance", Entrance.GLOW); }
    static void nextEntrance(Context c) { p(c).edit().putInt("entrance", (entrance(c) + 1) % Entrance.NAMES.length).apply(); }

    /** One of the WaveView sizes. */
    static int barSize(Context c) { return p(c).getInt("bar_size", WaveView.NORMAL); }
    static void setBarSize(Context c, int v) { p(c).edit().putInt("bar_size", v).apply(); }

    /** Which times stand under the bar. */
    static final int LEFT = 0, TOTAL = 1, NO_TIMES = 2;

    static int times(Context c) { return p(c).getInt("times", LEFT); }
    static void nextTimes(Context c) { p(c).edit().putInt("times", (times(c) + 1) % 3).apply(); }

    /** One of the CoverArt shapes. */
    static int cover(Context c) { return p(c).getInt("cover", CoverArt.ROUND); }
    static void setCover(Context c, int v) { p(c).edit().putInt("cover", v).apply(); }

    /** One of the MorphButton looks. */
    static int buttons(Context c) { return p(c).getInt("buttons", MorphButton.PILLS); }
    static void setButtons(Context c, int v) { p(c).edit().putInt("buttons", v).apply(); }

    /** One of the BoxView styles. */
    static int style(Context c) { return p(c).getInt("style", BoxView.FILLED); }
    static void setStyle(Context c, int v) { p(c).edit().putInt("style", v).apply(); }
}
