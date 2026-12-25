package app.musicbox;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewOutlineProvider;

/** Album cover with round corners that fades from one song to the next. */
final class CoverView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();
    private final Drawable note = getContext().getDrawable(R.drawable.ic_note).mutate();
    private Bitmap now, before;
    private float shown = 1;
    private int fill;
    private ValueAnimator fade;

    CoverView(Context c, float radius) {
        super(c);
        setClipToOutline(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
    }

    Bitmap cover() { return now; }

    void setColors(int fill, int icon) {
        this.fill = fill;
        note.setTint(icon);
        if (now == null || before == null) invalidate();
    }

    void show(Bitmap b, boolean smooth) {
        if (fade != null) fade.cancel();
        before = smooth ? now : null;
        now = b;
        shown = 1;
        if (before != null && b != null) {
            shown = 0;
            fade = ValueAnimator.ofFloat(0, 1);
            fade.setDuration(450);
            fade.addUpdateListener(a -> {
                shown = (float) a.getAnimatedValue();
                if (shown == 1) before = null;
                invalidate();
            });
            fade.start();
        }
        invalidate();
    }

    /** Skips the rest of a fade. */
    void settle() { if (fade != null) fade.end(); }

    @Override protected void onDraw(Canvas canvas) {
        if (before != null) draw(canvas, before, 1);
        if (now != null) {
            draw(canvas, now, shown);
            return;
        }
        canvas.drawColor(fill);
        int size = Math.round(getWidth() * 0.42f), l = (getWidth() - size) / 2, t = (getHeight() - size) / 2;
        note.setBounds(l, t, l + size, t + size);
        note.draw(canvas);
    }

    private void draw(Canvas canvas, Bitmap b, float alpha) {
        float scale = Math.max(getWidth() / (float) b.getWidth(), getHeight() / (float) b.getHeight());
        matrix.setScale(scale, scale);
        matrix.postTranslate((getWidth() - b.getWidth() * scale) / 2, (getHeight() - b.getHeight() * scale) / 2);
        paint.setAlpha(Math.round(alpha * 255));
        canvas.drawBitmap(b, matrix, paint);
    }
}
