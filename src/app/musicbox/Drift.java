package app.musicbox;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Shader;

import java.util.Arrays;
import java.util.Random;

/**
 * Snow that lies on something: the ground, a cover, a button. It is a strip of columns that grow where flakes land.
 * Drawn as one mesh, so that the phone has no shape to work out for each picture. Its white is a soft one, with grains
 * of a light grey in it: without those it looks like paper.
 */
final class Drift {
    private static final int ROWS = 4;
    private static final int LIT = 0xFFEDEDEC, SHADED = 0xFFDCDCDE;
    /** How big a grain is, in dp. */
    private static final float GRAIN = 0.85f;
    private static Shader powder;

    private final float d, step;
    private final boolean ground;
    /** All in pixels: how high it is, how high it looks while it settles, and how high it can get. */
    private float[] lies = {}, looks = {}, most = {}, under = {};
    private float[] mesh = {}, grain = {}, hangs = {};
    private int[] colors = {};
    private short[] order = {};
    private float left, top, wide;
    private boolean changed = true;

    /** @param ground lies in hills, and is as deep as the screen allows */
    Drift(float density, boolean ground) {
        d = density;
        this.ground = ground;
        step = (ground ? 4 : 3) * d;
    }

    /**
     * @param radius of the corners of what it lies on
     * @param highest in dp
     */
    void shape(float width, float radius, float highest, Random random) {
        if (width == wide || width <= 0) return;
        wide = width;
        int n = (int) Math.ceil(width / step) + 1;
        lies = new float[n];
        looks = new float[n];
        most = new float[n];
        under = new float[n];
        hangs = new float[n];
        double a = random.nextDouble() * 6;
        for (int i = 0; i < n; i++) {
            float x = Math.min(width, i * step), end = Math.min(x, width - x);
            if (ground) { // higher towards the sides, where the wind leaves it
                double side = Math.abs(2 * x / width - 1);
                most[i] = (float) (highest * d * (0.55 + 0.27 * side * side + 0.11 * Math.sin(a + i * 0.075) + 0.07 * Math.sin(2.3 * a + i * 0.19)));
            } else {
                // Nothing stays where it gets steep.
                float on = Math.min(1, Math.max(0, (end - 0.16f * radius) / (11 * d)));
                most[i] = (float) (highest * d * (0.8 + 0.13 * Math.sin(a + i * 0.09) + 0.07 * Math.sin(3 * a + i * 0.21))) * (float) Math.sqrt(on * (2 - on));
                hangs[i] = d * (float) (2.6 + 1.1 * Math.sin(2 * a + i * 0.11) + 0.6 * Math.sin(a + i * 0.27)) * on;
                float in = Math.max(0, radius - end);
                under[i] = radius - (float) Math.sqrt(Math.max(0, radius * radius - in * in));
            }
        }
        mesh = new float[n * ROWS * 2];
        grain = new float[n * ROWS * 2];
        colors = new int[n * ROWS];
        order = new short[(n - 1) * (ROWS - 1) * 6];
        for (int i = 0, k = 0; i + 1 < n; i++) {
            for (int r = 0; r + 1 < ROWS; r++) {
                int p = i * ROWS + r, q = p + ROWS;
                for (int v : new int[]{p, q, p + 1, p + 1, q, q + 1}) order[k++] = (short) v;
            }
        }
        changed = true;
    }

    /** @param y of the upper edge of what it lies on */
    void place(float x, float y) {
        if (x == left && y == top) return;
        left = x;
        top = y;
        changed = true;
    }

    boolean isUnder(float x) { return x > left && x < left + wide && lies.length > 0 && most[column(x)] > 0; }

    /** Where a flake that comes down here hits it. */
    float surface(float x) {
        if (lies.length == 0) return top;
        int i = column(x);
        return top + under[i] - looks[i];
    }

    float top() { return top; }

    float left() { return left; }

    float width() { return wide; }

    private int column(float x) { return Math.max(0, Math.min(lies.length - 1, Math.round((x - left) / step))); }

    /** It spreads out where it lands. The higher it lies already, the less it adds. */
    void land(float x, float much) {
        if (lies.length == 0) return;
        int mid = column(x), far = ground ? 5 : 4;
        for (int k = -far; k <= far; k++) {
            int i = mid + k;
            if (i < 0 || i >= lies.length || most[i] <= 0) continue;
            float room = Math.max(0, 1 - lies[i] / most[i]);
            lies[i] += much * d * d / step * (1 + (float) Math.cos(Math.PI * k / (far + 1))) / (2 * far + 2) * (float) Math.sqrt(room);
        }
    }

    void fill(float share) { for (int i = 0; i < lies.length; i++) lies[i] = looks[i] = most[i] * share; changed = true; }

    boolean isEmpty() {
        for (float h : lies) if (h > d) return false;
        return true;
    }

    /** @return whether it still settles */
    boolean settle(float seconds) {
        float by = 1 - (float) Math.exp(-seconds * 3.5f), away = 0;
        for (int i = 0; i < lies.length; i++) {
            float to = lies[i];
            if (i > 0 && i + 1 < lies.length && most[i] > 0) to = 0.5f * to + 0.25f * (lies[i - 1] + lies[i + 1]);
            float move = Math.min(to, most[i]) - looks[i];
            looks[i] += move * by;
            away = Math.max(away, Math.abs(move));
        }
        if (away > 0.05f) changed = true;
        return away > 0.05f;
    }

    void draw(Canvas canvas, Paint paint) {
        int n = lies.length;
        if (n < 2) return;
        if (changed) build(n);
        if (powder == null) powder = powder();
        paint.setShader(powder);
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, mesh.length, mesh, 0, grain, 0, colors, 0, order, 0, order.length, paint);
    }

    private void build(int n) {
        changed = false;
        float soft = 0.8f;
        for (int i = 0, v = 0; i < n; i++) {
            float x = left + Math.min(wide, i * step), h = looks[i], y = top + under[i], up = y - h;
            int seen = h < 0.4f ? 0xFFFFFF : 0xFFFFFFFF;
            // A little of it hangs over the edge, the more the higher it is.
            float bottom = ground ? y + 2 : y + hangs[i] * Math.min(1, h / (5 * d));
            put(v++, x, up - soft, 0xFFFFFF);
            put(v++, x, up + soft, seen);
            put(v++, x, bottom - soft, seen);
            put(v++, x, bottom + soft, 0xFFFFFF);
        }
    }

    private void put(int v, float x, float y, int color) {
        mesh[2 * v] = x;
        mesh[2 * v + 1] = y;
        // The grains keep to what they lie on, wherever that goes.
        grain[2 * v] = (x - left) / (GRAIN * d) + (ground ? 0 : 90);
        grain[2 * v + 1] = (y - top) / (GRAIN * d) + 100;
        colors[v] = color;
    }

    /** Patches of light grey that go over into the white grain by grain. */
    private static Shader powder() {
        int w = 480, h = 128;
        int[] all = new int[w * h];
        Random random = new Random(12);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double patch = Math.sin(x * 0.021 + 1.6 * Math.sin(y * 0.035 + 1)) + 0.7 * Math.sin(x * 0.047 - y * 0.05 + 2) + 0.45 * Math.sin(x * 0.011 + y * 0.09);
                double grey = 0.5 + 0.42 * patch - 0.22, grain = 0.5 + 0.62 * (random.nextDouble() - 0.5) + 0.25 * (random.nextDouble() - 0.5);
                double much = Math.max(0, Math.min(1, (grey - grain) * 3.2 + 0.5));
                all[y * w + x] = mix((float) much);
            }
        }
        BitmapShader s = new BitmapShader(Bitmap.createBitmap(all, w, h, Bitmap.Config.ARGB_8888), Shader.TileMode.MIRROR, Shader.TileMode.MIRROR);
        s.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        return s;
    }

    private static int mix(float shade) {
        int r = Math.round(Color.red(LIT) + (Color.red(SHADED) - Color.red(LIT)) * shade);
        int g = Math.round(Color.green(LIT) + (Color.green(SHADED) - Color.green(LIT)) * shade);
        int b = Math.round(Color.blue(LIT) + (Color.blue(SHADED) - Color.blue(LIT)) * shade);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }
}
