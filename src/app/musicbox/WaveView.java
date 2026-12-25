package app.musicbox;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;

/**
 * The song's progress. Glides forward with the song, slides to a new place after a skip, and can be dragged.
 * Material's wavy line waves while playing and flattens when paused. The other kinds only move with the song.
 */
final class WaveView extends View {
    interface OnDrag { void to(float progress, boolean done); }

    static final int WAVY = 0, SIMPLE = 1, SUN = 2;
    static final String[] KIND_NAMES = {"Wave", "Simple", "Sun"};

    /**
     * 20 frames a second is smooth at full speed. Every frame costs the phone about the same, however
     * little changes in it, so the slow wave gets by on 3: it moves as far between two frames.
     */
    private static final long FRAME_MS = 50, SLOW_FRAME_MS = 300;
    /** For the kinds that only move with the song, about a pixel at a time. */
    private static final long SONG_FRAME_MS = 200, SLOW_SONG_FRAME_MS = 1_000;
    private static final float WAVE_DP = 34, HEIGHT_DP = 2.6f, SPEED_DP = 14, SLOW_DP = 2.2f;
    /** How long the wave takes to calm down, and to wake up again. */
    private static final float CALM_MS = 2_000, WAKE_MS = 300;
    /** Where the wave is (0..1 of its length) and since when. Shared, so a line that replaces another carries on. */
    private static float phase;
    private static long phaseAt;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /**
     * Drawn by the graphics chip from the formula. As a path of short lines, the processor had to
     * work it out again for every frame.
     */
    private static final String WAVE = """
            uniform float2 ends;
            uniform float mid, high, turn, shift, thick, ease, soft;
            layout(color) uniform half4 color;

            half4 main(float2 p) {
                float x = clamp(p.x, ends.x, ends.y);
                // Flat at both ends, so the line starts and stops cleanly.
                float h = high * clamp(min(x - ends.x, ends.y - x) / ease, 0.0, 1.0);
                float a = (x - shift) * turn;
                float slope = cos(a) * h * turn;
                float2 off = float2(p.x - x, (p.y - mid - sin(a) * h) / sqrt(1.0 + slope * slope));
                float cover = clamp((thick - length(off)) / soft + 0.5, 0.0, 1.0);
                return half4(color.rgb * color.a, color.a) * half(cover);
            }
            """;

    private final Paint wavePaint = new Paint();
    private final RuntimeShader waveShader = new RuntimeShader(WAVE);
    /** Width of the smoothed edge, in this view's pixels. */
    private float soft = 1;
    private final OnDrag onDrag;
    private final int kind = Prefs.bar(getContext());
    private final float d = getResources().getDisplayMetrics().density;
    private int active = 0xFFFFFFFF, track = 0x40FFFFFF;
    private float wave;
    /** Where the song was (0..1) at a moment, and how far it moves each millisecond. */
    private float base, rate;
    private long baseAt;
    /** What is left of a slide from the old place to the new one. */
    private float slide;
    private ValueAnimator slider;
    /** Until the first sweep from the start of the line, which waits for the screen to be lit. */
    private boolean fresh = true;
    private boolean seekable, dragging, waving, shown, slow;
    /** From full speed, 1, to the slow wave, 0. */
    private float pace = 1;
    private long holdUntil;
    private ValueAnimator settle;

    private final Runnable firstSweep = this::sweepWhenLit;

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            invalidate();
            if (kind != WAVY) postDelayed(this, slow ? SLOW_SONG_FRAME_MS : SONG_FRAME_MS);
            else postDelayed(this, slow && pace == 0 ? SLOW_FRAME_MS : FRAME_MS);
        }
    };

    WaveView(Context c, OnDrag onDrag) {
        super(c);
        this.onDrag = onDrag;
        setContentDescription("Song position");
    }

    void setColors(int active, int track) {
        this.active = active;
        this.track = track;
        invalidate();
    }

    void setSeekable(boolean on) { seekable = on; }

    /** For pictures: stands at one place from the first frame, already waving, with no sweep. */
    void setStill(float p) {
        fresh = false;
        base = p;
        rate = 0;
        wave = 1;
        soft = 2; // shown at less than half size
        invalidate();
    }

    void setWaving(boolean on) {
        if (on == waving) return;
        waving = on;
        if (kind != WAVY) {
            run();
            return;
        }
        if (settle != null) settle.cancel();
        settle = ValueAnimator.ofFloat(wave, on ? 1 : 0);
        settle.setDuration(400);
        settle.addUpdateListener(a -> {
            wave = (float) a.getAnimatedValue();
            invalidate();
        });
        settle.start();
        run();
    }

    /** Drifts instead of gliding, to save battery. */
    void setSlow(boolean on) {
        if (slow == on) return;
        slow = on;
        run();
    }

    /** Moves the wave on by the time that went by. */
    private float shift() {
        long at = SystemClock.elapsedRealtime();
        float ms = Math.min(400, at - phaseAt);
        phaseAt = at;
        if (waving) pace = Math.max(0, Math.min(1, pace + (slow ? -ms / CALM_MS : ms / WAKE_MS)));
        phase = (phase + (SLOW_DP + (SPEED_DP - SLOW_DP) * pace) * ms / 1000 / WAVE_DP) % 1;
        return phase * WAVE_DP * d;
    }

    private void run() {
        removeCallbacks(frame);
        if (waving && shown) postDelayed(frame, FRAME_MS);
    }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        shown = visible;
        run();
    }

    boolean isBusy() { return dragging || SystemClock.elapsedRealtime() < holdUntil; }

    /**
     * @param p 0..1. Ignored while a finger is on the line, and until the player has caught up with a drag.
     * @param perMs how far the song moves each millisecond, 0 when it stands still
     */
    void setProgress(float p, float perMs) {
        if (isBusy()) return;
        if (!fresh && perMs == 0 && rate == 0 && p == base) return; // paused: nothing to draw
        float shown = now();
        base = p;
        rate = perMs;
        baseAt = SystemClock.elapsedRealtime();
        if (fresh) {
            removeCallbacks(firstSweep);
            sweepWhenLit();
        } else if (Math.abs(shown - now()) * getWidth() > 2 * d) { // less is only rounding
            slideFrom(shown, 600, 0);
        }
        // A moving wave draws the new place with its next frame.
        if (!waving || !this.shown) invalidate();
    }

    /** The box is drawn while the screen is still dark, so a sweep started right away would never be seen. */
    private void sweepWhenLit() {
        Display display = getDisplay();
        if (display == null || display.getState() != Display.STATE_ON || getWidth() == 0) {
            postDelayed(firstSweep, 50);
            return;
        }
        slideFrom(0, 900, 200);
    }

    private void slideFrom(float from, long ms, long delay) {
        if (slider != null) slider.cancel();
        fresh = false;
        slide = 0;
        float gap = from - now();
        slide = gap;
        slider = ValueAnimator.ofFloat(1, 0);
        slider.setDuration(ms);
        slider.setStartDelay(delay);
        slider.setInterpolator(new PathInterpolator(0.05f, 0.7f, 0.1f, 1)); // Material's emphasised slow-down
        slider.addUpdateListener(a -> {
            slide = gap * (float) a.getAnimatedValue();
            invalidate();
        });
        slider.start();
    }

    /** Where the line ends right now, 0..1. */
    private float now() {
        if (fresh) return 0;
        float p = base + (dragging ? 0 : rate * (SystemClock.elapsedRealtime() - baseAt)) + slide;
        return Math.max(0, Math.min(1, p));
    }

    private void drag(MotionEvent e) {
        if (slider != null) slider.cancel();
        removeCallbacks(firstSweep);
        slide = 0;
        fresh = false;
        base = Math.max(0, Math.min(1, e.getX() / Math.max(1, getWidth())));
        baseAt = SystemClock.elapsedRealtime();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!seekable) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                dragging = true;
                drag(e);
                onDrag.to(base, false);
                break;
            case MotionEvent.ACTION_UP:
                dragging = false;
                drag(e);
                holdUntil = SystemClock.elapsedRealtime() + 700;
                onDrag.to(base, true);
                break;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                break;
            default:
                return true;
        }
        invalidate();
        return true;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (kind == SIMPLE) drawSimple(canvas);
        else if (kind == SUN) drawSun(canvas);
        else drawWave(canvas);
    }

    /** One line that fills up. */
    private void drawSimple(Canvas canvas) {
        float w = getWidth(), mid = getHeight() / 2f, half = (dragging ? 4 : 2.5f) * d;
        float at = 2 * half + now() * (w - 2 * half);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(track);
        canvas.drawRoundRect(0, mid - half, w, mid + half, half, half, paint);
        paint.setColor(active);
        canvas.drawRoundRect(0, mid - half, at, mid + half, half, half, paint);
    }

    /** The sun of the app's icon, going along the horizon. */
    private void drawSun(Canvas canvas) {
        float w = getWidth(), r = (dragging ? 13 : 11) * d, sky = getHeight() / 2f + 5 * d, stroke = 3 * d;
        float x = r + now() * (w - 2 * r), wide = r + 6 * d;

        canvas.save();
        canvas.clipRect(0, 0, w, sky);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(active);
        paint.setShader(new RadialGradient(x, sky, wide, new int[]{active, Scheme.alpha(active, 0x60), Scheme.alpha(active, 0)},
                new float[]{0, r / wide, 1}, Shader.TileMode.CLAMP));
        canvas.drawCircle(x, sky, wide, paint);
        paint.setShader(null);
        canvas.drawCircle(x, sky, r, paint);
        canvas.restore();

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(stroke);
        float y = sky + 3 * d;
        paint.setColor(track);
        canvas.drawLine(stroke / 2, y, w - stroke / 2, y, paint);
        paint.setColor(active);
        canvas.drawLine(stroke / 2, y, x, y, paint);
        // Its light on the water.
        paint.setStrokeWidth(2 * d);
        paint.setColor(Scheme.alpha(active, 0x70));
        canvas.drawLine(x - 6 * d, y + 5 * d, x + 6 * d, y + 5 * d, paint);
    }

    private void drawWave(Canvas canvas) {
        float w = getWidth(), mid = getHeight() / 2f, stroke = 4 * d, gap = 6 * d;
        float thumb = stroke / 2 + now() * (w - stroke);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        paint.setStrokeCap(Paint.Cap.ROUND);
        float from = thumb + gap + stroke / 2, to = w - stroke / 2;
        if (from < to) {
            paint.setColor(track);
            canvas.drawLine(from, mid, to, mid, paint);
        }

        paint.setColor(active);
        float start = stroke / 2, end = thumb - gap - stroke / 2;
        if (end > start) {
            float high = HEIGHT_DP * d * (dragging ? 0 : wave);
            float shift = shift();
            waveShader.setFloatUniform("ends", start, end);
            waveShader.setFloatUniform("mid", mid);
            waveShader.setFloatUniform("high", high);
            waveShader.setFloatUniform("turn", (float) (2 * Math.PI / (WAVE_DP * d)));
            waveShader.setFloatUniform("shift", shift);
            waveShader.setFloatUniform("thick", stroke / 2);
            waveShader.setFloatUniform("ease", 10 * d);
            waveShader.setFloatUniform("soft", soft);
            waveShader.setColorUniform("color", active);
            wavePaint.setShader(waveShader);
            float tall = high + stroke;
            canvas.drawRect(0, mid - tall, end + stroke, mid + tall, wavePaint);
        }

        paint.setStyle(Paint.Style.FILL);
        float half = (dragging ? 12 : 8) * d;
        canvas.drawRoundRect(thumb - stroke / 2, mid - half, thumb + stroke / 2, mid + half, stroke / 2, stroke / 2, paint);
    }
}
