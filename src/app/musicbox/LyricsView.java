package app.musicbox;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewOutlineProvider;

/** The back of the cover: lyrics that follow the song, or that can be dragged if their timing is unknown. */
final class LyricsView extends View {
    /** Lines light up a touch early, to be read as they are sung. */
    private static final int EARLY_MS = 200;
    private static final ArgbEvaluator MIX = new ArgbEvaluator();

    private final float d = getResources().getDisplayMetrics().density;
    private final TextPaint paint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
    private final Runnable follow = this::follow;

    private Lyrics lyrics;
    private StaticLayout[] rows = {};
    private int[] tops = {};
    private int bottom, now = -1, last = -1, fill, bright, faint;
    private float lit = 1;
    private ValueAnimator move;

    private long songAt, clockAt;
    private float speed;

    LyricsView(Context c, float radius) {
        super(c);
        paint.setTypeface(Fonts.text(c, Fonts.BOLD));
        paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 20, getResources().getDisplayMetrics()));
        setClipToOutline(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        setVerticalFadingEdgeEnabled(true);
        setFadingEdgeLength(dp(44));
    }

    void setColors(int fill, int bright, int faint) {
        this.fill = fill;
        this.bright = bright;
        this.faint = Scheme.alpha(faint, 0x73);
        setBackgroundColor(fill);
        invalidate();
    }

    void show(Lyrics l) {
        lyrics = l;
        layOut();
    }

    /** @param speed 1 is normal, 0 when the song stands still */
    void setTime(long at, float speed) {
        songAt = at;
        clockAt = SystemClock.elapsedRealtime();
        this.speed = speed;
        follow();
    }

    void stop() { removeCallbacks(follow); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { layOut(); }

    @Override protected void onDetachedFromWindow() {
        stop();
        if (move != null) move.cancel();
        super.onDetachedFromWindow();
    }

    /** Only lyrics without timing can be dragged; the others follow the song. */
    void dragBy(float dy) {
        if (lyrics == null || lyrics.at != null || bottom <= getHeight()) return;
        scrollTo(0, Math.max(0, Math.min(getScrollY() + Math.round(dy), bottom - getHeight())));
    }

    private void layOut() {
        if (move != null) move.cancel();
        if (lyrics == null || getWidth() == 0) return;
        int side = dp(20), width = getWidth() - 2 * side, y = dp(24);
        rows = new StaticLayout[lyrics.lines.length];
        tops = new int[rows.length];
        for (int i = 0; i < rows.length; i++) {
            String s = lyrics.lines[i];
            rows[i] = StaticLayout.Builder.obtain(s, 0, s.length(), paint, width)
                    .setAlignment(lyrics.message != null ? Layout.Alignment.ALIGN_CENTER : Layout.Alignment.ALIGN_NORMAL)
                    .setIncludePad(false).setLineSpacing(0, 1.08f).build();
            tops[i] = y;
            y += rows[i].getHeight() + dp(14);
        }
        bottom = y + dp(10);
        now = last = -1;
        lit = 1;
        if (lyrics.at == null) {
            setScrollY(lyrics.message != null ? middle(0) : 0);
        } else {
            now = last = lineAt(position());
            setScrollY(middle(Math.max(0, now)));
        }
        follow();
        invalidate();
    }

    /** Where to scroll to have a line in the middle. */
    private int middle(int line) { return tops[line] + rows[line].getHeight() / 2 - getHeight() / 2; }

    private long position() { return songAt + (long) ((SystemClock.elapsedRealtime() - clockAt) * speed); }

    private int lineAt(long t) {
        int i = -1;
        while (i + 1 < lyrics.at.length && lyrics.at[i + 1] <= t + EARLY_MS) i++;
        return i;
    }

    /** Moves to the line being sung, and wakes up again for the next one. */
    private void follow() {
        removeCallbacks(follow);
        if (getVisibility() != VISIBLE || lyrics == null || lyrics.at == null || rows.length != lyrics.at.length) return;
        long t = position();
        int line = lineAt(t);
        if (line != now) moveTo(line);
        if (speed > 0 && line + 1 < lyrics.at.length) {
            postDelayed(follow, Math.max(16, (long) ((lyrics.at[line + 1] - EARLY_MS - t) / speed) + 1));
        }
    }

    private void moveTo(int line) {
        if (move != null) move.cancel();
        last = now;
        now = line;
        int from = getScrollY(), to = middle(Math.max(0, line));
        move = ValueAnimator.ofFloat(0, 1);
        move.setDuration(420);
        move.addUpdateListener(a -> {
            lit = (float) a.getAnimatedValue();
            setScrollY(Math.round(from + (to - from) * lit));
            invalidate();
        });
        move.start();
    }

    @Override protected void onDraw(Canvas canvas) {
        int top = getScrollY(), end = top + getHeight();
        for (int i = 0; i < rows.length; i++) {
            if (tops[i] > end || tops[i] + rows[i].getHeight() < top) continue;
            float light = lyrics.at == null ? 1 : i == now ? lit : i == last ? 1 - lit : 0;
            paint.setColor((int) MIX.evaluate(light, faint, bright));
            canvas.save();
            canvas.translate(dp(20), tops[i]);
            rows[i].draw(canvas);
            canvas.restore();
        }
    }

    // Lines fade out at the edges, except where a draggable text starts or ends.
    @Override public int getSolidColor() { return fill; }
    @Override protected float getTopFadingEdgeStrength() {
        return lyrics != null && lyrics.at != null ? 1 : Math.max(0, Math.min(1, getScrollY() / (float) dp(44)));
    }
    @Override protected float getBottomFadingEdgeStrength() {
        return lyrics != null && lyrics.at != null ? 1
                : Math.max(0, Math.min(1, (bottom - getHeight() - getScrollY()) / (float) dp(44)));
    }

    private int dp(float v) { return Math.round(v * d); }
}
