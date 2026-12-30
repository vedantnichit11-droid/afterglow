package app.musicbox;

import android.content.Context;
import android.graphics.Typeface;

import java.util.HashMap;
import java.util.Map;

/**
 * Google Sans Flex for words and three of the clocks, and a font each for the others. Characters they
 * lack, such as Hindi, fall back to the phone's own font.
 */
final class Fonts {
    static final int REGULAR = 420, MEDIUM = 540, BOLD = 660;

    private static final Map<String, Typeface> loaded = new HashMap<>();

    private Fonts() {}

    static Typeface text(Context c, int weight) {
        return loaded.computeIfAbsent("text" + weight, k -> new Typeface.Builder(c.getAssets(), "text.ttf")
                .setFontVariationSettings("'wght' " + weight)
                .setWeight(weight).setItalic(false).setFallback("sans-serif").build());
    }

    /** Digits of Google Sans Flex, as wide and heavy as asked. */
    static Typeface flex(Context c, String axes) {
        return loaded.computeIfAbsent(axes, k -> new Typeface.Builder(c.getAssets(), "clock.ttf")
                .setFontVariationSettings(axes).setFallback("sans-serif").build());
    }

    /** The names of the bar's sizes, each written the way its bar looks. Has no other letters. */
    static Typeface size(Context c, int size) {
        String axes = new String[]{"'wght' 160, 'wdth' 88", "'wght' 480, 'wdth' 100", "'wght' 1000, 'wdth' 112"}[size];
        return loaded.computeIfAbsent("size" + size, k -> new Typeface.Builder(c.getAssets(), "sizes.ttf")
                .setFontVariationSettings(axes).setFallback("sans-serif").build());
    }

    /** One of the fonts made for a single clock. */
    static Typeface clock(Context c, String file) {
        return loaded.computeIfAbsent(file, k -> new Typeface.Builder(c.getAssets(), file)
                .setFallback("sans-serif").build());
    }
}
