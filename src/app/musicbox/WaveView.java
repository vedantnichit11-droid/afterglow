package app.musicbox;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;

import java.util.Random;

/**
 * The song's progress. Glides forward with the song, slides to a new place after a skip, and can be dragged.
 * Material's wavy line waves while playing and flattens when paused. The other kinds only move with the song.
 */
final class WaveView extends View {
    interface OnDrag { void to(float progress, boolean done); }

    static final int WAVY = 0, SIMPLE = 1, SUN = 2, MATERIAL = 3, GLASS = 4, SOUND = 5, COLOURS = 6, DOT = 7, OUTLINE = 8;
    static final String[] KIND_NAMES = {"Wave", "Simple", "Sun", "Material", "Glass", "Waveform", "Colours", "Dot", "Outline"};

    static final int NORMAL = 1;
    static final String[] SIZE_NAMES = {"Slim", "Normal", "Bold"};
    private static final float[] SIZES = {0.6f, 1, 1.4f};

    /** Whether it is drawn in one colour that can be chosen. Glass is always clear, and Colours has its own. */
    static boolean hasColour(int kind) { return kind != GLASS && kind != COLOURS; }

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
    private final Path shape = new Path();
    private BlurMaskFilter haze;
    private final RuntimeShader waveShader = new RuntimeShader(WAVE);
    /** Width of the smoothed edge, in this view's pixels. */
    private float soft = 1;
    private final OnDrag onDrag;
    private final int kind;
    /** A dp, and a dp of the chosen size. A bold bar still has to stay clear of the words around it. */
    private final float unit, d;
    /** The text's colour, white on black, and three colours of the cover. */
    private int active = 0xFFFFFFFF, track = 0x40FFFFFF, on = 0xFFFFFFFF, first, second, third;
    private float wave;
    /** Where the song was (0..1) at a moment, and how far it moves each millisecond. */
    private float base, rate;
    private long baseAt;
    /** What is left of a slide from the old place to the new one. */
    private float slide;
    private ValueAnimator slider;
    /** Until the first sweep from the start of the line, which waits for the screen to be lit. */
    private boolean fresh = true;
    private boolean seekable, dragging, waving, shown, slow, along;
    /** From full speed, 1, to the slow wave, 0. */
    private float pace = 1;
    private long holdUntil;
    private int seed;
    private float[] tall;
    private ValueAnimator settle;

    private final Runnable firstSweep = this::sweepWhenLit;

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            invalidate();
            if (kind != WAVY) postDelayed(this, slow ? SLOW_SONG_FRAME_MS : SONG_FRAME_MS);
            else if (along && !(slow && pace == 0)) postOnAnimation(this);
            else postDelayed(this, slow && pace == 0 ? SLOW_FRAME_MS : FRAME_MS);
        }
    };

    WaveView(Context c, OnDrag onDrag) { this(c, Prefs.bar(c), 1, Prefs.barSize(c), onDrag); }

    /** A small picture of one kind. */
    static WaveView sample(Context c, int kind) {
        WaveView v = new WaveView(c, kind, 0.7f, NORMAL, (to, done) -> {});
        v.setStill(kind == SUN ? 0.5f : 0.6f);
        v.soft = 1;
        return v;
    }

    private WaveView(Context c, int kind, float scale, int size, OnDrag onDrag) {
        super(c);
        this.kind = kind;
        this.onDrag = onDrag;
        unit = getResources().getDisplayMetrics().density * scale;
        d = unit * SIZES[size];
        setContentDescription("Song position");
    }

    void setColors(int active, int track, int on, int first, int second, int third) {
        this.active = active;
        this.track = track;
        this.on = on;
        this.first = first;
        this.second = second;
        this.third = third;
        invalidate();
    }

    /** Each song has a waveform of its own. */
    void setSong(int seed) {
        if (this.seed == seed) return;
        this.seed = seed;
        tall = null;
        if (kind == SOUND) invalidate();
    }

    void setSeekable(boolean on) { seekable = on; }

    /** For pictures: stands at one place from the first frame, already waving, with no sweep. */
    void setStill(float p) {
        fresh = false;
        base = p;
        rate = 0;
        wave = 1;
        soft = 2; // shown at less than half size
        run();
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

    /** Something beside it needs every picture of the screen, so the wave can have them too for next to nothing. */
    void setAlong(boolean on) {
        if (along == on) return;
        along = on;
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

    /** All but the wave stand still when the song does. */
    private boolean isMoving() { return waving && shown && (kind == WAVY || rate != 0); }

    private void run() {
        removeCallbacks(frame);
        if (isMoving()) postDelayed(frame, FRAME_MS);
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
        boolean other = rate == 0 != (perMs == 0);
        rate = perMs;
        if (other) run();
        baseAt = SystemClock.elapsedRealtime();
        if (fresh) {
            removeCallbacks(firstSweep);
            sweepWhenLit();
        } else if (Math.abs(shown - now()) * getWidth() > 2 * d) { // less is only rounding
            slideFrom(shown, 600, 0);
        }
        // A moving wave draws the new place with its next frame.
        if (!isMoving()) invalidate();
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
        slider.setInterpolator(Motion.SOFT);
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

    /** From let go, 0, to under a finger, 1. */
    private float grip;
    private ValueAnimator gripping;

    private void hold(boolean on) {
        if (dragging == on) return;
        dragging = on;
        if (gripping != null) gripping.cancel();
        gripping = ValueAnimator.ofFloat(grip, on ? 1 : 0);
        gripping.setDuration(on ? 180 : 320);
        gripping.setInterpolator(Motion.SOFT);
        gripping.addUpdateListener(a -> {
            grip = (float) a.getAnimatedValue();
            invalidate();
        });
        gripping.start();
    }

    private float held(float free, float under) { return free + (under - free) * grip; }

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
                hold(true);
                drag(e);
                onDrag.to(base, false);
                break;
            case MotionEvent.ACTION_UP:
                hold(false);
                drag(e);
                holdUntil = SystemClock.elapsedRealtime() + 700;
                onDrag.to(base, true);
                break;
            case MotionEvent.ACTION_CANCEL:
                hold(false);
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
        else if (kind == MATERIAL) drawMaterial(canvas);
        else if (kind == GLASS) drawGlass(canvas);
        else if (kind == SOUND) drawSound(canvas);
        else if (kind == COLOURS) drawColours(canvas);
        else if (kind == DOT) drawDot(canvas);
        else if (kind == OUTLINE) drawOutline(canvas);
        else drawWave(canvas);
    }

    /** One line that fills up. */
    private void drawSimple(Canvas canvas) {
        float w = getWidth(), mid = getHeight() / 2f, half = held(2.5f, 4) * d;
        float at = 2 * half + now() * (w - 2 * half);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(track);
        canvas.drawRoundRect(0, mid - half, w, mid + half, half, half, paint);
        paint.setColor(active);
        canvas.drawRoundRect(0, mid - half, at, mid + half, half, half, paint);
    }

    /** The sun of the app's icon, going along the horizon. */
    private void drawSun(Canvas canvas) {
        float w = getWidth(), r = held(11, 13) * d, sky = getHeight() / 2f + 5 * Math.min(d, unit), stroke = 3 * d;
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

    /** Material 3's thick bar, split by a thin handle that gets thinner under a finger. */
    private void drawMaterial(Canvas canvas) {
        float w = getWidth(), mid = getHeight() / 2f, half = 7.5f * d, gap = 6 * d;
        float at = 2 * d + now() * (w - 4 * d), thin = held(2, 1) * d, high = Math.min(15 * d, 17 * unit);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(active);
        part(canvas, 0, at - gap, mid, half, true);
        paint.setColor(Scheme.alpha(active, 0x42));
        part(canvas, at + gap, w, mid, half, false);
        paint.setColor(active);
        if (at + gap < w - 13 * d) canvas.drawCircle(w - 8 * d, mid, 2 * d, paint);
        canvas.drawRoundRect(at - thin, mid - high, at + thin, mid + high, thin, thin, paint);
    }

    /** Round at the outer end, nearly square next to the handle. */
    private void part(Canvas canvas, float from, float to, float mid, float half, boolean leftIsOuter) {
        if (to - from < 1) return;
        float outer = Math.min(7 * d, (to - from) / 2), inner = Math.min(2 * d, (to - from) / 2);
        float l = leftIsOuter ? outer : inner, r = leftIsOuter ? inner : outer;
        shape.rewind();
        shape.addRoundRect(from, mid - half, to, mid + half, new float[]{l, l, r, r, r, r, l, l}, Path.Direction.CW);
        canvas.drawPath(shape, paint);
    }

    /** A clear knob. What is under it shows through, blurred. */
    private void drawGlass(Canvas canvas) {
        float w = getWidth(), mid = getHeight() / 2f, half = 5 * d, wide = 42 * d, high = Math.min(held(13.6f, 16) * d, held(17, 18.5f) * unit);
        float at = now(), left = at * (w - wide), end = at * w;
        shape.rewind();
        shape.addRoundRect(left, mid - high, left + wide, mid + high, high, high, Path.Direction.CW);

        canvas.save();
        canvas.clipOutPath(shape);
        glassTrack(canvas, w, mid, half, end);
        canvas.restore();
        canvas.save();
        canvas.clipPath(shape);
        if (haze == null) haze = new BlurMaskFilter(4 * d, BlurMaskFilter.Blur.NORMAL);
        paint.setMaskFilter(haze);
        glassTrack(canvas, w, mid, half, end);
        paint.setMaskFilter(null);
        canvas.restore();

        paint.setColor(0xFFFFFFFF); // the gradients bring the colour, this the strength
        paint.setShader(new LinearGradient(0, mid - high, 0, mid + high,
                new int[]{Scheme.alpha(on, 0x57), Scheme.alpha(on, 0x1A), Scheme.alpha(on, 0x2E), Scheme.alpha(on, 0x60)},
                new float[]{0, 0.45f, 0.8f, 1}, Shader.TileMode.CLAMP));
        canvas.drawPath(shape, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(d);
        paint.setColor(Scheme.alpha(on, 0x8C));
        canvas.drawRoundRect(left + d / 2, mid - high + d / 2, left + wide - d / 2, mid + high - d / 2, high, high, paint);
    }

    private void glassTrack(Canvas canvas, float w, float mid, float half, float end) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Scheme.alpha(on, 0x30));
        canvas.drawRoundRect(0, mid - half, w, mid + half, half, half, paint);
        if (end < 1) return;
        paint.setColor(on);
        canvas.drawRoundRect(0, mid - half, end, mid + half, half, half, paint);
    }

    private static final int BARS = 60;

    /** Apps can't read another app's sound, so the shape is made up, and always the same for a song. */
    private void drawSound(Canvas canvas) {
        float w = getWidth(), step = (w - 3 * d) / (BARS - 1), wide = Math.min(3 * d, step * 0.62f), round = Math.min(d, wide / 2);
        float at = now() * w, ground = getHeight() / 2f + 4 * Math.min(d, unit), grow = held(1, 1.15f);
        if (tall == null) tall = heights(seed);
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < BARS; i++) {
            float x = i * step, h = tall[i] * d * grow;
            boolean past = x + wide / 2 <= at;
            paint.setColor(past ? active : Scheme.alpha(on, 0x4D));
            canvas.drawRoundRect(x, ground - h, x + wide, ground, round, round, paint);
            paint.setColor(past ? Scheme.alpha(active, 0x66) : Scheme.alpha(on, 0x1F));
            canvas.drawRoundRect(x, ground + 1.5f * d, x + wide, ground + 1.5f * d + h * 0.45f, round, round, paint);
        }
    }

    /** Louder and quieter parts with loose beats in them, up to 18 dp. */
    private static float[] heights(int seed) {
        Random beats = new Random(seed);
        double from = beats.nextFloat() * 6;
        float[] all = new float[BARS];
        for (int i = 0; i < BARS; i++) {
            double part = 0.45 + 0.55 * Math.abs(Math.sin(i * 0.19 + from)), beat = 0.35 + 0.65 * beats.nextFloat();
            all[i] = (float) (3 + 15 * beat * part * Math.min(1, Math.min(i + 3, BARS + 2 - i) / 8.0));
        }
        return all;
    }

    /** One line that runs through three colours of the cover. */
    private void drawColours(Canvas canvas) {
        float w = getWidth(), mid = getHeight() / 2f, half = 3 * d, r = held(7.5f, 10) * d;
        float at = r + now() * (w - 2 * r);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Scheme.alpha(on, 0x29));
        canvas.drawRoundRect(0, mid - half, w, mid + half, half, half, paint);
        paint.setColor(0xFFFFFFFF);
        paint.setShader(new LinearGradient(0, 0, w, 0, new int[]{first, second, third}, null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(0, mid - half, at, mid + half, half, half, paint);
        paint.setShader(null);
        paint.setColor(on);
        canvas.drawCircle(at, mid, r, paint);
    }

    /** A fine line with a dot on it. */
    private void drawDot(Canvas canvas) {
        float w = getWidth(), mid = getHeight() / 2f, half = 1.25f * d, r = held(5.5f, 8) * d;
        float at = r + now() * (w - 2 * r);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(track);
        canvas.drawRoundRect(0, mid - half, w, mid + half, half, half, paint);
        paint.setColor(active);
        canvas.drawRoundRect(0, mid - half, at, mid + half, half, half, paint);
        canvas.drawCircle(at, mid, r, paint);
    }

    /** A hollow bar that fills up inside. */
    private void drawOutline(Canvas canvas) {
        float w = getWidth(), mid = getHeight() / 2f, high = held(7.5f, 9) * d, stroke = 1.5f * d;
        float half = high - 3.5f * d, from = high - half, at = from + 2 * half + now() * (w - 2 * high);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        paint.setColor(Scheme.alpha(active, 0x99));
        canvas.drawRoundRect(stroke / 2, mid - high + stroke / 2, w - stroke / 2, mid + high - stroke / 2, high, high, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(active);
        canvas.drawRoundRect(from, mid - half, at, mid + half, half, half, paint);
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
            float high = HEIGHT_DP * d * wave * (1 - grip);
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
        float half = held(8, 12) * d;
        canvas.drawRoundRect(thumb - stroke / 2, mid - half, thumb + stroke / 2, mid + half, stroke / 2, stroke / 2, paint);
    }
}
