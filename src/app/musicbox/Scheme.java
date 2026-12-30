package app.musicbox;

import android.animation.ArgbEvaluator;
import android.graphics.Bitmap;

import hct.Hct;
import palettes.TonalPalette;

/** Material colours for the box, made from the album cover with Google's HCT colour system. */
final class Scheme {
    private static final int SAMPLE = 0xFFE8504F;
    private static final int[] SAMPLES = {0xFFE8504F, 0xFFF0A153, 0xFF7B6BD8};
    private static final ArgbEvaluator MIX = new ArgbEvaluator();

    /** Box, its text, the play button, the side buttons, the progress line. */
    final int container, on, quiet, accent, onAccent, tonal, active, track, outline;
    /** The cover's colour, light enough to read on black. */
    final int bright;
    /** Three colours of the cover, for the line that runs through them. */
    final int first, second, third;

    private Scheme(int[] c) {
        container = c[0]; on = c[1]; quiet = c[2]; accent = c[3]; onAccent = c[4];
        tonal = c[5]; active = c[6]; track = c[7]; outline = c[8]; bright = c[9];
        first = c[10]; second = c[11]; third = c[12];
    }

    private int[] all() {
        return new int[]{container, on, quiet, accent, onAccent, tonal, active, track, outline, bright,
                first, second, third};
    }

    /** For a box filled with the cover's colour, or for one that sits straight on the black screen. */
    static Scheme of(Bitmap cover, boolean sample, boolean filled) {
        Hct seed = Hct.fromInt(cover == null && sample ? SAMPLE : CoverColor.from(cover));
        boolean grey = seed.getChroma() < 8;
        TonalPalette p = TonalPalette.fromHueAndChroma(seed.getHue(), grey ? 3 : Math.max(32, Math.min(seed.getChroma(), 76)));
        TonalPalette n = TonalPalette.fromHueAndChroma(seed.getHue(), grey ? 0 : 8);
        int bright = p.tone(80);
        int[] own = cover != null ? CoverColor.several(cover, 3) : sample ? SAMPLES.clone() : new int[]{bright, bright, bright};
        if (!filled) {
            return new Scheme(new int[]{0xFF000000, n.tone(95), n.tone(75), p.tone(80), p.tone(20),
                    p.tone(20), p.tone(80), p.tone(30), p.tone(60), bright,
                    toned(own[0], 45, 95), toned(own[1], 45, 95), toned(own[2], 45, 95)});
        }
        double tone = seed.getTone();
        if (tone < 60 || grey && tone < 85) {
            // Material's rule: colours that suit light text are kept dark enough for it to be readable.
            int t = grey ? 28 : (int) Math.max(30, Math.min(tone, 46));
            return new Scheme(new int[]{p.tone(t), 0xFFFFFFFF, p.tone(90), p.tone(90), p.tone(20),
                    alpha(p.tone(90), 0x2E), p.tone(95), alpha(p.tone(90), 0x4D), p.tone(60), bright,
                    toned(own[0], 78, 95), toned(own[1], 78, 95), toned(own[2], 78, 95)});
        }
        int t = (int) Math.min(tone, 80);
        return new Scheme(new int[]{p.tone(t), p.tone(10), p.tone(25), p.tone(20), p.tone(90),
                alpha(p.tone(10), 0x24), p.tone(10), alpha(p.tone(10), 0x40), p.tone(60), bright,
                toned(own[0], 10, 35), toned(own[1], 10, 35), toned(own[2], 10, 35)});
    }

    /** The same colour, as light as it has to be to stand out. */
    private static int toned(int color, double least, double most) {
        Hct c = Hct.fromInt(color);
        return Hct.from(c.getHue(), c.getChroma(), Math.max(least, Math.min(most, c.getTone()))).toInt();
    }

    static Scheme mix(Scheme a, Scheme b, float f) {
        int[] x = a.all(), y = b.all();
        for (int i = 0; i < x.length; i++) x[i] = mix(x[i], y[i], f);
        return new Scheme(x);
    }

    static int mix(int a, int b, float f) { return (int) MIX.evaluate(f, a, b); }

    static int alpha(int c, int alpha) { return (c & 0x00FFFFFF) | alpha << 24; }
}
