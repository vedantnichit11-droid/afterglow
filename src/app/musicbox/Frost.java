package app.musicbox;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Random;

/**
 * Ice on a window: fine white grains that lie thickest at the edge, a haze under them, and a few feathers of crystals
 * out of the corners. Takes a while to draw.
 */
final class Frost {
    private static final int ICE = 0xFFFFFFFF, TINT = 0xFFF0F6FF;
    /** How big the pieces are that it is shown in, in dp. Those without any frost are left out. */
    private static final int PIECE = 20;
    /** How far it reaches: along the edge from the corners, as a share of the picture's sides, and in from the sides in dp. */
    static final float CORNER_W = 0.76f, CORNER_H = 0.22f, SIDE = 54;

    private final Random random;
    private final Canvas canvas;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final float d, w, h;
    private final float[] waves = new float[8];

    private Frost(Canvas canvas, float w, float h, float d, long seed) {
        this.canvas = canvas;
        this.w = w;
        this.h = h;
        this.d = d;
        random = new Random(seed);
        for (int i = 0; i < waves.length; i++) waves[i] = random.nextFloat() * 6.28f;
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    /** The picture in pieces, each of whose corners appears in its time. */
    private float[] at, from;
    private float[] when;
    private int[] tints;
    private short[] order;
    private Shader ice;
    private boolean done;

    /** @param right turned round for that side of the screen. It takes a while. */
    static Frost make(int w, int h, float d, long seed, boolean right) {
        // Only how thick it is, not a colour: that takes a quarter of the memory.
        Bitmap b = Bitmap.createBitmap((w + 1) / 2, h, Bitmap.Config.ALPHA_8);
        Frost f = new Frost(new Canvas(b), b.getWidth(), h, d, seed);
        f.haze();
        f.grains();
        f.crystals();
        b.prepareToDraw(); // brings it to the graphics chip before it is needed
        f.ice = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        ByteBuffer ice = ByteBuffer.allocate(b.getByteCount());
        b.copyPixelsToBuffer(ice);
        f.cut(right ? w : 0, right ? -1 : 1, ice.array(), b.getRowBytes());
        return f;
    }

    private void cut(float edge, int side, byte[] ice, int row) {
        int piece = Math.round(PIECE * d);
        int cols = (int) Math.ceil(w / (float) piece), rows = (int) Math.ceil(h / (float) piece), n = (cols + 1) * (rows + 1);
        at = new float[2 * n];
        from = new float[2 * n];
        when = new float[n];
        tints = new int[n];
        short[] all = new short[cols * rows * 6];
        int k = 0;
        for (int j = 0; j <= rows; j++) {
            for (int i = 0; i <= cols; i++) {
                int v = j * (cols + 1) + i;
                float x = Math.min(w, i * piece), y = Math.min(h, j * piece), up = Math.min(y, h - y);
                from[2 * v] = x;
                from[2 * v + 1] = y;
                at[2 * v] = edge + side * x;
                at[2 * v + 1] = y;
                // Out of the corners first, then in from the sides.
                when[v] = Math.min((float) Math.hypot(x / w, up / (h * 0.25f)), 0.45f + 0.55f * x / (SIDE * d));
                if (i == cols || j == rows || !isAny(ice, row, (int) x, (int) y, (int) Math.min(w, x + piece), (int) Math.min(h, y + piece))) continue;
                int below = v + cols + 1;
                for (int c : new int[]{v, v + 1, below, below, v + 1, below + 1}) all[k++] = (short) c;
            }
        }
        order = Arrays.copyOf(all, k);
    }

    private static boolean isAny(byte[] ice, int row, int left, int top, int right, int bottom) {
        for (int y = top; y < bottom; y++) for (int x = left; x < right; x++) if ((ice[y * row + x] & 0xFF) > 7) return true;
        return false;
    }

    /** @param share 0..1 */
    void grow(float share) {
        done = share >= 1;
        for (int v = 0; v < when.length; v++) {
            float a = Math.max(0, Math.min(1, (share * 1.75f - when[v]) / 0.35f + 0.1f * share));
            tints[v] = Math.round(255 * a * a * (3 - 2 * a)) << 24 | TINT & 0xFFFFFF;
        }
    }

    /** @param p its alpha counts */
    void draw(Canvas to, Paint p) {
        p.setShader(ice);
        // Once it is all there every corner looks the same, and leaving that out saves work for each point of it.
        p.setColor(p.getAlpha() << 24 | (done ? TINT : ICE) & 0xFFFFFF);
        to.drawVertices(Canvas.VertexMode.TRIANGLES, at.length, at, 0, from, 0, done ? null : tints, 0, order, 0, order.length, p);
    }

    /** How much frost there is at a place, 0..1. Its end isn't straight. */
    private float amount(float x, float y) {
        float up = Math.min(y, h - y);
        float uneven = 1 + 0.2f * wave(y / d, 0.043f, 0) + 0.14f * wave(y / d, 0.117f, 1);
        // Seen from the corner its end goes in and out as well. By direction, or it would lie in stripes.
        float cx = x / (w * CORNER_W), cy = up / (h * CORNER_H), round = (float) Math.atan2(cy, cx) + (y > h / 2 ? 9 : 0);
        float corner = 1 - (float) Math.hypot(cx, cy) / (1 + 0.13f * wave(round, 5.2f, 2) + 0.08f * wave(round, 13, 1));
        float side = 0.72f * (1 - x / (SIDE * 0.72f * d * uneven));
        float top = 0.6f * (1 - up / (26 * d * (1 + 0.3f * wave(x / d, 0.06f, 3))));
        return Math.max(0, Math.max(corner, Math.max(side, top)));
    }

    private float wave(float at, float often, int which) { return (float) Math.sin(at * often + waves[which] + 1.3 * Math.sin(at * often * 0.37 + waves[which + 4])); }

    private void haze() {
        int step = 8, cols = (int) Math.ceil(w / step), rows = (int) Math.ceil(h / step);
        int[] soft = new int[cols * rows];
        for (int j = 0; j < rows; j++) {
            for (int i = 0; i < cols; i++) {
                float a = amount((i + 0.5f) * step, (j + 0.5f) * step);
                soft[j * cols + i] = Scheme.alpha(ICE, Math.round(82 * a * a));
            }
        }
        canvas.drawBitmap(Bitmap.createBitmap(soft, cols, rows, Bitmap.Config.ARGB_8888), null, new RectF(0, 0, cols * step, rows * step), paint);
    }

    /** Most are as fine as dust. Some are bigger, and those lie apart. */
    private void grains() {
        int tries = Math.round(w * h / (d * d) / 6);
        for (int i = 0; i < tries; i++) {
            float x = random.nextFloat() * w, y = random.nextFloat() * h, a = amount(x, y);
            if (a == 0 || random.nextFloat() > 0.06f + 1.15f * a) continue;
            float kind = random.nextFloat();
            paint.setStrokeWidth(d * (kind < 0.8f ? 0.5f + 0.5f * random.nextFloat() : kind < 0.97f ? 1.1f + 0.7f * random.nextFloat() : 1.9f + 0.9f * random.nextFloat()));
            paint.setColor(Scheme.alpha(0xFFFFFFFF, Math.round((70 + 150 * random.nextFloat()) * Math.min(1, 0.4f + a))));
            canvas.drawPoint(x, y, paint);
        }
    }

    private void crystals() {
        for (int end = 0; end < 2; end++) {
            float y = end == 0 ? -2 * d : h + 2 * d;
            int turn = end == 0 ? 1 : -1;
            for (int i = 0; i < 4; i++) {
                float angle = 12 + i * 22 + 10 * (random.nextFloat() - 0.5f);
                feather(-2 * d, y, turn * angle, d * (62 + 62 * random.nextFloat()), 0);
            }
        }
        // Little ones along the side, not everywhere.
        for (float y = h * 0.13f; y < h * 0.87f; y += d * (14 + 96 * random.nextFloat() * random.nextFloat() + 14 * random.nextFloat())) {
            feather(-d, y, 110 * (random.nextFloat() - 0.5f), d * (8 + 30 * random.nextFloat() * random.nextFloat()), 1);
        }
    }

    /** A stem that bends a little, with twigs at 60 degrees as ice has them, which have twigs too. */
    private void feather(float x, float y, float degrees, float length, int depth) {
        float gap = d * (depth == 0 ? 5.5f : 3.6f), bend = (random.nextFloat() - 0.5f) * (depth == 0 ? 2.4f : 3);
        int n = Math.max(1, Math.round(length / gap));
        for (int i = 0; i < n; i++) {
            float left = 1 - i / (float) n;
            double a = Math.toRadians(degrees);
            float bx = x + (float) Math.cos(a) * gap, by = y + (float) Math.sin(a) * gap;
            paint.setStrokeWidth(d * (depth == 0 ? 0.4f + 0.6f * left : 0.35f + 0.25f * left));
            paint.setColor(Scheme.alpha(ICE, Math.round((depth == 0 ? 170 : depth == 1 ? 125 : 85) * (0.25f + 0.75f * left))));
            canvas.drawLine(x, y, bx, by, paint);
            x = bx;
            y = by;
            degrees += bend;
            if (depth == 2 || i == 0) continue;
            float twig = Math.min(length * 0.3f, 4 * d + i * gap * 0.22f) * Math.min(1, left * 2.2f) * (0.5f + 0.7f * random.nextFloat());
            if (twig < gap * 0.6f) continue;
            feather(x, y, degrees + 58, twig, depth + 1);
            feather(x, y, degrees - 58, twig, depth + 1);
        }
    }
}
