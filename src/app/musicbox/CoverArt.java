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

import java.lang.ref.SoftReference;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * The ways to show an album cover. All but the plain one are drawn once for each song, into a
 * picture that reaches a little past the cover's own place, which never changes.
 */
final class CoverArt {
    static final int ROUND = 0, SCALLOP = 1, SHADOW = 2, GLASS = 3, CD = 4, CASE = 5;
    static final String[] NAMES = {"Rounded", "Soft scallop", "Colour shadow", "Glass edge", "CD", "CD case"};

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

    static boolean isDisc(int shape) { return shape == CD || shape == CASE; }

    /** From the middle, as shares of a disc's width, close to a real one's: the hole, the ring it is stacked on, the clear plastic, the mirror. */
    private static final float HOLE = 0.0625f, STACK = 0.111f, CLEAR = 0.145f, MIRROR = 0.169f;

    /**
     * The light on a CD. It stays where it is while the disc turns, so it is a picture of its own, to be added to what is
     * under it.
     */
    static Bitmap shine(int size, int flare) { return light(size, flare, false); }

    /** This takes a while, so the last few are kept as long as there is room for them. */
    private static final Map<List<Object>, SoftReference<Bitmap>> LIGHTS = new LinkedHashMap<>(8, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<List<Object>, SoftReference<Bitmap>> oldest) { return size() > 4; }
    };

    private static Bitmap light(int size, int flare, boolean bare) {
        List<Object> which = List.of(size, flare, bare);
        synchronized (LIGHTS) {
            SoftReference<Bitmap> kept = LIGHTS.get(which);
            Bitmap b = kept == null ? null : kept.get();
            if (b != null) return b;
        }
        Bitmap b = shine(size, flare, bare); // whoever needs another one doesn't have to wait for this
        b.prepareToDraw();
        synchronized (LIGHTS) {
            LIGHTS.put(which, new SoftReference<>(b));
        }
        return b;
    }

    /** The one the settings' small pictures have. */
    static final int FLARE = 40;

    /** Nobody holds two discs the same way: another one, and clearly not like the last. A streak has two ends. */
    static int otherFlare(int last) { return (last + 40 + (int) (Math.random() * 100)) % 360; }

    /**
     * @param flare where the lamp is, in degrees from the top. Everything else about the light follows from it.
     * @param bare the side without a print on it, where far more light comes back
     */
    private static Bitmap shine(int size, int flare, boolean bare) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        out.setHasMipMap(true);
        Canvas canvas = new Canvas(out);
        float mid = size / 2f, u = size / DESIGN;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        Bitmap colors = rainbow(flare, bare);
        BitmapShader wide = new BitmapShader(colors, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix m = new Matrix();
        m.setScale(size / (float) colors.getWidth(), size / (float) colors.getHeight());
        wide.setLocalMatrix(m);
        paint.setShader(wide);
        ring(canvas, mid, (mid - 1.6f * u + MIRROR * size) / 2, mid - 1.6f * u - MIRROR * size, WHITE, paint);

        // It breaks at every groove, and so do the colours.
        paint.setShader(null);
        paint.setBlendMode(BlendMode.DST_OUT);
        rings(canvas, mid, u, 0x30000000, paint);
        paint.setBlendMode(BlendMode.SRC_OVER);
        canvas.rotate(flare - FLARE, mid, mid);

        // The ring without music is a plain mirror: dark like the room, and bright only where it shows a lamp.
        paint.setShader(around(mid, 0.05f, 0.95f, 0.3f, 0.06f, 0.4f, 0.05f, 0.75f, 0.12f));
        ring(canvas, mid, (CLEAR + MIRROR) / 2 * size, (MIRROR - CLEAR) * size, WHITE, paint);
        // Clear plastic is flat, so it shows the window as it is.
        float w = 0.62f * CLEAR * size;
        paint.setShader(new LinearGradient(mid - w, mid - 0.58f * w, mid + w, mid + 0.58f * w,
                new int[]{0, white(0.02f), white(0.2f), white(0.24f), white(0.03f), white(0.03f), white(0.12f), white(0.1f), 0, 0},
                new float[]{0, 0.16f, 0.2f, 0.42f, 0.46f, 0.52f, 0.55f, 0.66f, 0.7f, 1}, Shader.TileMode.CLAMP));
        ring(canvas, mid, (HOLE + CLEAR) / 2 * size, (CLEAR - HOLE) * size, WHITE, paint);

        // Thin edges catch the light only where they face it, and at the other end, where it leaves the plastic.
        Shader edge = around(mid, 0.06f, 1, 0.3f, 0.05f, 0.22f, 0.08f, 0.8f, 0.12f);
        paint.setShader(edge);
        ring(canvas, mid, mid - 0.45f * u, 0.8f * u, WHITE, paint);
        ring(canvas, mid, mid - 2.1f * u, 0.45f * u, WHITE, paint);
        ring(canvas, mid, MIRROR * size, 0.45f * u, WHITE, paint);
        ring(canvas, mid, CLEAR * size, 0.6f * u, WHITE, paint);
        ring(canvas, mid, STACK * size + 0.5f * u, 0.5f * u, WHITE, paint);
        ring(canvas, mid, HOLE * size + 0.5f * u, 0.9f * u, WHITE, paint);
        // The far side of anything round shows the light the other way round.
        m.setRotate(180, mid, mid);
        m.preConcat(turned(mid));
        edge.setLocalMatrix(m);
        paint.setShader(edge);
        ring(canvas, mid, STACK * size - 0.4f * u, 0.4f * u, WHITE, paint);
        ring(canvas, mid, HOLE * size + 1.7f * u, 0.4f * u, WHITE, paint);
        return out;
    }

    private static Matrix turned(float mid) {
        Matrix up = new Matrix();
        up.setRotate(-90, mid, mid); // a sweep starts on the right
        return up;
    }

    /** White around the middle. @param at how much, at 0, 40, 75, 130, 160, 190, 220 and 260 degrees from the top */
    private static Shader around(float mid, float... at) {
        float[] degrees = {0, 40, 75, 130, 160, 190, 220, 260, 360};
        int[] colors = new int[degrees.length];
        for (int i = 0; i < degrees.length; i++) {
            colors[i] = white(at[i % at.length]);
            degrees[i] /= 360;
        }
        Shader s = new SweepGradient(mid, mid, colors, degrees);
        s.setLocalMatrix(turned(mid));
        return s;
    }

    /**
     * The grooves lie 1600 nm apart, so each colour comes back at an angle of its own. For every place on the disc this
     * adds up what two long lamps send to the eye from there. It is all soft, so a small picture will do.
     */
    private static Bitmap rainbow(int flare, boolean bare) {
        int n = 160, lamps = 26;
        float[] lx = new float[lamps], ly = new float[lamps], strong = new float[lamps];
        Random q = new Random(flare * 0x9E3779B97F4A7C15L);
        float wide = between(q, 26, 58), near = between(q, 0.22f, 0.34f), on = between(q, 0.16f, 0.34f) * (q.nextBoolean() ? 1 : -1);
        if (on < 0) near -= on;
        float beside = flare + between(q, 62, 118), slim = between(q, 12, 30), weak = between(q, 0.3f, 0.8f), high = between(q, 0.4f, 0.64f);
        for (int i = 0; i < lamps; i++) {
            boolean first = i < 19;
            float t = first ? i / 18f : (i - 19) / 6f; // along the lamp
            double way = Math.toRadians(first ? flare + wide * (t - 0.5f) : beside + slim * (t - 0.5f));
            float low = first ? near + on * t : high - 0.2f * t;
            lx[i] = (float) Math.sin(way) * low;
            ly[i] = -(float) Math.cos(way) * low;
            strong[i] = (first ? 1 : weak) * (float) Math.sin(Math.PI * (0.1 + 0.8 * t));
        }
        float bright = between(q, 0.85f, 1.2f), gain = bright * (bare ? 0.4f : 0.24f), plain = bright * (bare ? 0.06f : 0.09f);
        int[] pixels = new int[n * n];
        for (int k = 0; k < pixels.length; k++) {
            float x = (k % n + 0.5f) / n * 2 - 1, y = (k / n + 0.5f) / n * 2 - 1, far = (float) Math.sqrt(x * x + y * y);
            if (far < 1.8f * MIRROR || far > 1.03f) continue;
            float eye = (float) Math.sqrt(far * far + 9), r = 0, g = 0, b = 0;
            for (int i = 0; i < lamps; i++) {
                float hx = lx[i] - x / eye, hy = ly[i] - y / eye;
                float along = (hy * x - hx * y) / far / 0.05f, across = Math.abs(hx * x + hy * y) / far;
                if (along > 3 || along < -3) continue;
                float w = strong[i] * (float) Math.exp(-along * along);
                r += w * plain;
                g += w * plain;
                b += w * plain;
                for (int order = 1; order <= 3; order++) {
                    float at = (across * 1600 / order - 400) / 300; // 0 violet, 1 red
                    if (at < -0.1f || at > 1.1f) continue;
                    float much = w * gain / order;
                    r += much * (hump(at - 0.76f) + 0.35f * hump(at - 0.06f));
                    g += much * hump(at - 0.5f);
                    b += much * hump(at - 0.24f);
                }
            }
            // It never quite burns out.
            r = 1 - (float) Math.exp(-r);
            g = 1 - (float) Math.exp(-g);
            b = 1 - (float) Math.exp(-b);
            float a = Math.max(r, Math.max(g, b));
            if (a > 0.004f) pixels[k] = Color.argb(a, r / a, g / a, b / a);
        }
        return Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888);
    }

    private static float between(Random r, float from, float to) { return from + (to - from) * r.nextFloat(); }

    private static float hump(float x) { return Math.max(0, 1 - 11 * x * x); }

    /** Bare plastic, and the cover printed on it a little beside the middle. */
    private static void drawPrint(Canvas canvas, float size, float u, Paint print, int wear) {
        float mid = size / 2;
        Paint bare = new Paint(Paint.ANTI_ALIAS_FLAG);
        bare.setColor(0xFF4A4F57);
        canvas.drawCircle(mid, mid, mid, bare);
        float[] beside = Wear.offCentre(wear, size);
        canvas.save();
        canvas.translate(beside[0], beside[1]);
        canvas.drawCircle(mid, mid, mid - 2.1f * u, print);
        canvas.restore();
    }

    /** How far apart they are. The real ones are far too fine to see, but a hint of them is what makes it look like a CD. */
    private static final float RINGS = 1.7f;

    private static void rings(Canvas canvas, float mid, float u, int color, Paint paint) {
        for (float r = MIRROR * 2 * mid + 2 * u; r < mid - 3 * u; r += RINGS * u) ring(canvas, mid, r, 0.6f * u, color, paint);
    }

    /** What turns: the print, the rings, the edges, the maker's number, and the clear plastic around the hole. */
    private static void drawDisc(Canvas canvas, float size, float u, Paint paint) {
        float mid = size / 2, clear = CLEAR * size, mirror = MIRROR * size;
        rings(canvas, mid, u, 0x0C000000, paint);
        for (float r = mirror + 2.9f * u; r < mid - 3 * u; r += RINGS * u) ring(canvas, mid, r, 0.5f * u, 0x08FFFFFF, paint);
        // The print ends just before the plastic does, which is clear and shows the dark behind it.
        ring(canvas, mid, mid - 0.9f * u, 1.8f * u, 0xC014171B, paint);
        paint.setShader(new RadialGradient(mid, mid, mid, new int[]{0, 0, 0x24000000},
                new float[]{0, 0.955f, 1}, Shader.TileMode.CLAMP));
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(mid, mid, mid, paint);

        // A mirror in a dark room. What it shows is part of the light, as that doesn't turn.
        paint.setShader(new RadialGradient(mid, mid, mirror, new int[]{0xFF2B2E34, 0xFF2B2E34, 0xFF474B53, 0xFF33363D},
                new float[]{0, CLEAR / MIRROR, 0.93f, 1}, Shader.TileMode.CLAMP));
        ring(canvas, mid, (clear + mirror) / 2, mirror - clear, WHITE, paint);
        paint.setShader(null);
        ring(canvas, mid, mirror + 0.4f * u, 0.8f * u, 0x58000000, paint);
        // The maker's number and bar code, etched into it.
        float r = (clear + mirror) / 2;
        paint.setStrokeWidth(1.7f * u);
        paint.setColor(0x66C9CED8);
        RectF on = new RectF(mid - r, mid - r, mid + r, mid + r);
        int[] marks = {3, 1, 2, 4, 1, 1, 3, 2, 1, 2, 3, 1, 4, 1, 2, 1, 3};
        float turn = 200;
        for (int m : marks) {
            canvas.drawArc(on, turn, m * 0.55f, false, paint);
            turn += m * 0.55f + 0.9f;
        }
        paint.setStrokeWidth(1.2f * u);
        for (int m = 0; m < 12; m++) canvas.drawArc(on, 20 + m * 3.2f, m % 4 == 3 ? 0.8f : 1.9f, false, paint);

        // Clear plastic: black behind it, a bit of haze, and the ring that keeps stacked discs apart.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(WHITE); // or the shader would be see-through like the marks
        paint.setShader(new RadialGradient(mid, mid, clear, new int[]{0xFF17191D, 0xFF17191D, 0xFF131518, 0xFF16181C, 0xFF1F2227},
                new float[]{0, HOLE / CLEAR, 0.6f, 0.94f, 1}, Shader.TileMode.CLAMP));
        canvas.drawCircle(mid, mid, clear, paint);
        paint.setShader(null);
        paint.setColor(0xFF000000);
        canvas.drawCircle(mid, mid, HOLE * size, paint);
    }

    /** The light on the side that is all mirror: more of it, and far more colourful. */
    static Bitmap mirrorShine(int size, int flare) { return light(size, flare, true); }

    /** What a laser reads: a mirror that is a little duller as far as there is music on it. */
    static Bitmap back(int size, int wear) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        float mid = size / 2f, u = size / DESIGN;
        int[] tones = {0xFF565B68, 0xFF5B596A, 0xFF515D65, 0xFF605C55}; // each factory's own
        int tone = tones[Math.floorMod(wear >> 3, tones.length)];
        int dull = Color.rgb((Color.red(tone) + 38) / 2, (Color.green(tone) + 41) / 2, (Color.blue(tone) + 48) / 2);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new RadialGradient(mid, mid, mid, new int[]{tone, tone, dull, tone},
                new float[]{0, 0.4f, 0.8f, 1}, Shader.TileMode.CLAMP));
        canvas.drawCircle(mid, mid, mid, paint);
        paint.setShader(null);
        float music = mid * (0.72f + 0.2f * Math.floorMod(wear >> 6, 97) / 96f);
        ring(canvas, mid, (music + MIRROR * size) / 2, music - MIRROR * size, 0x2E1B2030, paint);
        ring(canvas, mid, music, 0.5f * u, 0x30FFFFFF, paint);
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
