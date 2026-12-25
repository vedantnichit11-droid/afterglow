package app.musicbox;

import android.graphics.Bitmap;
import android.graphics.Color;

/** Picks the colour that stands out most on an album cover. */
final class CoverColor {
    static final int DEFAULT = 0xFF3A3A3C;
    private static final int SIZE = 48;

    private CoverColor() {}

    static int from(Bitmap cover) {
        if (cover == null) return DEFAULT;
        Bitmap src = cover.getConfig() == Bitmap.Config.HARDWARE
                ? cover.copy(Bitmap.Config.ARGB_8888, false) : cover;
        if (src == null) return DEFAULT;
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
        double best = 0;
        int color = 0;
        for (int i = 0; i < 4096; i++) {
            if (n[i] == 0) continue;
            int c = Color.rgb((int) (r[i] / n[i]), (int) (g[i] / n[i]), (int) (b[i] / n[i]));
            Color.colorToHSV(c, hsv);
            double score = n[i] * (0.15 + hsv[1] * hsv[2]);
            if (hsv[2] < 0.15f) score *= 0.05; // near-black would vanish into the screen
            if (score > best) {
                best = score;
                color = c;
            }
        }
        return best == 0 ? DEFAULT : color;
    }
}
