package app.musicbox;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/** How the box comes out of the dark, once the screen is on. Nothing leaves its place for it. */
final class Entrance {
    static final int GLOW = 0, LIGHT = 1, TURN = 2, OFF = 3;
    static final String[] NAMES = {"Glow", "Light", "Turn", "Off"};
    private static final int[] LONG_MS = {360, 360, 360, 0};

    /** Most phones have their power button at the right edge, about here. The light comes from there. */
    private static final float BUTTON_Y = 0.4f;

    /** Covers everything, black, for as long as nothing may be seen. */
    final View dark;
    private final BoxView box;
    private final View[] around;
    private final Paint black = new Paint(), rim = new Paint(), dead = new Paint();
    private final Matrix place = new Matrix();
    private Shader hole, light;
    private int lightOf;
    private int kind, coming;
    /** Since it began, or less than 0 while it is all dark. */
    private float ms = Float.MAX_VALUE;
    private ValueAnimator run;

    /** @param around what else is on the screen, in the order in which it comes; may have nulls */
    Entrance(Context c, BoxView box, View... around) {
        this.box = box;
        this.around = around;
        dark = new View(c) {
            @Override protected void onDraw(Canvas canvas) { Entrance.this.draw(canvas, getWidth(), getHeight()); }
        };
        dark.setVisibility(View.INVISIBLE);
        rim.setBlendMode(BlendMode.PLUS);
        rim.setDither(true);
        black.setDither(true);
    }

    /** All dark, but everything is drawn behind it, so that nothing has to be made ready once it moves. */
    void hold(int next) {
        end();
        coming = next;
        ms = -1;
        dark.setVisibility(View.VISIBLE);
        dark.invalidate();
    }

    boolean isHeld() { return ms < 0; }
    boolean isOver() { return ms == Float.MAX_VALUE; }

    void play(int kind) {
        stop();
        if (kind == OFF) {
            end();
            return;
        }
        ms = 0;
        redraw();
        android.util.Log.i("Afterglow", "entrance " + NAMES[kind]);
        dark.setVisibility(View.VISIBLE);
        show(kind, 0);
        run = ValueAnimator.ofFloat(0, LONG_MS[kind]);
        run.setDuration(LONG_MS[kind]);
        run.setInterpolator(null);
        run.addUpdateListener(a -> show(kind, (float) a.getAnimatedValue()));
        run.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { if (run == a) end(); }
        });
        run.start();
    }

    /** What is behind the dark may not have been drawn for a while. */
    private void redraw() { if (dark.getParent() != null) ((View) dark.getParent()).invalidate(); }

    /** Everything as it stays. The cover may be under a finger by then, so nothing is touched twice. */
    void end() {
        if (ms == Float.MAX_VALUE) return;
        redraw();
        stop();
        show(OFF, Float.MAX_VALUE);
        dark.setVisibility(View.INVISIBLE);
    }

    private void stop() {
        ValueAnimator r = run;
        run = null;
        if (r != null) r.cancel();
    }

    private void show(int kind, float ms) {
        this.kind = kind;
        this.ms = ms;
        box.enter(kind, ms);
        int n = 0;
        for (View v : around) {
            if (v == null) continue;
            v.setAlpha(kind == GLOW || kind == TURN ? part(ms, 40 + 30 * n, 230) : 1);
            n++;
        }
        dark.invalidate();
    }

    /** How far something has come that begins and lasts this long. */
    static float part(float ms, float from, float lasts) {
        return Motion.SOFT.getInterpolation(Math.max(0, Math.min(1, (ms - from) / lasts)));
    }

    void draw(Canvas canvas, float w, float h) {
        if (ms < 0) {
            if (coming == LIGHT) drawLight(canvas, w, h, 0.5f); // unseen, but then the first one that is seen is quick
            canvas.drawRect(0, 0, w, h, dead);
            return;
        }
        if (kind != LIGHT) {
            float left = 1 - part(ms, 0, kind == TURN ? 80 : 150);
            if (left > 0) canvas.drawColor(Math.round(255 * left) << 24);
            return;
        }
        float t = ms / LONG_MS[LIGHT];
        if (t < 1) drawLight(canvas, w, h, t);
    }

    private void drawLight(Canvas canvas, float w, float h, float t) {
        float y = h * BUTTON_Y;
        if (hole == null) hole = ring(new int[]{0, 0, 0x30000000, 0x90000000, 0xE0000000, Color.BLACK}, new float[]{0, 0.5f, 0.62f, 0.76f, 0.89f, 1});
        int color = box.light();
        if (light == null || lightOf != color) {
            lightOf = color;
            int c = color & 0xFFFFFF;
            light = ring(new int[]{c, c, 0x38000000 | c, 0x66000000 | c, 0x24000000 | c, c}, new float[]{0, 0.34f, 0.6f, 0.76f, 0.92f, 1});
        }
        // Slow enough at first to be seen, and at the end it is past the farthest corner, with its soft edge as well.
        float radius = 1 + t * t * (3 - 2 * t) * 2.1f * (float) Math.hypot(w, h * (1 - BUTTON_Y));
        place.setScale(radius, radius);
        place.postTranslate(w, y);
        hole.setLocalMatrix(place);
        black.setShader(hole);
        canvas.drawRect(0, 0, w, h, black);
        light.setLocalMatrix(place);
        rim.setShader(light);
        rim.setAlpha(Math.round(255 * Math.min(1, t * 6) * (1 - t) * (1 - t)));
        canvas.drawRect(0, 0, w, h, rim);
    }

    private static Shader ring(int[] colors, float[] stops) { return new RadialGradient(0, 0, 1, colors, stops, Shader.TileMode.CLAMP); }
}
