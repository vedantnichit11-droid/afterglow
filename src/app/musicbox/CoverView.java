package app.musicbox;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewOutlineProvider;

/**
 * Album cover in one of the CoverArt shapes, that fades from one song to the next. Most shapes can be animated, always
 * in their place: a scallop's edge and a CD turn, light passes over glass, and a case gets the new song's disc.
 */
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

    private boolean animated, playing, slow, visible;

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

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        art = artBefore = shine = disc = discBefore = null;
        photo = photoBefore = glint = null;
    }

    // ---- animation ----

    /** Only in the box: the settings' small pictures stand still. */
    void animateIt() { animated = CoverArt.isAnimated(shape); }

    /** Things only move with the music. */
    void setPlaying(boolean on) {
        if (!animated || playing == on) return;
        playing = on;
        if (on) start();
        else removeCallbacks(nextGlint);
    }

    void setSlow(boolean on) { slow = on; }

    @Override public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        visible = isVisible;
        if (!isVisible) speed = 0;
        start();
    }

    private void start() {
        removeCallbacks(turn);
        removeCallbacks(nextGlint);
        if (!animated || !visible || !playing || now == null) return;
        if (shape == CoverArt.GLASS) {
            postDelayed(nextGlint, 1_500);
        } else if (shape != CoverArt.CASE) {
            turnedAt = SystemClock.uptimeMillis();
            postOnAnimation(turn);
        }
    }

    /** Shows at once what otherwise takes a while to happen. */
    void demo() {
        if (!animated || now == null) return;
        if (shape == CoverArt.GLASS) {
            removeCallbacks(nextGlint);
            nextGlint.run();
        } else if (shape == CoverArt.CASE) {
            show(now, true);
        }
    }

    // ---- turning: a CD, and the edge of a scallop ----

    /** In degrees a second, and once the energy saver slows things down. A CD takes 15 seconds, then 40. */
    private static final float CD_SPEED = 24, SLOW_CD_SPEED = 9, EDGE_SPEED = 12, SLOW_EDGE_SPEED = 5;
    /** Until the next picture, a little less than 2 or 3 of the screen's own at 60 a second. */
    private static final long TURN_FRAME_MS = 25, SLOW_TURN_FRAME_MS = 42;
    /** How quickly it gets going, and comes to rest. */
    private static final float INERTIA_MS = 450;
    /** Shared, so a cover that replaces another carries on. */
    private static float angle;
    private float speed;
    private long turnedAt;
    private final Runnable turn = new Runnable() {
        @Override public void run() {
            long at = SystemClock.uptimeMillis();
            boolean cd = shape == CoverArt.CD;
            float ms = Math.min(200, at - turnedAt);
            float wanted = !playing ? 0 : slow ? cd ? SLOW_CD_SPEED : SLOW_EDGE_SPEED : cd ? CD_SPEED : EDGE_SPEED;
            turnedAt = at;
            speed += (wanted - speed) * (1 - (float) Math.exp(-ms / INERTIA_MS));
            angle = (angle + speed * ms / 1000) % 360;
            invalidate();
            if (now != null && (playing || speed > 0.5f)) postOnAnimationDelayed(this, slow ? SLOW_TURN_FRAME_MS : TURN_FRAME_MS);
            else speed = 0;
        }
    };
    private Bitmap shine;
    /** The covers as they are, for the scallop to move over. */
    private Shader photo, photoBefore;

    // ---- light passing over glass ----

    private static final long GLINT_MS = 1_300, GLINT_EVERY_MS = 8_000, SLOW_GLINT_EVERY_MS = 16_000;
    /** 0..1 while light passes, otherwise -1. */
    private float passed = -1;
    private Shader glint;
    private final Runnable nextGlint = new Runnable() {
        @Override public void run() {
            ValueAnimator pass = ValueAnimator.ofFloat(0, 1);
            pass.setDuration(GLINT_MS);
            pass.addUpdateListener(a -> {
                passed = a.getAnimatedFraction() < 1 ? (float) a.getAnimatedValue() : -1;
                invalidate();
            });
            pass.start();
            if (playing && visible) postDelayed(this, slow ? SLOW_GLINT_EVERY_MS : GLINT_EVERY_MS);
        }
    };

    // ---- a new disc for the case ----

    private static final long SWAP_MS = 1_500;
    /** The old disc is gone and the case shows the new cover, all that is left is for the new disc to go in. */
    private static final float HALF = 0.5f;
    /** A disc's width as a share of the case's. */
    private static final float DISC = 0.94f;
    private Bitmap disc, discBefore;
    /** 0..1 while the discs change places, otherwise -1. */
    private float swapped = -1;

    private static float part(float from, float to, float at) { return Math.max(0, Math.min(1, (at - from) / (to - from))); }

    /** Behind the case, rolling out to the right or in from there. */
    private void drawDisc(Canvas canvas, Bitmap b, float out) {
        float w = getWidth(), size = w * DISC;
        boolean big = w > 120 * getResources().getDisplayMetrics().density;
        // Past the edge of the screen. Beside a small cover there are words, so there it fades on the way.
        float dx = out * w * (big ? 1.35f : 0.6f);
        paint.setAlpha(big ? 255 : Math.round(255 * (1 - out)));
        canvas.save();
        canvas.translate(w / 2 + dx, w / 2);
        canvas.rotate((float) Math.toDegrees(dx / (size / 2)));
        canvas.drawBitmap(b, -b.getWidth() / 2f, -b.getHeight() / 2f, paint);
        canvas.restore();
        canvas.save();
        canvas.translate(dx + (w - size) / 2, (w - size) / 2);
        canvas.scale(DISC, DISC);
        drawShine(canvas, big ? 1 : 1 - out);
        canvas.restore();
    }

    private void drawSwap(Canvas canvas) {
        int size = Math.round(getWidth() * DISC);
        float leaves = part(0, 0.36f, swapped), comes = 1 - part(HALF, 1, swapped);
        if (leaves < 1 && before != null) {
            if (discBefore == null) discBefore = CoverArt.make(before, CoverArt.CD, size);
            drawDisc(canvas, discBefore, leaves * leaves);
        } else if (comes < 1) {
            if (disc == null) disc = CoverArt.make(now, CoverArt.CD, size);
            drawDisc(canvas, disc, comes * comes * comes);
        }
        float open = part(0.3f, HALF, swapped);
        if (artBefore != null && open < 1) drawArt(canvas, artBefore, 1); // stays under the new one, or a disc would shine through
        drawArt(canvas, art, artBefore == null ? 1 : open);
    }

    // ---- the cover ----

    void setColors(int fill, int icon) {
        this.fill = fill;
        note.setTint(icon);
        if (now == null || before == null) invalidate();
    }

    void show(Bitmap b, boolean smooth) {
        if (fade != null) fade.cancel();
        before = smooth ? now : null;
        artBefore = before == null ? null : art;
        photoBefore = before == null ? null : photo;
        discBefore = before == null ? null : disc;
        boolean first = now == null;
        now = b;
        art = disc = null;
        photo = null;
        shown = 1;
        swapped = -1;
        if (first) start();
        if (before != null && b != null) {
            boolean swaps = animated && shape == CoverArt.CASE;
            shown = 0;
            fade = ValueAnimator.ofFloat(0, 1);
            fade.setDuration(swaps ? SWAP_MS : 450);
            if (swaps) fade.setInterpolator(null);
            fade.addUpdateListener(a -> {
                shown = (float) a.getAnimatedValue();
                swapped = swaps && shown < 1 ? shown : -1;
                if (shown == 1) {
                    before = artBefore = discBefore = null;
                    photoBefore = null;
                }
                invalidate();
            });
            fade.start();
        }
        invalidate();
    }

    /** Skips the rest of a fade. A case that comes in from the side still gets its disc. */
    void settle() {
        if (fade == null) return;
        if (swapped < 0) fade.end();
        else if (swapped < HALF) fade.setCurrentFraction(HALF);
    }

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
            paint.setAlpha(255);
            paint.setColor(fill);
            canvas.drawPath(path, paint);
            drawNote(canvas);
            return;
        }
        // The last one stays until it is nearly covered, or both would be see-through halfway.
        float old = 1 - shown * shown * shown * shown;
        if (shape == CoverArt.SCALLOP && animated) {
            drawScallop(canvas, old);
            return;
        }
        if (art == null) art = CoverArt.make(now, shape, getWidth());
        if (swapped >= 0) {
            drawSwap(canvas);
            return;
        }
        boolean turned = shape == CoverArt.CD && animated;
        if (turned) {
            canvas.save();
            canvas.rotate(angle, getWidth() / 2f, getHeight() / 2f);
        }
        if (artBefore != null) drawArt(canvas, artBefore, old);
        drawArt(canvas, art, shown);
        if (turned) canvas.restore();
        if (shape == CoverArt.CD) {
            drawShine(canvas, 1);
        } else if (passed >= 0) {
            if (glint == null) glint = CoverArt.glint(getWidth());
            matrix.setTranslate((passed * 2.6f - 1.3f) * getWidth(), 0);
            glint.setLocalMatrix(matrix);
            paint.setAlpha(255);
            CoverArt.drawGlint(canvas, glint, getWidth(), paint);
        }
    }

    private void drawShine(Canvas canvas, float alpha) {
        if (shine == null) shine = CoverArt.shine(getWidth());
        paint.setBlendMode(BlendMode.SCREEN); // light only adds
        drawArt(canvas, shine, alpha);
        paint.setBlendMode(BlendMode.SRC_OVER);
    }

    /** The picture stays upright, only its edge turns. */
    private void drawScallop(Canvas canvas, float old) {
        float mid = getWidth() / 2f;
        CoverArt.trace(path, shape, getWidth());
        matrix.setRotate(angle, mid, mid);
        path.transform(matrix);
        if (photo == null) photo = CoverArt.fill(now, getWidth());
        if (before != null) {
            if (photoBefore == null) photoBefore = CoverArt.fill(before, getWidth());
            fillPath(canvas, photoBefore, old);
        }
        fillPath(canvas, photo, shown);
    }

    private void fillPath(Canvas canvas, Shader s, float alpha) {
        paint.setShader(s);
        paint.setAlpha(Math.round(alpha * 255));
        canvas.drawPath(path, paint);
        paint.setShader(null);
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
