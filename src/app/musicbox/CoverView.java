package app.musicbox;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewOutlineProvider;

/** Album cover in one of the CoverArt shapes, that fades from one song to the next. A CD can turn, in its place. */
final class CoverView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();
    private final Drawable note = getContext().getDrawable(R.drawable.ic_note).mutate();
    private final Path path = new Path();
    private final int shape;
    private Bitmap now, before;
    /** The same two covers in their shape. Not used for plain round corners. */
    private Bitmap art, artBefore;
    private float shown = 1;
    private int fill;
    private ValueAnimator fade;

    /** In degrees a second: a turn takes 15 seconds, and 40 once the energy saver slows things down. */
    private static final float SPEED = 24, SLOW_SPEED = 9;
    /** Until the next picture, a little less than 2 or 3 of the screen's own at 60 a second. */
    private static final long TURN_FRAME_MS = 25, SLOW_TURN_FRAME_MS = 42;
    /** How quickly the disc gets going, and comes to rest. */
    private static final float INERTIA_MS = 450;
    /** Shared, so a cover that replaces another carries on. */
    private static float angle;
    private Bitmap shine;
    private boolean turns, spinning, slow, visible;
    private float speed;
    private long turnedAt;
    private final Runnable turn = new Runnable() {
        @Override public void run() {
            long at = SystemClock.uptimeMillis();
            float ms = Math.min(200, at - turnedAt), wanted = spinning ? slow ? SLOW_SPEED : SPEED : 0;
            turnedAt = at;
            speed += (wanted - speed) * (1 - (float) Math.exp(-ms / INERTIA_MS));
            angle = (angle + speed * ms / 1000) % 360;
            invalidate();
            if (now != null && (spinning || speed > 0.5f)) postOnAnimationDelayed(this, slow ? SLOW_TURN_FRAME_MS : TURN_FRAME_MS);
            else speed = 0;
        }
    };

    /** @param radius of plain round corners; other shapes bring their own */
    CoverView(Context c, int shape, float radius) {
        super(c);
        this.shape = shape;
        if (shape != CoverArt.ROUND) return;
        setClipToOutline(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
    }

    Bitmap cover() { return now; }

    /** A shape is one picture. Without this, being see-through would cut off what reaches past this view. */
    @Override public boolean hasOverlappingRendering() { return shape == CoverArt.ROUND; }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) { art = artBefore = shine = null; }

    // ---- turning ----

    /** Only a CD turns, and only in the box: the settings' small pictures stand still. */
    void letTurn() { turns = shape == CoverArt.CD; }

    void setSpinning(boolean on) {
        if (!turns || spinning == on) return;
        spinning = on;
        if (on) turn();
    }

    void setSlow(boolean on) { slow = on; }

    @Override public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        visible = isVisible;
        if (!isVisible) speed = 0;
        turn();
    }

    private void turn() {
        removeCallbacks(turn);
        if (!turns || !visible || !spinning || now == null) return;
        turnedAt = SystemClock.uptimeMillis();
        postOnAnimation(turn);
    }

    void setColors(int fill, int icon) {
        this.fill = fill;
        note.setTint(icon);
        if (now == null || before == null) invalidate();
    }

    void show(Bitmap b, boolean smooth) {
        if (fade != null) fade.cancel();
        before = smooth ? now : null;
        artBefore = before == null ? null : art;
        boolean first = now == null;
        now = b;
        art = null;
        if (first) turn();
        shown = 1;
        if (before != null && b != null) {
            shown = 0;
            fade = ValueAnimator.ofFloat(0, 1);
            fade.setDuration(450);
            fade.addUpdateListener(a -> {
                shown = (float) a.getAnimatedValue();
                if (shown == 1) before = artBefore = null;
                invalidate();
            });
            fade.start();
        }
        invalidate();
    }

    /** Skips the rest of a fade. */
    void settle() { if (fade != null) fade.end(); }

    @Override protected void onDraw(Canvas canvas) {
        if (shape != CoverArt.ROUND) {
            drawShape(canvas);
            return;
        }
        if (before != null) draw(canvas, before, 1);
        if (now != null) {
            draw(canvas, now, shown);
            return;
        }
        canvas.drawColor(fill);
        drawNote(canvas);
    }

    private void drawNote(Canvas canvas) {
        int size = Math.round(getWidth() * 0.42f), l = (getWidth() - size) / 2, t = (getHeight() - size) / 2;
        note.setBounds(l, t, l + size, t + size);
        note.draw(canvas);
    }

    private void drawShape(Canvas canvas) {
        if (now == null) {
            CoverArt.trace(path, shape, getWidth());
            paint.setColor(fill);
            canvas.drawPath(path, paint);
            drawNote(canvas);
            return;
        }
        if (art == null) art = CoverArt.make(now, shape, getWidth());
        // The last one stays until it is nearly covered, or both would be see-through halfway.
        canvas.save();
        if (turns) canvas.rotate(angle, getWidth() / 2f, getHeight() / 2f);
        if (artBefore != null) drawArt(canvas, artBefore, 1 - shown * shown * shown * shown);
        drawArt(canvas, art, shown);
        canvas.restore();
        if (shape != CoverArt.CD) return;
        if (shine == null) shine = CoverArt.shine(getWidth());
        drawArt(canvas, shine, 1);
    }

    private void drawArt(Canvas canvas, Bitmap b, float alpha) {
        float spare = (b.getWidth() - getWidth()) / 2f;
        paint.setAlpha(Math.round(alpha * 255));
        canvas.drawBitmap(b, -spare, -spare, paint);
    }

    private void draw(Canvas canvas, Bitmap b, float alpha) {
        float scale = Math.max(getWidth() / (float) b.getWidth(), getHeight() / (float) b.getHeight());
        matrix.setScale(scale, scale);
        matrix.postTranslate((getWidth() - b.getWidth() * scale) / 2, (getHeight() - b.getHeight() * scale) / 2);
        paint.setAlpha(Math.round(alpha * 255));
        canvas.drawBitmap(b, matrix, paint);
    }
}
