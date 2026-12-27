package app.musicbox;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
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
    static final float[] LIGHT = {1, 0.78f, 1.05f, 1.03f, 0.93f, 1.04f};

    /** The sizes below are for a cover this wide. */
    private static final float DESIGN = 236;
    private static final int WHITE = 0xFFFFFFFF;

    private CoverArt() {}

    /** Room around the cover, as a share of its width. */
    static float spare(int shape) { return shape == SHADOW ? 0.42f : shape == CASE ? 0.1f : 0.01f; }

    /** The outline alone, for songs without a cover. */
    static void trace(Path path, int shape, float size) {
        float mid = size / 2;
        path.rewind();
        if (shape == SCALLOP) Scallop.trace(path, mid, mid, size * 0.473f, size * 0.027f);
        else if (shape == CD) path.addCircle(mid, mid, mid, Path.Direction.CW);
        else path.addRoundRect(0, 0, size, size, corner(shape) * size, corner(shape) * size, Path.Direction.CW);
    }

    private static float corner(int shape) { return (shape == CASE ? 4 : shape == SHADOW ? 20 : 32) / DESIGN; }

    /** @param size of the cover itself; the picture is bigger by {@link #spare} on each side */
    static Bitmap make(Bitmap cover, int shape, int size) {
        Bitmap b = cover.getConfig() == Bitmap.Config.HARDWARE ? cover.copy(Bitmap.Config.ARGB_8888, false) : cover;
        int spare = Math.round(size * spare(shape));
        Bitmap out = Bitmap.createBitmap(size + 2 * spare, size + 2 * spare, Bitmap.Config.ARGB_8888);
        out.setHasMipMap(true); // the settings screen shows it at less than half size
        Canvas canvas = new Canvas(out);
        canvas.translate(spare, spare);
        float u = size / DESIGN;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        if (shape == SHADOW) drawShadow(canvas, b, size);
        if (shape == CASE) drawCase(canvas, size, u, paint);

        Path path = new Path();
        trace(path, shape, size);
        paint.setShader(fill(b, size));
        if (shape == CASE) canvas.drawRect(0, 0, size, size, paint);
        else canvas.drawPath(path, paint);
        paint.setShader(null);

        if (shape == GLASS) drawGlass(canvas, size, u, paint);
        else if (shape == CD) drawDisc(canvas, size, u, paint);
        else if (shape == CASE) drawGloss(canvas, size, u, paint);
        return out;
    }

    private static Shader fill(Bitmap b, float size) {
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

    private static void drawGlass(Canvas canvas, float size, float u, Paint paint) {
        RectF all = new RectF(0, 0, size, size);
        float corner = corner(GLASS) * size;
        paint.setShader(shine(135, all, new float[]{0.34f, 0, 0, 0.12f}, new float[]{0, 0.38f, 0.7f, 1}));
        canvas.drawRoundRect(all, corner, corner, paint);
        paint.setShader(shine(145, all, new float[]{0.95f, 0.12f, 0.08f, 0.7f}, new float[]{0, 0.42f, 0.6f, 1}));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * u);
        all.inset(u, u);
        canvas.drawRoundRect(all, corner - u, corner - u, paint);
    }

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

    private static final float HUB = 0.14f;

    /** The light on a CD. It stays where it is while the disc turns, so it is a picture of its own. */
    static Bitmap shine(int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        out.setHasMipMap(true);
        float mid = size / 2f, hub = HUB * size;
        // Two beams, as on a real disc.
        float[] at = {0, 20, 44, 80, 195, 225, 260, 360}, white = {0, 0, 0.5f, 0, 0, 0.38f, 0, 0};
        int[] colors = new int[at.length];
        for (int i = 0; i < at.length; i++) {
            at[i] /= 360;
            colors[i] = white(white[i]);
        }
        SweepGradient beams = new SweepGradient(mid, mid, colors, at);
        Matrix up = new Matrix();
        up.setRotate(-90, mid, mid); // it starts on the right
        beams.setLocalMatrix(up);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(beams);
        paint.setStyle(Paint.Style.STROKE); // not over the hole
        paint.setStrokeWidth(mid - hub);
        new Canvas(out).drawCircle(mid, mid, (mid + hub) / 2, paint);
        return out;
    }

    private static void drawDisc(Canvas canvas, float size, float u, Paint paint) {
        float mid = size / 2;
        ring(canvas, mid, mid - 0.75f * u, 1.5f * u, white(0.4f), paint);
        float hub = HUB * size;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x9ECDD0D7);
        canvas.drawCircle(mid, mid, hub, paint);
        ring(canvas, mid, hub + 0.5f * u, u, white(0.5f), paint);
        ring(canvas, mid, hub - 3.5f * u, 7 * u, white(0.16f), paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF000000);
        canvas.drawCircle(mid, mid, 0.065f * size, paint);
    }

    private static void ring(Canvas canvas, float mid, float radius, float thick, int color, Paint paint) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(thick);
        paint.setColor(color);
        canvas.drawCircle(mid, mid, radius, paint);
    }

    // ---- CD case ----

    private static final float HINGE = 0.08f;

    private static RectF box(float size) { return new RectF(-HINGE * size, 0, size, size); }

    /** The black tray, and its ribbed hinge left of the cover. */
    private static void drawCase(Canvas canvas, float size, float u, Paint paint) {
        RectF box = box(size);
        paint.setColor(0xFF121214);
        canvas.drawRoundRect(box, 4 * u, 4 * u, paint);
        canvas.save();
        Path round = new Path();
        round.addRoundRect(box, 4 * u, 4 * u, Path.Direction.CW);
        canvas.clipPath(round);
        for (float y = 0; y < size; y += 6 * u) {
            paint.setColor(0xFF26272B);
            canvas.drawRect(box.left, y, -0.005f * size, y + 3 * u, paint);
            paint.setColor(0xFF0D0D0F);
            canvas.drawRect(box.left, y + 3 * u, -0.005f * size, y + 6 * u, paint);
        }
        canvas.restore();
        paint.setColor(WHITE);
    }

    private static void drawGloss(Canvas canvas, float size, float u, Paint paint) {
        RectF box = box(size);
        paint.setShader(shine(118, box, new float[]{0.3f, 0.07f, 0, 0, 0.1f, 0},
                new float[]{0, 0.34f, 0.343f, 0.72f, 0.723f, 0.88f}));
        canvas.drawRoundRect(box, 4 * u, 4 * u, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(u);
        paint.setColor(white(0.34f));
        box.inset(-u / 2, -u / 2);
        canvas.drawRoundRect(box, 4.5f * u, 4.5f * u, paint);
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
