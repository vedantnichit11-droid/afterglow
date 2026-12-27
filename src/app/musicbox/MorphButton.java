package app.musicbox;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.HapticFeedbackConstants;
import android.widget.ImageButton;
import android.widget.ImageView;

/** Material 3 Expressive button: it changes its shape or size when pressed, and can change with state. */
final class MorphButton extends ImageButton {
    static final int PILLS = 0, ICONS = 1, SCALLOP = 2;
    static final String[] NAMES = {"Pills", "Just icons", "Scallop"};
    /** Light of the whole screen compared with the first one, measured over six albums. */
    static final float[] LIGHT = {1, 0.84f, 0.9f};

    /** What a press changes: the corners, in dp, the waves of a scallop, or the button's size. */
    static final int CORNER = 0, WAVES = 1, SIZE = 2;

    private final int morphs;
    private final Drawable shape;
    private final RippleDrawable ripple;
    private final float d = getResources().getDisplayMetrics().density, pressed;
    private float rest, now;
    private ValueAnimator morph, swap;

    /**
     * @param rest value of what it morphs when nobody is pressing
     * @param pressed and when somebody is
     * @param iconDp of the icon, on a button this tall
     */
    MorphButton(Context c, int icon, String label, int morphs, float rest, float pressed, int iconDp, int tallDp, Runnable onClick) {
        super(c);
        this.morphs = morphs;
        this.rest = now = rest;
        this.pressed = pressed;
        shape = morphs == WAVES ? new Scallop() : new GradientDrawable();
        if (morphs == SIZE) ((GradientDrawable) shape).setCornerRadius(tallDp * d);
        ripple = new RippleDrawable(ColorStateList.valueOf(0), shape, null);
        apply();
        setBackground(ripple);
        setImageResource(icon);
        setContentDescription(label);
        setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = Math.round((tallDp - iconDp) / 2f * d);
        setPadding(pad, pad, pad, pad);
        setOnClickListener(v -> {
            performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            onClick.run();
        });
    }

    /** @param fill 0 for an icon on its own */
    void setColors(int fill, int icon) {
        if (shape instanceof Scallop) ((Scallop) shape).setColor(fill);
        else ((GradientDrawable) shape).setColor(fill);
        setImageTintList(ColorStateList.valueOf(icon));
        ripple.setColor(ColorStateList.valueOf(fill == 0 ? 0 : Scheme.alpha(icon, 0x30)));
    }

    /** Turns into another icon. */
    void setIcon(int image) {
        if (!isShown() || !isLaidOut() || getDrawable() == null) {
            if (swap != null) swap.cancel();
            setImageResource(image);
            return;
        }
        if (swap != null) swap.end();
        IconSwap both = new IconSwap(getDrawable(), getContext().getDrawable(image));
        setImageDrawable(both);
        swap = ValueAnimator.ofFloat(0, 1);
        swap.setDuration(280);
        swap.setInterpolator(Motion.GLIDE);
        swap.addUpdateListener(a -> {
            both.setShare((float) a.getAnimatedValue());
            if (a.getAnimatedFraction() == 1) setImageResource(image);
        });
        swap.start();
    }

    void setRest(float to) {
        if (rest == to) return;
        rest = to;
        if (isLaidOut()) morphTo(to);
        else {
            now = to;
            apply();
        }
    }

    @Override public void setPressed(boolean on) {
        boolean changed = on != isPressed();
        super.setPressed(on);
        if (changed && shape != null) morphTo(on ? pressed : rest);
    }

    private void morphTo(float to) {
        if (morph != null) morph.cancel();
        morph = ValueAnimator.ofFloat(now, to);
        boolean down = isPressed();
        morph.setDuration(down ? 160 : 480);
        morph.setInterpolator(down ? Motion.SOFT : Motion.SPRING);
        morph.addUpdateListener(a -> {
            now = Math.max(0, (float) a.getAnimatedValue());
            apply();
        });
        morph.start();
    }

    private void apply() {
        if (morphs == CORNER) ((GradientDrawable) shape).setCornerRadius(now * d);
        else if (morphs == WAVES) ((Scallop) shape).setWaves(now);
        else {
            setScaleX(now);
            setScaleY(now);
        }
    }
}
