package app.musicbox;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.widget.CompoundButton;
import android.widget.Switch;

/** Material 3 switch: wide track, growing thumb, check mark when on. */
final class M3Switch extends CompoundButton {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d = getResources().getDisplayMetrics().density;
    private final Drawable check = getContext().getDrawable(R.drawable.ic_check).mutate();
    private final Ui ui;
    private float on;
    private ValueAnimator slide;

    M3Switch(Context c, Ui ui, boolean checked) {
        super(c);
        this.ui = ui;
        setClickable(true);
        setChecked(checked);
        if (slide != null) slide.end();
    }

    @Override public CharSequence getAccessibilityClassName() { return Switch.class.getName(); }

    @Override public void setChecked(boolean checked) {
        boolean changed = checked != isChecked();
        super.setChecked(checked);
        if (!changed) return;
        if (slide != null) slide.cancel();
        slide = ValueAnimator.ofFloat(on, checked ? 1 : 0);
        slide.setDuration(300);
        slide.setInterpolator(Motion.SOFT);
        slide.addUpdateListener(a -> {
            on = (float) a.getAnimatedValue();
            invalidate();
        });
        slide.start();
    }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(Math.round(52 * d), Math.round(32 * d)); }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight(), r = h / 2;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(ui.cardHigh);
        canvas.drawRoundRect(0, 0, w, h, r, r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * d);
        paint.setColor(ui.outline);
        canvas.drawRoundRect(d, d, w - d, h - d, r, r, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Scheme.alpha(ui.primary, Math.round(255 * on)));
        canvas.drawRoundRect(0, 0, w, h, r, r, paint);

        float x = r + on * (w - 2 * r), size = (8 + 4 * on) * d;
        paint.setColor(on > 0.5f ? ui.onPrimary : ui.outline);
        canvas.drawCircle(x, r, size, paint);
        if (on > 0.5f) {
            int half = Math.round(8 * d), cx = Math.round(x), cy = Math.round(r);
            check.setTint(ui.primary);
            check.setAlpha(Math.round(255 * (on - 0.5f) * 2));
            check.setBounds(cx - half, cy - half, cx + half, cy + half);
            check.draw(canvas);
        }
    }
}
