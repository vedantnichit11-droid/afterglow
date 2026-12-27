package app.musicbox;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.View;

/** Shows brightness or volume as a thin line in the free strip beside the box, for as long as a finger changes it. */
final class SideLine extends View {
    private static final int TALL_DP = 168, THICK_DP = 5, ICON_DP = 20, GAP_DP = 14;
    private static final long STAYS_MS = 500;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d = getResources().getDisplayMetrics().density;
    private final Drawable sun, sound;
    /** Between the screen's edge and the middle of the line. */
    private final float inset;
    private boolean right;
    private float value;

    SideLine(Context c, float inset) {
        super(c);
        this.inset = inset;
        sun = c.getDrawable(R.drawable.ic_bright).mutate();
        sound = c.getDrawable(R.drawable.ic_volume).mutate();
        setAlpha(0);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setColor(0xFFFFFFFF);
    }

    void setColor(int color) {
        paint.setColor(color);
        sun.setTint(color);
        sound.setTint(color);
        invalidate();
    }

    void show(boolean right, float value) {
        if (this.right != right && getAlpha() > 0) setAlpha(0);
        this.right = right;
        this.value = value;
        if (getAlpha() < 1) animate().alpha(1).setStartDelay(0).setDuration(120);
        invalidate();
    }

    void hide() { animate().alpha(0).setStartDelay(STAYS_MS).setDuration(350); }

    @Override protected void onDraw(Canvas canvas) {
        int color = paint.getColor();
        float x = right ? getWidth() - inset : inset, half = THICK_DP * d / 2;
        float top = (getHeight() - TALL_DP * d) / 2, bottom = top + TALL_DP * d;
        paint.setColor(Scheme.alpha(color, 0x38));
        canvas.drawRoundRect(x - half, top, x + half, bottom, half, half, paint);
        paint.setColor(color);
        if (value > 0) {
            float from = Math.min(bottom - 2 * half, bottom - (bottom - top) * value);
            canvas.drawRoundRect(x - half, from, x + half, bottom, half, half, paint);
        }
        Drawable icon = right ? sound : sun;
        int size = Math.round(ICON_DP * d), l = Math.round(x - size / 2f), t = Math.round(bottom + GAP_DP * d);
        icon.setBounds(l, t, l + size, t + size);
        icon.draw(canvas);
    }
}
