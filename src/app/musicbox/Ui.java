package app.musicbox;

import android.content.Context;
import android.content.res.Configuration;

import palettes.TonalPalette;

/** Material You colours for the settings screen: from the wallpaper, light or dark with the phone. */
final class Ui {
    final boolean dark;
    final int primary, onPrimary, primaryContainer, secondaryContainer, onSecondaryContainer;
    final int surface, card, cardHigh, on, quiet, outline;

    Ui(Context c) {
        dark = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        TonalPalette p = TonalPalette.fromInt(c.getColor(android.R.color.system_accent1_500));
        TonalPalette s = TonalPalette.fromInt(c.getColor(android.R.color.system_accent2_500));
        TonalPalette n = TonalPalette.fromInt(c.getColor(android.R.color.system_neutral1_500));
        TonalPalette v = TonalPalette.fromInt(c.getColor(android.R.color.system_neutral2_500));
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
}
