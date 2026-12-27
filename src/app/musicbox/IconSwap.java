package app.musicbox;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** One icon turning into another: the old one shrinks away while the new one grows in its place. */
final class IconSwap extends Drawable {
    private final Drawable from, to;
    private float share;

    IconSwap(Drawable from, Drawable to) {
        this.from = from.mutate();
        this.to = to.mutate();
    }

    void setShare(float share) {
        this.share = share;
        invalidateSelf();
    }

    @Override public void draw(Canvas canvas) {
        draw(canvas, from, 1 - share);
        draw(canvas, to, share);
    }

    private void draw(Canvas canvas, Drawable icon, float there) {
        // Each is gone for a moment longer than half of the time, or both would be a grey blur.
        float alpha = Math.max(0, Math.min(1, there * 1.6f - 0.6f)), scale = 0.55f + 0.45f * there;
        if (alpha == 0) return;
        icon.setBounds(getBounds());
        icon.setAlpha(Math.round(255 * alpha));
        canvas.save();
        canvas.scale(scale, scale, getBounds().exactCenterX(), getBounds().exactCenterY());
        icon.draw(canvas);
        canvas.restore();
    }

    @Override public void setTintList(ColorStateList tint) {
        from.setTintList(tint);
        to.setTintList(tint);
    }

    @Override public int getIntrinsicWidth() { return to.getIntrinsicWidth(); }

    @Override public int getIntrinsicHeight() { return to.getIntrinsicHeight(); }

    @Override public void setAlpha(int alpha) {}

    @Override public void setColorFilter(ColorFilter filter) {}

    @SuppressWarnings("deprecation") // still has to be there
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
