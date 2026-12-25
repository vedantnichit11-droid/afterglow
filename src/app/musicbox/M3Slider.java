package app.musicbox;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.widget.SeekBar;

/**
 * Material 3 Expressive slider that starts in the middle: the coloured part runs from the centre to the
 * tall handle. Touch and talkback come from SeekBar.
 */
final class M3Slider extends SeekBar {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float d = getResources().getDisplayMetrics().density;
    private final Ui ui;

    M3Slider(Context c, Ui ui) {
        super(c);
        this.ui = ui;
        setBackground(null);
        setThumb(null);
        setPadding(0, 0, 0, 0);
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), Math.round(48 * d));
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), mid = getHeight() / 2f, half = 10 * d, handle = 4 * d, gap = 6 * d;
        float x = handle / 2 + (getProgress() - getMin()) / (float) (getMax() - getMin()) * (w - handle);
        float left = x - handle / 2 - gap, right = x + handle / 2 + gap, centre = w / 2;
        part(canvas, 0, Math.min(left, centre - gap / 2), mid, half, 10 * d, 3 * d, ui.secondaryContainer);
        part(canvas, centre - gap / 2 + gap, left, mid, half, 3 * d, 3 * d, ui.primary);
        part(canvas, right, centre - gap / 2, mid, half, 3 * d, 3 * d, ui.primary);
        part(canvas, Math.max(right, centre + gap / 2), w, mid, half, 3 * d, 10 * d, ui.secondaryContainer);
        paint.setColor(ui.primary);
        float tall = (isPressed() ? 22 : 20) * d, wide = (isPressed() ? 1 : 2) * d;
        canvas.drawRoundRect(x - wide, mid - tall, x + wide, mid + tall, wide, wide, paint);
    }

    private void part(Canvas canvas, float l, float r, float mid, float half, float left, float right, int color) {
        if (r - l < 2 * d) return;
        path.rewind();
        path.addRoundRect(l, mid - half, r, mid + half,
                new float[]{left, left, right, right, right, right, left, left}, Path.Direction.CW);
        paint.setColor(color);
        canvas.drawPath(path, paint);
    }
}
