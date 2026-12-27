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
import android.view.View;
import android.view.ViewOutlineProvider;

/** Album cover in one of the CoverArt shapes, that fades from one song to the next. */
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

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) { art = artBefore = null; }

    void setColors(int fill, int icon) {
        this.fill = fill;
        note.setTint(icon);
        if (now == null || before == null) invalidate();
    }

    void show(Bitmap b, boolean smooth) {
        if (fade != null) fade.cancel();
        before = smooth ? now : null;
        artBefore = before == null ? null : art;
        now = b;
        art = null;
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
        if (artBefore != null) drawArt(canvas, artBefore, 1 - shown * shown * shown * shown);
        drawArt(canvas, art, shown);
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
