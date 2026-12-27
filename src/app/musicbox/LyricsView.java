package app.musicbox;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.AnimationUtils;

import java.util.Arrays;

/**
 * The back of the cover: lyrics that follow the song. The line being sung is bigger, and its words light up one by
 * one where their timing is known. A finger can look ahead, or scroll if there is no timing at all.
 */
final class LyricsView extends View {
    /** Lines come a touch early, to be read as they are sung. Words are close to the voice. */
    private static final int EARLY_MS = 200, WORD_EARLY_MS = 40;
    private static final float BIGGER = 0.07f;
    /** After looking around, back to the song. */
    private static final long BACK_MS = 3_500;
    private static final long BREATH_MS = 2_800, BREATH_FRAME_MS = 28, SING_FRAME_MS = 20;
    private static final ArgbEvaluator MIX = new ArgbEvaluator();

    private final float d = getResources().getDisplayMetrics().density;
    private final TextPaint paint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix = new Matrix();
    private final Runnable step = this::step, back = this::goBack;

    /** What is behind the words belongs to the cover: the back of a CD case. */
    private final boolean bare;

    private Lyrics lyrics;
    private Timing timing;
    private StaticLayout[] rows = {};
    private int[] tops = {}, heights = {};
    private int bottom, now = -1, fill, bright, quiet, sweepColor;
    private Shader sweep;

    private final Spring scroll = new Spring(), focus = new Spring(), free = new Spring();
    private boolean peeking, flung;
    private long steppedAt;

    /** The lyrics that come once the last ones have faded, and how much of them there is. */
    private Lyrics next;
    private float ink = 1;
    private boolean leaving, stopped;
    private ValueAnimator inking;
    private long frozenAt;
    private final Runnable late = () -> {
        if (next == null) return;
        change(next);
        fadeTo(1, 380);
    };

    private long songAt, clockAt;
    private float speed;

    /** Glides to where it should be, also when that changes on the way. */
    private static final class Spring {
        float at, to, speed;

        void set(float v) {
            at = to = v;
            speed = 0;
        }

        /** @return whether it still moves */
        boolean step(float seconds, float strong, float close) {
            float off = at - to, c = speed + strong * off, e = (float) Math.exp(-strong * seconds);
            at = to + (off + c * seconds) * e;
            speed = (speed - strong * c * seconds) * e;
            if (Math.abs(at - to) > close || Math.abs(speed) > close * 4) return true;
            set(to);
            return false;
        }
    }

    LyricsView(Context c, int shape, float radius) {
        super(c);
        bare = shape == CoverArt.CASE;
        paint.setTypeface(Fonts.text(c, Fonts.BOLD));
        paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 20, getResources().getDisplayMetrics()));
        setClipToOutline(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), bare ? 0 : radius);
            }
        });
        // With a plain colour behind the words that is quick. Otherwise they fade themselves, see fades().
        setVerticalFadingEdgeEnabled(!bare);
        setFadingEdgeLength(dp(44));
    }

    void setColors(int fill, int bright, int quiet) {
        this.fill = fill;
        this.bright = bright;
        this.quiet = quiet;
        if (!bare) setBackgroundColor(fill);
        invalidate();
    }

    /** The words of the last song fade away before the new ones come. */
    void show(Lyrics l) {
        if (lyrics == null || stopped || !isShown() || getWidth() == 0) {
            change(l);
            seen(1);
            return;
        }
        if (next == null) frozenAt = position();
        next = l;
        if (inking != null && !leaving) inking.cancel();
        if (ink == 0) bringIn();
        else if (!leaving) fadeTo(0, 180);
    }

    /** The same lines, now with times for their words. They take over without anyone noticing. */
    void improve(Lyrics l) {
        if (next != null) {
            next = l;
            return;
        }
        if (timing == null || l.timing == null) return;
        boolean same = Arrays.equals(timing.lines, l.timing.lines);
        if (!same && peeking) return; // someone is reading, and it is saved for the next time
        lyrics = l;
        timing = l.timing;
        if (same) wake();
        else layOut();
    }

    /** Most lyrics are found so quickly that saying they are being looked for would only flicker. */
    private void bringIn() {
        removeCallbacks(late);
        if (next == null) return;
        if (Lyrics.FINDING.equals(next.message)) postDelayed(late, 500);
        else late.run();
    }

    private void change(Lyrics l) {
        if (inking != null) inking.cancel();
        removeCallbacks(late);
        leaving = false;
        next = null;
        lyrics = l;
        timing = l.timing;
        layOut();
    }

    private void fadeTo(float to, long ms) {
        leaving = to == 0;
        inking = ValueAnimator.ofFloat(ink, to);
        inking.setDuration(ms);
        inking.setInterpolator(Motion.SOFT);
        inking.addUpdateListener(a -> {
            seen((float) a.getAnimatedValue());
            if (a.getAnimatedFraction() < 1 || !leaving) return;
            leaving = false;
            bringIn();
        });
        inking.start();
    }

    private void seen(float to) {
        ink = to;
        invalidate();
    }

    /** @param speed 1 is normal, 0 when the song stands still */
    void setTime(long at, float speed) {
        songAt = at;
        clockAt = SystemClock.elapsedRealtime();
        this.speed = speed;
        if (stopped) { // just turned over: start at the right line
            stopped = false;
            layOut();
        }
        wake();
    }

    void stop() {
        stopped = true;
        if (next != null) change(next);
        ink = 1;
        removeCallbacks(step);
        removeCallbacks(back);
        if (peeking) goBack();
        removeCallbacks(step);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { layOut(); }

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    private void layOut() {
        if (lyrics == null || getWidth() == 0) return;
        removeCallbacks(back);
        peeking = flung = false;
        free.set(0);
        String[] lines = timing != null ? timing.lines : lyrics.lines;
        // Room for a line to get bigger without breaking anew.
        int side = dp(20), width = (int) ((getWidth() - 2 * side) / (timing != null ? 1 + BIGGER : 1)), y = dp(24);
        rows = new StaticLayout[lines.length];
        tops = new int[lines.length];
        heights = new int[lines.length];
        for (int i = 0; i < rows.length; i++) {
            String s = lines[i];
            boolean rest = timing != null && timing.isBreak(i);
            if (!rest) {
                rows[i] = StaticLayout.Builder.obtain(s, 0, s.length(), paint, width)
                        .setAlignment(lyrics.message != null ? Layout.Alignment.ALIGN_CENTER : Layout.Alignment.ALIGN_NORMAL)
                        .setIncludePad(false).setLineSpacing(0, 1.08f).build();
            }
            tops[i] = y;
            heights[i] = rest ? dp(22) : rows[i].getHeight();
            y += heights[i] + dp(14);
        }
        bottom = y + dp(10);
        now = -1;
        if (timing == null) {
            scroll.set(lyrics.message != null ? middle(0) : 0);
        } else {
            now = lineAt(position());
            focus.set(now);
            scroll.set(middle(Math.max(0, now)));
        }
        place();
        wake();
        invalidate();
    }

    // ---- a finger ----

    void dragBy(float dy) {
        if (!canMove()) return;
        look();
        flung = false;
        scroll.set(within(scroll.at + dy));
        place();
        wake();
    }

    /** @param speed of the finger, in pixels a second */
    void fling(float speed) {
        if (!canMove()) return;
        look();
        flung = true;
        scroll.speed = -speed;
        scroll.to = within(scroll.at - speed * 0.22f);
        wake();
    }

    private boolean canMove() {
        return lyrics != null && lyrics.message == null && rows.length > 0 && (timing != null || bottom > getHeight());
    }

    private void look() {
        if (timing == null) return;
        peeking = true;
        free.to = 1;
        removeCallbacks(back);
        postDelayed(back, BACK_MS);
    }

    private void goBack() {
        peeking = flung = false;
        free.to = 0;
        if (rows.length > 0) scroll.to = middle(Math.max(0, now));
        wake();
    }

    private float within(float y) {
        float least = timing != null ? middle(0) : 0;
        float most = timing != null ? middle(rows.length - 1) : Math.max(0, bottom - getHeight());
        return Math.max(least, Math.min(most, y));
    }

    // ---- following the song ----

    /** Where to scroll to have a line in the middle. */
    private int middle(int line) { return tops[line] + heights[line] / 2 - getHeight() / 2; }

    private long position() { return next != null ? frozenAt : songAt + (long) ((SystemClock.elapsedRealtime() - clockAt) * speed); }

    private int lineAt(long t) {
        int i = -1;
        while (i + 1 < timing.at.length && startOf(i + 1) <= t) i++;
        return i;
    }

    /** A break starts when it does: there is nothing to read ahead. */
    private long startOf(int line) { return timing.at[line] - (timing.isBreak(line) ? 0 : EARLY_MS); }

    private void wake() {
        removeCallbacks(step);
        steppedAt = 0;
        step();
    }

    /** One picture, and when the next one is needed. Nothing is drawn while nothing changes. */
    private void step() {
        removeCallbacks(step);
        if (getVisibility() != VISIBLE || lyrics == null || rows.length == 0) return;
        long clock = AnimationUtils.currentAnimationTimeMillis(), t = position();
        float seconds = steppedAt == 0 ? 0.008f : Math.max(0, Math.min(0.05f, (clock - steppedAt) / 1000f));
        steppedAt = clock;
        if (timing != null) {
            int line = lineAt(t);
            if (line != now) {
                now = line;
                focus.to = line;
                if (!peeking) scroll.to = middle(Math.max(0, line));
            }
        }
        boolean moving = scroll.step(seconds, flung ? 5 : 8.5f, 0.3f);
        moving |= focus.step(seconds, 10, 0.004f);
        moving |= free.step(seconds, 11, 0.004f);
        place();
        invalidate();

        long next = moving ? 0 : untilNext(t);
        if (moving) {
            postOnAnimation(step);
        } else if (next > 0) {
            steppedAt = 0;
            postDelayed(step, next);
        }
    }

    /** In real milliseconds, or -1 if nothing will change. */
    private long untilNext(long t) {
        if (timing == null || speed <= 0) return -1;
        long next = now + 1 < rows.length ? startOf(now + 1) : Long.MAX_VALUE;
        if (now >= 0 && timing.isBreak(now)) return Math.max(1, Math.min(BREATH_FRAME_MS, (long) ((next - t) / speed) + 1));
        if (now >= 0 && timing.when[now] != null) {
            long[] when = timing.when[now];
            for (int i = 0; i + 1 < when.length; i++) {
                long starts = when[i] - WORD_EARLY_MS;
                if (t < starts) {
                    next = Math.min(next, starts);
                    break;
                }
                if (t <= Timing.done(when, i) - WORD_EARLY_MS) return SING_FRAME_MS; // smooth enough, at half the work
            }
        }
        return next == Long.MAX_VALUE ? -1 : Math.max(1, (long) ((next - t) / speed) + 1);
    }

    private void place() { setScrollY((int) Math.floor(scroll.at)); }

    // ---- drawing ----

    @Override protected void onDraw(Canvas canvas) {
        int top = getScrollY(), end = top + getHeight();
        long t = timing == null ? 0 : position();
        if (ink == 0) return;
        if (ink < 1) canvas.saveLayerAlpha(0, top, getWidth(), end, Math.round(255 * ink));
        else canvas.save();
        canvas.translate(dp(20), top - scroll.at); // the part of a pixel that a scroll can't do
        for (int i = 0; i < rows.length; i++) {
            if (tops[i] > end + dp(4) || tops[i] + heights[i] < top - dp(4)) continue;
            canvas.save();
            canvas.translate(0, tops[i]);
            fades = bare ? edges(tops[i] - scroll.at, heights[i]) : null;
            boolean layer = fades != null && timing != null && Math.abs(i - focus.at) < 1; // in more than one colour
            if (layer) canvas.saveLayer(-dp(4), -dp(4), getWidth(), heights[i] + dp(4), null);
            if (timing == null) {
                write(canvas, rows[i], bright);
            } else {
                drawLine(canvas, i, t, layer);
            }
            if (layer) {
                fades = edges(tops[i] - scroll.at, heights[i]);
                mask.setShader(edge(0xFF000000));
                canvas.drawRect(-dp(4), -dp(4), getWidth(), heights[i] + dp(4), mask);
            }
            canvas.restore();
            if (layer) canvas.restore();
        }
        canvas.restore();
    }

    /** Where the view starts and ends, as seen from a line that reaches into its edges. Otherwise null. */
    private float[] fades;
    private final Paint mask = new Paint();
    { mask.setBlendMode(BlendMode.DST_IN); }

    private float[] edges(float y, float height) {
        float fade = edge(), top = timing != null || lyrics.message != null ? 1 : Math.min(1, getScrollY() / (float) dp(44));
        boolean near = top > 0 && y < fade, far = y + height > getHeight() - fade;
        if (timing == null && bottom - getHeight() - getScrollY() < dp(4)) far = false;
        return near || far ? new float[]{near ? -y : -y - fade, far ? getHeight() - y : getHeight() - y + fade} : null;
    }

    private float edge() { return dp(40); }

    private Shader edge(int color) {
        float all = fades[1] - fades[0], fade = edge() / all;
        int none = Scheme.alpha(color, 0);
        return new LinearGradient(0, fades[0], 0, fades[1], new int[]{none, Scheme.alpha(color, Color.alpha(color) / 3), color, color, Scheme.alpha(color, Color.alpha(color) / 3), none},
                new float[]{0, fade / 2, fade, 1 - fade, 1 - fade / 2, 1}, Shader.TileMode.CLAMP);
    }

    private void write(Canvas canvas, StaticLayout row, int color) {
        paint.setColor(fades == null ? color : 0xFF000000);
        if (fades != null) paint.setShader(edge(color));
        row.draw(canvas);
        paint.setShader(null);
    }

    private void drawLine(Canvas canvas, int i, long t, boolean masked) {
        float away = Math.abs(i - focus.at), light = Math.max(0, 1 - away);
        light = light * light * (3 - 2 * light);
        // Dimmer the further it is, but all can be read while someone looks around.
        float seen = away <= 1 ? 0.5f : Math.max(0.2f, 0.5f - 0.12f * (away - 1));
        seen += (0.72f - seen) * free.at;
        int faint = Scheme.alpha(quiet, Math.round(255 * seen));
        if (timing.isBreak(i)) {
            drawBreak(canvas, i, t, light, faint);
            return;
        }
        if (masked) fades = null; // for all of it at once
        float size = 1 + BIGGER * light;
        canvas.scale(size, size, 0, heights[i] / 2f);
        StaticLayout row = rows[i];
        if (timing.when[i] == null || light == 0 || row.getParagraphDirection(0) == Layout.DIR_RIGHT_TO_LEFT) {
            write(canvas, row, (int) MIX.evaluate(light, faint, bright));
            return;
        }
        write(canvas, row, faint);
        drawSung(canvas, i, t + WORD_EARLY_MS, light);
    }

    /** What has been sung of a line, on top of the faint one, with a soft edge that moves through the words. */
    private void drawSung(Canvas canvas, int i, long t, float light) {
        long[] when = timing.when[i];
        int[] from = timing.from[i];
        StaticLayout row = rows[i];
        int word = -1;
        while (word + 1 < from.length && when[word + 1] <= t) word++;
        if (word < 0) return;
        int start = from[word], end = word + 1 < from.length ? from[word + 1] : timing.lines[i].length();
        while (end > start + 1 && Character.isWhitespace(timing.lines[i].charAt(end - 1))) end--;
        int line = row.getLineForOffset(start);
        float soft = 5 * d, left = row.getPrimaryHorizontal(start) - soft;
        float right = (row.getLineForOffset(end) == line ? row.getPrimaryHorizontal(end) : row.getLineRight(line)) + soft;
        float share = Math.max(0, Math.min(1, (t - when[word]) / (float) Math.max(1, Timing.done(when, word) - when[word])));
        float x = left + (right - left) * share;

        paint.setColor(Scheme.alpha(bright, Math.round(255 * light)));
        if (line > 0) {
            canvas.save();
            canvas.clipRect(-soft, -soft, getWidth(), row.getLineTop(line));
            row.draw(canvas);
            canvas.restore();
        }
        if (sweep == null || sweepColor != bright) {
            sweepColor = bright;
            sweep = new LinearGradient(0, 0, 1, 0, bright, Scheme.alpha(bright, 0), Shader.TileMode.CLAMP);
        }
        matrix.setScale(2 * soft, 1);
        matrix.postTranslate(x - soft, 0);
        sweep.setLocalMatrix(matrix);
        paint.setShader(sweep);
        canvas.save();
        canvas.clipRect(-soft, line == 0 ? -soft : row.getLineTop(line), x + soft,
                line + 1 == row.getLineCount() ? row.getHeight() + soft : row.getLineBottom(line));
        row.draw(canvas);
        canvas.restore();
        paint.setShader(null);
    }

    /** Three dots that breathe, and fill up one by one until someone sings again. */
    private void drawBreak(Canvas canvas, int i, long t, float light, int faint) {
        if (fades != null) { // one shade for all three, as they are so small
            float y = heights[i] / 2f, near = Math.min(y - fades[0], fades[1] - y) / edge();
            faint = Scheme.alpha(faint, Math.round(Color.alpha(faint) * Math.max(0, Math.min(1, near))));
        }
        float passed = Math.max(0, Math.min(1, (t - timing.at[i]) / (float) Math.max(1, timing.end[i] - timing.at[i])));
        float breath = 1 + 0.13f * light * (float) Math.sin(2 * Math.PI * (t % BREATH_MS) / BREATH_MS);
        float small = 3 * d + 1.6f * d * light;
        for (int n = 0; n < 3; n++) {
            float full = Math.max(0, Math.min(1, passed * 3 - n)) * light;
            dot.setColor((int) MIX.evaluate(full, faint, bright));
            canvas.drawCircle(6 * d + n * 15 * d, heights[i] / 2f, small * breath, dot);
        }
    }

    // Lines fade out at the edges, except where a text without timing starts or ends.
    @Override public int getSolidColor() { return fill; }
    @Override protected float getTopFadingEdgeStrength() {
        return timing != null ? 1 : Math.max(0, Math.min(1, getScrollY() / (float) dp(44)));
    }
    @Override protected float getBottomFadingEdgeStrength() {
        return timing != null ? 1 : Math.max(0, Math.min(1, (bottom - getHeight() - getScrollY()) / (float) dp(44)));
    }

    private int dp(float v) { return Math.round(v * d); }
}
