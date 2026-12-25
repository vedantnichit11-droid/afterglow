package app.musicbox;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.HapticFeedbackConstants;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageButton;
import android.widget.ImageView;

/** Material 3 Expressive button: its corners tighten when pressed, and can change with state. */
final class MorphButton extends ImageButton {
    private final GradientDrawable shape = new GradientDrawable();
    private final RippleDrawable ripple = new RippleDrawable(ColorStateList.valueOf(0), shape, null);
    private final float d = getResources().getDisplayMetrics().density;
    private float rest, now;
    private ValueAnimator morph;

    MorphButton(Context c, int icon, String label, int corner, Runnable onClick) {
        super(c);
        rest = now = corner;
        shape.setCornerRadius(corner * d);
        setBackground(ripple);
        setImageResource(icon);
        setContentDescription(label);
        setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int pad = Math.round(14 * d);
        setPadding(pad, pad, pad, pad);
        setOnClickListener(v -> {
            performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            onClick.run();
        });
    }

    void setColors(int fill, int icon) {
        shape.setColor(fill);
        setImageTintList(ColorStateList.valueOf(icon));
        ripple.setColor(ColorStateList.valueOf(Scheme.alpha(icon, 0x30)));
    }

    /** Corner size in dp when nobody is pressing. */
    void setCorner(int dp) {
        if (rest == dp) return;
        rest = dp;
        if (isLaidOut()) morphTo(dp);
        else {
            now = dp;
            shape.setCornerRadius(dp * d);
        }
    }

    @Override public void setPressed(boolean pressed) {
        boolean changed = pressed != isPressed();
        super.setPressed(pressed);
        if (changed && shape != null) morphTo(pressed ? 10 : rest);
    }

    private void morphTo(float to) {
        if (morph != null) morph.cancel();
        morph = ValueAnimator.ofFloat(now, to);
        morph.setDuration(260);
        morph.setInterpolator(new OvershootInterpolator(1.4f));
        morph.addUpdateListener(a -> {
            now = Math.max(0, (float) a.getAnimatedValue());
            shape.setCornerRadius(now * d);
        });
        morph.start();
    }
}
