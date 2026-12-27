package app.musicbox;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.View;
import android.view.ViewParent;
import android.view.animation.AnimationUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.function.BooleanSupplier;

/**
 * A window in winter, during a Christmas song. Behind everything else snow falls, and stays lying at the bottom and on
 * whatever has an upper edge. In front, on {@link #glass}, frost grows in from the sides, and flakes pass so near that
 * they are blurred. It falls to where down really is, however the phone is held.
 *
 * <p>All of this moves in every picture the screen shows, so it has to be cheap: each layer is one mesh, nothing is
 * created while it runs, and no shape has to be worked out.
 */
final class SnowView extends View {
    private static final int MOST = 120, CLOSE = 7, STARS = 8;
    /** How high the snow on the ground gets, and what a flake brings, there and elsewhere. */
    private static final float DEEP = 58, FLAKE = 105, FLAKE_ON_THINGS = 22, HIGH_ON_THINGS = 10;
    /** The pictures of flakes, side by side: two crumbs, a star, and one out of focus. */
    private static final int CELL = 48, CRUMB = 0, STAR = 2, BLURRED = 3;

    private final float d = getResources().getDisplayMetrics().density;
    private final Random random = new Random();
    private final Paint plain = new Paint(), textured = new Paint(Paint.FILTER_BITMAP_FLAG), icy = new Paint(0); // the frost is shown as big as it is
    private final boolean moves;

    /** Flakes: where, how near (0..1), where in their swaying, and whether they are there at all. The last are close. */
    private static final int ALL = MOST + CLOSE;
    private final float[] x = new float[ALL], y = new float[ALL], near = new float[ALL], sway = new float[ALL];
    private final boolean[] there = new boolean[ALL];
    private final float[] corners = new float[ALL * 8], cells = new float[ALL * 8];
    private final int[] tints = new int[ALL * 4];
    private static final short[] QUADS = new short[ALL * 6];

    static {
        for (int i = 0, k = 0; i < ALL; i++) for (int v : new int[]{0, 1, 2, 2, 1, 3}) QUADS[k++] = (short) (4 * i + v);
    }

    private final Drift ground;
    /** Things that snow stays on. */
    private final List<Ledge> ledges = new ArrayList<>();
    private Frost[] sides;
    private float grown;
    private int making;

    /** How much of it all there is, 0..1. */
    private float share;
    private boolean on, falling, visible;
    private ValueAnimator change, frosting;
    private long steppedAt;
    private boolean stepping;
    private float wait, closeWait, restless;
    private final Runnable step = this::step;

    /** To the right, in dp a second. */
    private float wind, lean, time;
    private boolean feeling;
    private final SensorEventListener held = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent e) { lean = Math.max(-0.75f, Math.min(0.75f, -e.values[0] / SensorManager.GRAVITY_EARTH)); }

        @Override public void onAccuracyChanged(Sensor s, int accuracy) {}
    };

    /** Belongs in front of everything that is to be seen through the window. */
    final View glass;

    private static final class Ledge {
        final View view;
        final float radius;
        final BooleanSupplier still;
        final Drift snow;
        final int layer;

        Ledge(View view, float radius, BooleanSupplier still, Drift snow, int layer) {
            this.view = view;
            this.radius = radius;
            this.still = still;
            this.snow = snow;
            this.layer = layer;
        }
    }

    /** @param moves false leaves out what falls */
    SnowView(Context c, boolean moves) {
        super(c);
        this.moves = moves;
        ground = new Drift(d, true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        glass = new View(c) {
            @Override protected void onDraw(Canvas canvas) {
                if (share == 0) return;
                drawLedges(canvas, FRONT);
                drawFlakes(canvas, MOST, ALL);
                if (sides == null || grown == 0) return;
                icy.setAlpha(Math.round(255 * share));
                for (Frost f : sides) f.draw(canvas, icy);
            }
        };
        glass.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        show(false);
    }

    /**
     * Snow will lie on top of this.
     * @param still false while it moves or is touched, which shakes the snow off
     * @param layer BEHIND or in FRONT of the box, or ITSELF if somebody else draws it
     * @return the snow
     */
    Drift addLedge(View v, float radius, BooleanSupplier still, int layer) {
        Drift snow = new Drift(d, false);
        ledges.add(new Ledge(v, radius, still, snow, layer));
        return snow;
    }

    static final int BEHIND = 0, FRONT = 1, ITSELF = 2;

    private void drawLedges(Canvas canvas, int layer) {
        plain.setAlpha(Math.round(255 * share));
        for (int k = 0; k < ledges.size(); k++) if (ledges.get(k).layer == layer) ledges.get(k).snow.draw(canvas, plain);
    }

    float share() { return share; }

    private void show(boolean to) {
        setVisibility(to ? VISIBLE : GONE);
        glass.setVisibility(to ? VISIBLE : GONE);
    }

    void redraw() {
        invalidate();
        glass.invalidate();
    }

    /** @param another the song has just begun: then all of it goes away, and begins anew */
    void setOn(boolean to, boolean another) {
        if (on == to && !(to && another)) return;
        on = to;
        if (on && share == 0) appear();
        else fade(0, on ? 450 : 1_100, on ? this::appear : this::end);
        wake();
    }

    private void appear() {
        show(true);
        begin();
        fade(1, 900, () -> {});
        wake();
    }

    private void fade(float to, long ms, Runnable then) {
        if (change != null) change.cancel();
        change = ValueAnimator.ofFloat(share, to);
        change.setDuration(ms);
        change.setInterpolator(Motion.SOFT);
        change.addUpdateListener(a -> {
            share = (float) a.getAnimatedValue();
            redraw();
            if (a.getAnimatedFraction() == 1) then.run();
        });
        change.start();
    }

    /** Only with the music. What is in the air still comes down. */
    void setFalling(boolean to) {
        if (falling == to) return;
        falling = to;
        wake();
    }

    private void begin() {
        making++; // the frost of the last song is gone
        sides = null;
        grown = 0;
        if (frosting != null) frosting.cancel();
        Arrays.fill(there, false);
        closeWait = 1.5f;
        wait = 0;
        int w = getWidth(), h = getHeight();
        if (w == 0) return; // the first time it hasn't got its size yet
        for (int i = 0; moves && i < 36; i++) start(i, random.nextFloat() * 0.8f); // it was snowing already
        ground.shape(w, 0, DEEP, random);
        ground.place(0, h);
        ground.fill(moves ? 0 : 0.35f);
        placeLedges();
        for (Ledge l : ledges) l.snow.fill(moves ? 0 : 0.6f);
        makeFrost(making, w, h);
    }

    private void end() {
        feel(false);
        making++;
        sides = null;
        grown = 0;
        if (frosting != null) frosting.cancel();
        Arrays.fill(there, false);
        show(false);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (!on) return;
        begin();
        wake();
    }

    private void makeFrost(int made, int w, int h) {
        long seed = random.nextLong();
        new Thread(() -> {
            Frost[] all = {Frost.make(w, h, d, seed, false), Frost.make(w, h, d, seed + 1, true)};
            post(() -> {
                if (made != making) return;
                sides = all;
                if (frosting != null) frosting.cancel();
                frosting = ValueAnimator.ofFloat(0, 1);
                frosting.setDuration(moves ? 5_000 : 1);
                frosting.setInterpolator(Motion.SOFT);
                frosting.addUpdateListener(a -> {
                    grown = (float) a.getAnimatedValue();
                    for (Frost f : all) f.grow(grown);
                    glass.invalidate();
                });
                frosting.start();
            });
        }, "frost").start();
    }

    // ---- falling ----

    @Override public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        visible = isVisible;
        wake();
    }

    private void wake() {
        boolean go = moves && visible && (on || share > 0);
        feel(go);
        if (!go || stepping) return;
        stepping = true;
        steppedAt = AnimationUtils.currentAnimationTimeMillis();
        postOnAnimation(step);
    }

    /** Once for each picture of the screen: at any other pace it would judder. */
    private void step() {
        long at = AnimationUtils.currentAnimationTimeMillis();
        boolean more = advance(Math.max(0, Math.min(0.1f, (at - steppedAt) / 1000f)));
        steppedAt = at;
        redraw();
        stepping = more && visible && (on || share > 0);
        if (stepping) postOnAnimation(step);
        else feel(false);
    }

    /** Which way the phone is held, only while something falls. */
    private void feel(boolean to) {
        if (feeling == to) return;
        SensorManager sensors = getContext().getSystemService(SensorManager.class);
        if (sensors == null) return;
        feeling = to;
        if (to) sensors.registerListener(held, sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), SensorManager.SENSOR_DELAY_UI);
        else sensors.unregisterListener(held);
    }

    /** @return whether anything still moves */
    boolean advance(float seconds) {
        float w = getWidth(), h = getHeight();
        if (w == 0) return falling;
        time += seconds;
        restless -= seconds;
        float gust = 6 * (float) Math.sin(time * 0.23f) + 5 * (float) Math.sin(time * 0.61f + 1);
        wind += (lean * 95 + gust - wind) * Math.min(1, seconds * 1.6f);
        placeLedges();

        int air = 0, close = 0;
        for (int i = 0; i < ALL; i++) {
            if (!there[i]) continue;
            float n = near[i];
            if (i >= MOST) { // right before your eyes, and past them
                close++;
                sway[i] += seconds * 0.8f;
                y[i] += seconds * d * (75 + 85 * n);
                x[i] = round(x[i] + seconds * d * (wind * 2.1f + 16 * (float) Math.sin(sway[i])), w);
                if (y[i] > h + 30 * d) there[i] = false;
                continue;
            }
            air++;
            sway[i] += seconds * (0.7f + 0.9f * n);
            float was = y[i];
            y[i] += seconds * d * (32 + 48 * n);
            x[i] = round(x[i] + seconds * d * wind * (0.45f + 0.75f * n), w);
            float px = x[i] + swing(i);
            if (n > 0.3f && landsOnThing(px, was, y[i], n) || y[i] >= ground.surface(px)) {
                if (there[i] && y[i] >= ground.surface(px)) ground.land(px, FLAKE * (0.4f + n));
                there[i] = false;
            }
        }
        if (falling && on) {
            wait -= seconds;
            if (wait <= 0 && air < MOST - 14) { // the rest is for what is shaken off
                int i = free(0, MOST);
                if (i >= 0) start(i, 0);
                wait = 0.12f * (0.4f + 1.2f * random.nextFloat());
            }
            closeWait -= seconds;
            if (closeWait <= 0) {
                int i = free(MOST, ALL);
                if (i >= 0) {
                    start(i, 0);
                    y[i] = -30 * d;
                }
                closeWait = 0.6f + 1.2f * random.nextFloat();
            }
        }
        boolean settling = ground.settle(seconds);
        for (Ledge l : ledges) settling |= l.snow.settle(seconds);
        return falling || settling || air + close > 0 || isShaken() || restless > 0;
    }

    private int free(int from, int to) {
        for (int i = from; i < to; i++) if (!there[i]) return i;
        return -1;
    }

    /** @param down how far, as a share of the screen */
    private void start(int i, float down) {
        there[i] = true;
        near[i] = random.nextFloat();
        x[i] = random.nextFloat() * getWidth();
        y[i] = down * getHeight() - 8 * d;
        sway[i] = random.nextFloat() * 6.28f;
    }

    private float swing(int i) { return (float) Math.sin(sway[i]) * d * (4 + 9 * near[i]); }

    /** What the wind blows out on one side comes in on the other. */
    private float round(float at, float w) {
        float over = 30 * d;
        return at < -over ? at + w + 2 * over : at > w + over ? at - w - 2 * over : at;
    }

    // ---- lying on things ----

    private boolean landsOnThing(float px, float was, float now, float n) {
        for (int k = 0; k < ledges.size(); k++) {
            Ledge l = ledges.get(k);
            if (!l.snow.isUnder(px) || !l.still.getAsBoolean()) continue;
            float at = l.snow.surface(px);
            if (was > at || now < at) continue;
            l.snow.land(px, FLAKE_ON_THINGS * (0.4f + n));
            return true;
        }
        return false;
    }

    /** The box may have moved, or somebody touched it. */
    void follow() {
        if (share == 0) return;
        restless = 0.7f; // what a touch sets off begins a moment later
        placeLedges();
        redraw();
        wake();
    }

    /** @return whether something moves that snow lies on */
    private boolean isShaken() {
        for (int k = 0; k < ledges.size(); k++) if (!ledges.get(k).still.getAsBoolean() && !ledges.get(k).snow.isEmpty()) return true;
        return false;
    }

    private void placeLedges() {
        ViewParent root = getParent();
        for (int k = 0; k < ledges.size(); k++) {
            Ledge l = ledges.get(k);
            float px = 0, py = 0;
            for (View v = l.view; v != null && v != root; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
                px += v.getX();
                py += v.getY();
            }
            if (l.view.getWidth() == 0) continue;
            l.snow.shape(l.view.getWidth(), l.radius, HIGH_ON_THINGS, random);
            if (!l.still.getAsBoolean()) {
                shakeOff(l.snow);
                continue;
            }
            l.snow.place(px, py);
        }
    }

    /** It falls down from there. */
    private void shakeOff(Drift snow) {
        if (snow.isEmpty()) return;
        for (int k = 0; k < 14; k++) {
            int i = free(0, MOST);
            if (i < 0) break;
            start(i, 0);
            x[i] = snow.left() + (0.08f + 0.84f * random.nextFloat()) * snow.width();
            y[i] = snow.surface(x[i]) + 3 * d + random.nextFloat() * 5 * d;
            near[i] = 0.5f + 0.5f * near[i];
        }
        snow.fill(0);
    }

    // ---- drawing ----

    @Override protected void onDraw(Canvas canvas) {
        if (share == 0) return;
        drawFlakes(canvas, 0, MOST);
        drawLedges(canvas, BEHIND);
        ground.draw(canvas, plain);
    }

    private void drawFlakes(Canvas canvas, int from, int to) {
        if (textured.getShader() == null) textured.setShader(new BitmapShader(flakes(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        int n = 0;
        for (int i = from; i < to; i++) {
            if (!there[i]) continue;
            float s = near[i];
            if (i >= MOST) quad(from + n++, x[i], y[i], d * (7 + 12 * s), 0, BLURRED, share * (0.5f - 0.27f * s)); // the nearer, the more blurred
            else if (i < STARS && s > 0.5f) quad(from + n++, x[i] + swing(i), y[i], d * (3 + 2.6f * s), sway[i] * 0.5f, STAR, share * 0.95f);
            else quad(from + n++, x[i] + swing(i), y[i], d * (0.75f + 1.75f * s * s), sway[i], CRUMB + i % 2, share * (0.5f + 0.5f * s));
        }
        if (n == 0) return;
        // As white as the picture, only more or less see-through.
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, n * 8, corners, from * 8, cells, from * 8, tints, from * 4, QUADS, 0, n * 6, textured);
    }

    private void quad(int at, float cx, float cy, float r, float turn, int cell, float alpha) {
        float c = turn == 0 ? r : r * (float) Math.cos(turn), s = turn == 0 ? 0 : r * (float) Math.sin(turn);
        int p = at * 8;
        corners[p] = cx - c + s;
        corners[p + 1] = cy - s - c;
        corners[p + 2] = cx + c + s;
        corners[p + 3] = cy + s - c;
        corners[p + 4] = cx - c - s;
        corners[p + 5] = cy - s + c;
        corners[p + 6] = cx + c - s;
        corners[p + 7] = cy + s + c;
        float l = cell * CELL + 0.5f, e = l + CELL - 1;
        cells[p] = cells[p + 4] = l;
        cells[p + 2] = cells[p + 6] = e;
        cells[p + 1] = cells[p + 3] = 0.5f;
        cells[p + 5] = cells[p + 7] = CELL - 0.5f;
        int tint = Math.round(255 * Math.min(1, alpha)) << 24 | 0xFFFFFF;
        for (int v = 0; v < 4; v++) tints[at * 4 + v] = tint;
    }

    private static Bitmap flakes() {
        Bitmap b = Bitmap.createBitmap(4 * CELL, CELL, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFFFFFFF);
        float mid = CELL / 2f;
        Random random = new Random(5);
        for (int k = 0; k < 2; k++) { // a few grains that stick together, with a soft edge
            for (int i = 0; i < 9; i++) {
                double a = i * 0.7 + random.nextDouble() * 0.4;
                float away = i == 0 ? 0 : CELL * (0.1f + 0.09f * random.nextFloat()), r = CELL * (0.24f + 0.05f * random.nextFloat());
                float gx = k * CELL + mid + away * (float) Math.cos(a) * (k == 0 ? 1 : 0.7f), gy = mid + away * (float) Math.sin(a);
                p.setShader(new RadialGradient(gx, gy, r, new int[]{0xFFFFFFFF, 0xFFFFFFFF, 0x00FFFFFF}, new float[]{0, 0.62f, 1}, Shader.TileMode.CLAMP));
                c.drawCircle(gx, gy, r, p);
            }
        }
        p.setShader(null);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(CELL * 0.095f);
        float r = CELL * 0.42f;
        c.save();
        c.translate(STAR * CELL + mid, mid);
        for (int k = 0; k < 6; k++) { // six arms, each with two little ones
            c.drawLine(0, 0, r, 0, p);
            for (int side = -1; side <= 1; side += 2) c.drawLine(r * 0.56f, 0, r * 0.8f, side * r * 0.3f, p);
            c.rotate(60);
        }
        c.restore();
        float at = BLURRED * CELL + mid;
        p.setShader(new RadialGradient(at, mid, mid - 1, new int[]{0xFFFFFFFF, 0xE6FFFFFF, 0x66FFFFFF, 0x00FFFFFF}, new float[]{0, 0.45f, 0.72f, 1}, Shader.TileMode.CLAMP));
        c.drawCircle(at, mid, mid - 1, p);
        return b;
    }
}
