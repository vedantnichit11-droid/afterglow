package app.musicbox;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;

/**
 * The ways to show an album cover. All but the plain one are drawn once for each song, into a
 * picture that reaches a little past the cover's own place, which never changes.
 */
final class CoverArt {
    static final int ROUND = 0, SCALLOP = 1, SHADOW = 2, GLASS = 3, CD = 4, CASE = 5;
    static final String[] NAMES = {"Rounded", "Soft scallop", "Colour shadow", "Glass edge", "CD", "CD case"};
    /** Light of the whole screen compared with the first one, measured over six albums. */
    static final float[] LIGHT = {1, 0.78f, 1.05f, 1.01f, 0.93f, 0.95f};

    /** The sizes below are for a cover this wide. */
    private static final float DESIGN = 236;
    private static final int WHITE = 0xFFFFFFFF;

    private CoverArt() {}

    /** Plain corners and the shadow have nothing to move. */
    static boolean isAnimated(int shape) { return shape != ROUND && shape != SHADOW; }

    /** The ones that move all the time, not just now and then. */
    static boolean isRestless(int shape) { return shape == SCALLOP || shape == CD; }

    /** Room around the cover, as a share of its width. */
    static float spare(int shape) { return shape == SHADOW ? 0.42f : shape == CASE || shape == GLASS ? 0 : 0.01f; }

    /** The outline alone, for songs without a cover. */
    static void trace(Path path, int shape, float size) {
        float mid = size / 2;
        path.rewind();
        if (shape == SCALLOP) Scallop.trace(path, mid, mid, size * 0.473f, size * 0.027f);
        else if (shape == CD) path.addCircle(mid, mid, mid, Path.Direction.CW);
        else path.addRoundRect(0, 0, size, size, corner(shape) * size, corner(shape) * size, Path.Direction.CW);
    }

    /** As a share of the width. */
    static float corner(int shape) { return (shape == CASE ? 4 : shape == SHADOW ? 20 : 32) / DESIGN; }

    /** @param size of the cover itself; the picture is bigger by {@link #spare} on each side */
    static Bitmap make(Bitmap cover, int shape, int size, int wear) {
        Bitmap b = cover.getConfig() == Bitmap.Config.HARDWARE ? cover.copy(Bitmap.Config.ARGB_8888, false) : cover;
        int spare = Math.round(size * spare(shape));
        Bitmap out = Bitmap.createBitmap(size + 2 * spare, size + 2 * spare, Bitmap.Config.ARGB_8888);
        out.setHasMipMap(true); // the settings screen shows it at less than half size
        Canvas canvas = new Canvas(out);
        canvas.translate(spare, spare);
        float u = size / DESIGN;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        if (shape == SHADOW) drawShadow(canvas, b, size);

        Path path = new Path();
        trace(path, shape, size);
        paint.setShader(fill(b, size));
        if (shape == CASE || shape == GLASS) canvas.drawRect(0, 0, size, size, paint); // Glass and JewelCase do the rest
        else if (shape == CD) drawPrint(canvas, size, u, paint, wear);
        else canvas.drawPath(path, paint);
        paint.setShader(null);

        if (shape == CD) drawDisc(canvas, size, u, paint);
        return out;
    }

    static Shader fill(Bitmap b, float size) {
        BitmapShader s = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        float scale = Math.max(size / b.getWidth(), size / b.getHeight());
        Matrix m = new Matrix();
        m.setScale(scale, scale);
        m.postTranslate((size - b.getWidth() * scale) / 2, (size - b.getHeight() * scale) / 2);
        s.setLocalMatrix(m);
        return s;
    }

    // ---- colour shadow ----

    private static final int SMALL = 72;

    /** The cover itself, richer, blurred and a little lower. Blurred while tiny, which looks the same. */
    private static void drawShadow(Canvas canvas, Bitmap b, float size) {
        float whole = 1 + 2 * spare(SHADOW), cover = SMALL / whole;
        Bitmap tiny = Bitmap.createBitmap(SMALL, SMALL, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(tiny);
        float wide = cover * 1.06f, left = (SMALL - wide) / 2, top = left + cover * 0.09f;
        c.translate(left, top);
        ColorMatrix rich = new ColorMatrix();
        rich.setSaturation(1.7f);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setColorFilter(new ColorMatrixColorFilter(rich));
        // Halving it first counts every part of the cover.
        Bitmap half = b;
        for (int s = 256; s >= 64; s /= 2) half = Bitmap.createScaledBitmap(half, s, s, true);
        paint.setShader(fill(half, wide));
        c.drawRect(0, 0, wide, wide, paint);

        int[] px = new int[SMALL * SMALL];
        tiny.getPixels(px, 0, SMALL, 0, 0, SMALL, SMALL);
        float sigma = 24 / DESIGN * cover * 1.06f;
        px = blur(blur(px, sigma), sigma); // each turn does the rows and hands back the columns
        tiny.setPixels(px, 0, SMALL, 0, 0, SMALL, SMALL);

        Paint soft = new Paint(Paint.FILTER_BITMAP_FLAG);
        soft.setAlpha(Math.round(0.85f * 255));
        float spare = size * spare(SHADOW);
        canvas.drawBitmap(tiny, null, new RectF(-spare, -spare, size + spare, size + spare), soft);
    }

    private static int[] blur(int[] px, float sigma) {
        int reach = (int) Math.ceil(3 * sigma);
        float[] share = new float[reach + 1];
        float sum = 0;
        for (int i = 0; i <= reach; i++) {
            share[i] = (float) Math.exp(-i * i / (2 * sigma * sigma));
            sum += i == 0 ? share[i] : 2 * share[i];
        }
        int[] out = new int[px.length];
        for (int y = 0; y < SMALL; y++) {
            for (int x = 0; x < SMALL; x++) {
                float a = 0, r = 0, g = 0, b = 0;
                for (int i = Math.max(-reach, -x); i <= Math.min(reach, SMALL - 1 - x); i++) {
                    int p = px[y * SMALL + x + i];
                    float w = share[Math.abs(i)] / sum * Color.alpha(p);
                    a += w;
                    r += w * Color.red(p);
                    g += w * Color.green(p);
                    b += w * Color.blue(p);
                }
                if (a > 0) out[x * SMALL + y] = Color.argb(Math.round(a), Math.round(r / a), Math.round(g / a), Math.round(b / a));
            }
        }
        return out;
    }

    // ---- glass edge ----

    /** White of changing strength across a box, at an angle clockwise from straight up. */
    private static Shader shine(float degrees, RectF box, float[] white, float[] at) {
        double turn = Math.toRadians(degrees);
        float x = (float) Math.sin(turn), y = (float) -Math.cos(turn);
        float half = (Math.abs(box.width() * x) + Math.abs(box.height() * y)) / 2;
        int[] colors = new int[white.length];
        for (int i = 0; i < colors.length; i++) colors[i] = white(white[i]);
        return new LinearGradient(box.centerX() - x * half, box.centerY() - y * half,
                box.centerX() + x * half, box.centerY() + y * half, colors, at, Shader.TileMode.CLAMP);
    }

    private static int white(float share) { return Scheme.alpha(WHITE, Math.round(share * 255)); }

    // ---- CD ----

    /** From the middle, as shares of a disc's width, close to a real one's: the hole, the clear plastic, the mirror. */
    private static final float HOLE = 0.0625f, CLEAR = 0.145f, MIRROR = 0.185f;

    /**
     * The light on a CD: a bright streak that breaks into colours at its sides, and a weaker one across it. It stays
     * where it is while the disc turns, so it is a picture of its own, to be added to what is under it.
     */
    static Bitmap shine(int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        out.setHasMipMap(true);
        Canvas canvas = new Canvas(out);
        float mid = size / 2f, u = size / DESIGN;
        // Degrees from the middle of a streak, its colour there, and how strong.
        float[] off = {-44, -32, -24, -17, -10, 0, 10, 17, 24, 32, 44};
        int[] hue = {0x7A5CFF, 0x5B7BFF, 0x38D6FF, 0x5DFFB0, 0xFFF3C4, WHITE, 0xFFF0B8, 0xFFB45C, 0xFF5C8A, 0xB05CFF, 0x5C6BFF};
        float[] strong = {0, 0.14f, 0.22f, 0.24f, 0.3f, 0.62f, 0.3f, 0.26f, 0.22f, 0.14f, 0};
        float[] middles = {40, 130, 220, 310}, share = {1, 0.16f, 0.8f, 0.16f};
        int n = off.length, k = 0;
        int[] colors = new int[4 * n + 2];
        float[] at = new float[4 * n + 2];
        colors[k++] = 0;
        for (int m = 0; m < 4; m++) {
            for (int o = 0; o < n; o++) {
                at[k] = (middles[m] + off[o]) / 360;
                colors[k++] = Scheme.alpha(share[m] < 0.5f ? WHITE : hue[o], Math.round(255 * share[m] * strong[o]));
            }
        }
        at[k] = 1;
        SweepGradient sweep = new SweepGradient(mid, mid, colors, at);
        Matrix up = new Matrix();
        up.setRotate(-90, mid, mid); // it starts on the right
        sweep.setLocalMatrix(up);
        // Stronger towards the edge, where the grooves are longer.
        RadialGradient wide = new RadialGradient(mid, mid, mid, new int[]{white(0.5f), white(0.62f), WHITE, white(0.8f)},
                new float[]{0, 2 * MIRROR, 0.8f, 1}, Shader.TileMode.CLAMP);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new ComposeShader(sweep, wide, BlendMode.DST_IN));
        ring(canvas, mid, (mid + CLEAR * size) / 2, mid - CLEAR * size, WHITE, paint);

        // Thin edges catch the light only where they face it.
        SweepGradient edge = new SweepGradient(mid, mid, new int[]{white(0.05f), white(0.9f), white(0.05f), white(0.05f), white(0.6f),
                white(0.05f), white(0.05f)}, new float[]{0, 0.11f, 0.24f, 0.5f, 0.61f, 0.74f, 1});
        edge.setLocalMatrix(up);
        paint.setShader(edge);
        ring(canvas, mid, mid - 0.7f * u, 1.4f * u, WHITE, paint);
        ring(canvas, mid, CLEAR * size, 1.1f * u, WHITE, paint);
        ring(canvas, mid, 0.108f * size, 1.6f * u, WHITE, paint);
        ring(canvas, mid, HOLE * size + 0.6f * u, 1.2f * u, WHITE, paint);
        return out;
    }

    /** Bare plastic, and the cover printed on it a little beside the middle. */
    private static void drawPrint(Canvas canvas, float size, float u, Paint print, int wear) {
        float mid = size / 2;
        Paint bare = new Paint(Paint.ANTI_ALIAS_FLAG);
        bare.setColor(0xFFA9AEB7);
        canvas.drawCircle(mid, mid, mid, bare);
        float[] beside = Wear.offCentre(wear, size);
        canvas.save();
        canvas.translate(beside[0], beside[1]);
        canvas.drawCircle(mid, mid, mid - 2.1f * u, print);
        canvas.restore();
    }

    /** What turns: the print, the grooves, the mirror with its marks, and the clear plastic around the hole. */
    private static void drawDisc(Canvas canvas, float size, float u, Paint paint) {
        float mid = size / 2, clear = CLEAR * size, mirror = MIRROR * size;
        for (float r = mirror + 2 * u; r < mid - 2 * u; r += 1.7f * u) {
            ring(canvas, mid, r, 0.6f * u, 0x0C000000, paint);
            ring(canvas, mid, r + 0.85f * u, 0.5f * u, 0x08FFFFFF, paint);
        }
        // The print ends just before the plastic does.
        ring(canvas, mid, mid - 1.3f * u, 2.6f * u, 0x66101216, paint);
        paint.setShader(new RadialGradient(mid, mid, mid, new int[]{0, 0, 0x38000000},
                new float[]{0, 0.86f, 1}, Shader.TileMode.CLAMP));
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(mid, mid, mid, paint);

        // A mirror is bright and dark in turns.
        int[] silver = {0xFFC9CDD4, 0xFF7E838C, 0xFFE4E7EC, 0xFF8A8F98, 0xFFB9BDC5, 0xFF6F747D, 0xFFDDE0E6, 0xFF8F949D, 0xFFC9CDD4};
        paint.setShader(new SweepGradient(mid, mid, silver, null));
        ring(canvas, mid, (clear + mirror) / 2, mirror - clear, WHITE, paint);
        paint.setShader(null);
        ring(canvas, mid, mirror, 0.8f * u, 0x70000000, paint);
        // The maker's number and bar code.
        float r = (clear + mirror) / 2;
        paint.setStrokeWidth(2.6f * u);
        paint.setColor(0x8C2A2D33);
        RectF on = new RectF(mid - r, mid - r, mid + r, mid + r);
        int[] marks = {3, 1, 2, 4, 1, 1, 3, 2, 1, 2, 3, 1, 4, 1, 2, 1, 3};
        float turn = 200;
        for (int m : marks) {
            canvas.drawArc(on, turn, m * 0.9f, false, paint);
            turn += m * 0.9f + 1.5f;
        }
        paint.setStrokeWidth(1.8f * u);
        for (int m = 0; m < 12; m++) canvas.drawArc(on, 20 + m * 5.5f, m % 4 == 3 ? 1.6f : 3.4f, false, paint);

        // Clear, so the black behind it shows.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(WHITE); // or the shader would be see-through like the marks
        paint.setShader(new RadialGradient(mid, mid, clear, new int[]{0xFF17191D, 0xFF1D2025, 0xFF2B2F36, 0xFF202329, 0xFF363B43},
                new float[]{0, 0.5f, 0.72f, 0.78f, 1}, Shader.TileMode.CLAMP));
        canvas.drawCircle(mid, mid, clear, paint);
        paint.setShader(null);
        ring(canvas, mid, 0.108f * size, 2.4f * u, 0x30FFFFFF, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF000000);
        canvas.drawCircle(mid, mid, HOLE * size, paint);
    }

    /** The light on the side that is all mirror: more of it, and far more colourful. */
    static Bitmap mirrorShine(int size) {
        Bitmap one = shine(size), out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.drawBitmap(one, 0, 0, null);
        ColorMatrix strong = new ColorMatrix();
        strong.setSaturation(3.2f);
        Paint paint = new Paint();
        paint.setColorFilter(new ColorMatrixColorFilter(strong));
        paint.setBlendMode(BlendMode.PLUS);
        canvas.drawBitmap(one, 0, 0, paint);
        return out;
    }

    /** What a laser reads: a mirror that is a little duller as far as there is music on it. */
    static Bitmap back(int size, int wear) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        float mid = size / 2f, u = size / DESIGN;
        int[] tones = {0xFF9AA1B0, 0xFFA09FB4, 0xFF95A5AE, 0xFFA8A39B}; // each factory's own
        int tone = tones[Math.floorMod(wear >> 3, tones.length)];
        int dull = Color.rgb((Color.red(tone) + 90) / 2, (Color.green(tone) + 96) / 2, (Color.blue(tone) + 108) / 2);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new RadialGradient(mid, mid, mid, new int[]{tone, tone, dull, tone},
                new float[]{0, 0.4f, 0.8f, 1}, Shader.TileMode.CLAMP));
        canvas.drawCircle(mid, mid, mid, paint);
        paint.setShader(null);
        float music = mid * (0.72f + 0.2f * Math.floorMod(wear >> 6, 97) / 96f);
        ring(canvas, mid, (music + MIRROR * size) / 2, music - MIRROR * size, 0x2E1B2030, paint);
        ring(canvas, mid, music, 0.7f * u, 0x50FFFFFF, paint);
        drawDisc(canvas, size, u, paint);
        return out;
    }

    private static void ring(Canvas canvas, float mid, float radius, float thick, int color, Paint paint) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(thick);
        paint.setColor(color);
        canvas.drawCircle(mid, mid, radius, paint);
    }

    /** A sunset, for showing the styles while no song has a cover. */
    static Bitmap sample() {
        int size = 256;
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new LinearGradient(0, 0, 0, size, new int[]{0xFF2B1B57, 0xFFB0406F, 0xFFF59A57},
                new float[]{0, 0.55f, 1}, Shader.TileMode.CLAMP));
        canvas.drawPaint(paint);
        paint.setShader(null);
        paint.setColor(0xFFFFE0A8);
        canvas.drawCircle(size * 0.5f, size * 0.66f, size * 0.2f, paint);
        paint.setColor(0xFF1B1033);
        canvas.drawRect(0, size * 0.72f, size, size, paint);
        return b;
    }
}
