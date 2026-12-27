package app.musicbox;

import android.graphics.Bitmap;
import android.graphics.Color;

import java.util.Arrays;

/** Picks the colours that stand out most on an album cover. */
final class CoverColor {
    static final int DEFAULT = 0xFF3A3A3C;
    private static final int SIZE = 48;

    private CoverColor() {}

    static int from(Bitmap cover) { return several(cover, 1)[0]; }

    /** The one that stands out most first, then ones that differ from it and from each other. */
    static int[] several(Bitmap cover, int count) {
        int[] found = new int[count];
        Arrays.fill(found, DEFAULT);
        if (cover == null) return found;
        Bitmap src = cover.getConfig() == Bitmap.Config.HARDWARE
                ? cover.copy(Bitmap.Config.ARGB_8888, false) : cover;
        if (src == null) return found;
        int[] px = new int[SIZE * SIZE];
        Bitmap.createScaledBitmap(src, SIZE, SIZE, true).getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE);

        // Group similar colours (4 bits per channel), then favour big and colourful groups.
        int[] n = new int[4096];
        long[] r = new long[4096], g = new long[4096], b = new long[4096];
        for (int c : px) {
            if (Color.alpha(c) < 128) continue;
            int i = (Color.red(c) >> 4) << 8 | (Color.green(c) >> 4) << 4 | Color.blue(c) >> 4;
            n[i]++;
            r[i] += Color.red(c);
            g[i] += Color.green(c);
            b[i] += Color.blue(c);
        }
        float[] hsv = new float[3];
        int[] colors = new int[4096];
        double[] scores = new double[4096];
        for (int i = 0; i < 4096; i++) {
            if (n[i] == 0) continue;
            int c = Color.rgb((int) (r[i] / n[i]), (int) (g[i] / n[i]), (int) (b[i] / n[i]));
            Color.colorToHSV(c, hsv);
            double score = n[i] * (0.15 + hsv[1] * hsv[2]);
            if (hsv[2] < 0.15f) score *= 0.05; // near-black would vanish into the screen
            colors[i] = c;
            scores[i] = score;
        }
        for (int k = 0; k < count; k++) {
            double best = 0;
            for (int i = 0; i < 4096; i++) {
                if (scores[i] == 0) continue;
                double score = scores[i];
                if (k > 0) {
                    double away = Double.MAX_VALUE;
                    for (int j = 0; j < k; j++) away = Math.min(away, distance(colors[i], found[j]));
                    score = Math.sqrt(score) * away;
                }
                if (score > best) {
                    best = score;
                    found[k] = colors[i];
                }
            }
            if (best == 0 && k > 0) found[k] = found[k - 1];
        }
        return found;
    }

    private static double distance(int a, int b) {
        int r = Color.red(a) - Color.red(b), g = Color.green(a) - Color.green(b), l = Color.blue(a) - Color.blue(b);
        return Math.sqrt(r * r + g * g + l * l);
    }
}
