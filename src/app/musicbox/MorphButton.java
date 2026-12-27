package app.musicbox;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.HapticFeedbackConstants;
import android.view.animation.OvershootInterpolator;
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
    private ValueAnimator morph;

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
        morph.setDuration(260);
        morph.setInterpolator(new OvershootInterpolator(1.4f));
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
