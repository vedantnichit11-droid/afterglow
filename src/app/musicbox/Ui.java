package app.musicbox;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.view.Window;

import palettes.TonalPalette;

/** Material You colours for the settings screen: from the wallpaper or a theme, light or dark with the phone. */
final class Ui {
    static final int WALLPAPER = 0;
    static final String[] THEME_NAMES = {"Wallpaper", "Sky", "Violet", "Rose", "Sunset", "Gold", "Forest", "Mono"};
    /** Hue and strength of each theme, in Google's HCT colour system. */
    private static final int[][] THEMES = {null, {255, 46}, {302, 48}, {2, 50}, {42, 62}, {88, 50}, {145, 42}, {0, 0}};

    final boolean dark;
    final int primary, onPrimary, primaryContainer, secondaryContainer, onSecondaryContainer;
    final int surface, card, cardHigh, on, quiet, outline;

    Ui(Context c) { this(c, Prefs.theme(c)); }

    Ui(Context c, int theme) {
        dark = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        TonalPalette p, s, n, v;
        if (theme == WALLPAPER) {
            p = TonalPalette.fromInt(c.getColor(android.R.color.system_accent1_500));
            s = TonalPalette.fromInt(c.getColor(android.R.color.system_accent2_500));
            n = TonalPalette.fromInt(c.getColor(android.R.color.system_neutral1_500));
            v = TonalPalette.fromInt(c.getColor(android.R.color.system_neutral2_500));
        } else {
            int hue = THEMES[theme][0], much = THEMES[theme][1];
            p = TonalPalette.fromHueAndChroma(hue, much);
            s = TonalPalette.fromHueAndChroma(hue, much / 3f);
            n = TonalPalette.fromHueAndChroma(hue, much / 8f);
            v = TonalPalette.fromHueAndChroma(hue, much / 6f);
        }
        primary = p.tone(dark ? 80 : 40);
        onPrimary = p.tone(dark ? 20 : 100);
        primaryContainer = p.tone(dark ? 30 : 90);
        secondaryContainer = s.tone(dark ? 30 : 90);
        onSecondaryContainer = s.tone(dark ? 90 : 10);
        surface = n.tone(dark ? 6 : 94);
        card = n.tone(dark ? 15 : 99);
        cardHigh = n.tone(dark ? 24 : 90);
        on = n.tone(dark ? 90 : 10);
        quiet = v.tone(dark ? 80 : 30);
        outline = v.tone(dark ? 60 : 50);
    }

    /** The bars at the top and bottom, in the page's colour. From Android 15 on they are see-through by themselves. */
    @SuppressWarnings("deprecation")
    void colorBars(Window w) {
        if (Build.VERSION.SDK_INT >= 35) return;
        w.setStatusBarColor(surface);
        w.setNavigationBarColor(surface);
    }
}
