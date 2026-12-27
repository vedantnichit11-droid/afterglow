package app.musicbox;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.GestureDetector;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

/**
 * Holds the cover and, on its back, the lyrics. Tells a tap, a hold, a sideways swipe and an
 * up-and-down drag apart, and moves the cover for each.
 */
final class ArtView extends FrameLayout {
    interface Gestures {
        void tapped();
        /** @return whether anything came of it */
        boolean held();
        void swiped(boolean toNext);
        /** Up or down, in pixels since the last call. */
        void scrolled(float dy);
        /** The next song's cover is about to come in, and can't be seen yet. */
        void entering();
    }

    /** How long the place stays empty when no new song turns up, as at the end of a list. */
    private static final long GIVE_UP_MS = 700;
    private static final int FLICK_DP = 500, FLICK_LEAST_DP = 24;
    private static final TimeInterpolator EMPHASISED = new PathInterpolator(0.05f, 0.7f, 0.1f, 1);
    private static final int UNDECIDED = 0, SIDEWAYS = 1, UPRIGHT = 2;

    private final Gestures gestures;
    private final GestureDetector touch;
    private final float d = getResources().getDisplayMetrics().density;
    /** How far the cover goes before it has faded away, how closely it follows the finger, and how far skips. */
    private final float out, follow, enough;

    private float shift, grabbed, downX, startX, x, flick;
    private int way;
    /** Waiting for the next song after a skip, and what has happened so far. */
    private boolean away, gone, arrived;
    private boolean turning, ignoring;
    private ValueAnimator slider;
    private final Runnable giveUp = () -> comeBack(false);

    /** @param big the big cover follows the finger all the way; a small one has no room to */
    ArtView(Context c, boolean big, Gestures gestures) {
        super(c);
        this.gestures = gestures;
        setClipChildren(false); // some covers cast a light
        out = (big ? 170 : 24) * d;
        follow = big ? 1 : 0.33f;
        enough = (big ? 64 : 36) * d;
        touch = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                gestures.tapped();
                return true;
            }
            @Override public void onLongPress(MotionEvent e) {
                if (gestures.held()) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            }
            @Override public boolean onScroll(MotionEvent from, MotionEvent to, float dx, float dy) {
                if (way == UNDECIDED) {
                    way = Math.abs(to.getX() - downX) > Math.abs(dy) ? SIDEWAYS : UPRIGHT;
                    startX = to.getX();
                }
                if (way == SIDEWAYS) setShift(grabbed + (to.getX() - startX) * follow);
                else gestures.scrolled(dy);
                return true;
            }
            @Override public boolean onFling(MotionEvent from, MotionEvent to, float vx, float vy) {
                flick = vx;
                return true;
            }
        });
        // Otherwise the second of two quick taps is taken for a double tap, and does nothing.
        touch.setOnDoubleTapListener(null);
    }

    /** Only the lyrics are more than one picture. See CoverView. */
    @Override public boolean hasOverlappingRendering() {
        if (((CoverView) getChildAt(0)).hasOverlappingRendering()) return true;
        return getChildCount() > 1 && getChildAt(1).getVisibility() == VISIBLE;
    }

    // ---- touch ----

    /** The cover and the lyrics never see a finger. Their click listeners are for screen readers. */
    @Override public boolean onInterceptTouchEvent(MotionEvent e) { return true; }

    @Override public boolean onTouchEvent(MotionEvent e) {
        // Android measures from this view's edge, which moves along with the finger. Undo that.
        e.offsetLocation(getTranslationX(), 0);
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            ignoring = turning || away;
            if (!ignoring && slider != null) slider.cancel();
            grabbed = shift;
            downX = startX = e.getX();
            way = UNDECIDED;
            flick = 0;
        }
        if (ignoring) return true;
        x = e.getX();
        touch.onTouchEvent(e);
        if (action == MotionEvent.ACTION_UP) release();
        else if (action == MotionEvent.ACTION_CANCEL) slideHome();
        return true;
    }

    private void release() {
        float went = x - startX;
        boolean backwards = flick * went < 0 && Math.abs(flick) > 100 * d;
        boolean flicked = Math.abs(flick) > FLICK_DP * d && Math.abs(x - downX) > FLICK_LEAST_DP * d;
        if (way == SIDEWAYS && !backwards && (Math.abs(went) > enough || flicked)) {
            performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            skip(x < downX);
        } else {
            slideHome();
        }
    }

    // ---- skipping ----

    private void skip(boolean toNext) {
        away = true;
        gone = arrived = false;
        postDelayed(giveUp, GIVE_UP_MS);
        slide(toNext ? -out : out, 140, new AccelerateInterpolator(), () -> {
            gone = true;
            if (arrived) comeBack(true);
        });
        gestures.swiped(toNext);
    }

    /** The next song is here. Does nothing unless a swipe asked for it. */
    void arrive() {
        if (!away) return;
        arrived = true;
        if (gone) comeBack(true);
    }

    /** @param fromOtherSide as a new cover; otherwise the old one returns the way it went */
    private void comeBack(boolean fromOtherSide) {
        away = false;
        removeCallbacks(giveUp);
        if (fromOtherSide) {
            gestures.entering();
            setShift(-shift);
        }
        slide(0, 380, EMPHASISED, null);
    }

    private void slideHome() { if (shift != 0) slide(0, 300, EMPHASISED, null); }

    private void slide(float to, long ms, TimeInterpolator how, Runnable then) {
        if (slider != null) slider.cancel();
        slider = ValueAnimator.ofFloat(shift, to);
        slider.setDuration(ms);
        slider.setInterpolator(how);
        slider.addUpdateListener(a -> setShift((float) a.getAnimatedValue()));
        if (then != null) {
            slider.addListener(new AnimatorListenerAdapter() {
                private boolean cancelled;
                @Override public void onAnimationCancel(Animator a) { cancelled = true; }
                @Override public void onAnimationEnd(Animator a) { if (!cancelled) then.run(); }
            });
        }
        slider.start();
    }

    private void setShift(float to) {
        shift = Math.max(-out, Math.min(out, to));
        setTranslationX(shift);
        float share = shift / out;
        setAlpha(1 - share * share);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(giveUp);
        if (slider != null) slider.cancel();
        super.onDetachedFromWindow();
    }

    // ---- turning over ----

    /** @param halfway runs when the edge faces the viewer, to swap the sides */
    void flip(boolean back, Runnable halfway) {
        if (turning || away || shift != 0) return;
        turning = true;
        int side = back ? -1 : 1;
        animate().rotationY(90 * side).setDuration(170).setInterpolator(new AccelerateInterpolator())
                .withEndAction(() -> {
                    halfway.run();
                    setRotationY(-90 * side);
                    animate().rotationY(0).setDuration(260).setInterpolator(new DecelerateInterpolator())
                            .withEndAction(() -> turning = false);
                });
    }
}
