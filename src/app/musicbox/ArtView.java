package app.musicbox;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.GestureDetector;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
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
        /** The finger left while going up or down, at this many pixels a second. */
        void flung(float speed);
        /** The last song's cover is out of sight. */
        void left();
        /** The next song's cover is about to come in, and can't be seen yet. */
        void entering();
        /** With a disc in a case, or behind lyrics, only that moves: from inside, 0, to all the way out, -1 or 1. */
        void pulled(float share);
    }

    /**
     * How long the place stays empty when no new song turns up, as at the end of a list. The last cover coming back
     * while the next one is still loading looks as if the swipe had failed.
     */
    private static final long GIVE_UP_MS = 1_600;
    /** With word that the next song is on its way, but not here yet. */
    private static final long LOADING_MS = 4_000;
    /** The longest and shortest way out. In between, the finger's own speed decides. */
    private static final long LEAVE_MS = 240, DISC_LEAVE_MS = 320, FASTEST_MS = 150;
    /** Time for the first picture of a new song, which takes longer than the others. */
    private static final long SETTLE_MS = 50;
    private static final int FLICK_DP = 500, FLICK_LEAST_DP = 24, AGAIN_DP = 40, BACK_DP = 300;
    private static final int UNDECIDED = 0, SIDEWAYS = 1, UPRIGHT = 2;

    private final Gestures gestures;
    private final GestureDetector touch;
    private final float d = getResources().getDisplayMetrics().density;
    /** How far the cover goes before it has faded away, how closely it follows the finger, and how far skips. */
    private final float enough;
    private final boolean big;
    private float out, follow;
    private boolean discOnly;

    private float shift, grabbed, downX, downY, startX, x, flick;
    private int way;
    /** The furthest this touch has been from where it began, and whether it was a tap. */
    private float far;
    private boolean tapped;
    private static final int SLIP_DP = 16;
    private static final long SLIP_MS = 300;
    /** Waiting for the next song after a skip, and what has happened so far. */
    private boolean away, gone, arrived;
    private boolean turning, ignoring, again;
    private ValueAnimator slider;
    private final Runnable giveUp = () -> comeBack(false);

    /**
     * @param big the big cover follows the finger all the way; a small one has no room to
     * @param disc how far a disc goes in pixels, if only that moves and the cover stays; otherwise 0
     */
    ArtView(Context c, boolean big, float disc, Gestures gestures) {
        super(c);
        this.gestures = gestures;
        setClipChildren(false); // some covers cast a light
        this.big = big;
        setDisc(disc);
        enough = (big ? 64 : 36) * d;
        touch = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                tap();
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
                if (way == UPRIGHT) gestures.flung(vy);
                return true;
            }
        });
        // Otherwise the second of two quick taps is taken for a double tap, and does nothing.
        touch.setOnDoubleTapListener(null);
    }

    /** Only while nothing moves. @param disc how far a disc goes in pixels, or 0 if the cover moves itself */
    void setDisc(float disc) {
        discOnly = disc > 0;
        out = discOnly ? disc : (big ? 170 : 24) * d;
        follow = big ? 1 : discOnly ? 0.6f : 0.33f;
    }

    /** Only the lyrics are more than one picture. See CoverView. */
    @Override public boolean hasOverlappingRendering() {
        if (getChildAt(getChildCount() - 1).getVisibility() == VISIBLE) return false; // a hat reaches past the cover
        if (((CoverView) getChildAt(0)).hasOverlappingRendering()) return true;
        return getChildAt(1).getVisibility() == VISIBLE;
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
            downY = e.getY();
            again = away && !turning;
            way = UNDECIDED;
            flick = far = 0;
            tapped = false;
        }
        far = Math.max(far, Math.max(Math.abs(e.getX() - downX), Math.abs(e.getY() - downY)));
        if (ignoring) {
            if (action == MotionEvent.ACTION_UP && again) skipAgain(e.getX() - downX, e.getY() - downY);
            return true;
        }
        x = e.getX();
        touch.onTouchEvent(e);
        if (action == MotionEvent.ACTION_UP) {
            // A quick finger slips a little. That is too far for Android's idea of a tap, but too short for anything else.
            if (!tapped && far < SLIP_DP * d && e.getEventTime() - e.getDownTime() < SLIP_MS) tap();
            if (!tapped) release();
        }
        else if (action == MotionEvent.ACTION_CANCEL) slideHome();
        return true;
    }

    /** From where it is, the cover first goes home: a tap may come while it still slides. */
    private void tap() {
        tapped = true;
        if (shift == 0) gestures.tapped();
        else slide(0, Math.round(40 + 160 * Math.abs(shift / out)), Motion.SOFT, gestures::tapped);
    }

    /** Several songs on in a row, faster than the covers can follow. */
    private void skipAgain(float dx, float dy) {
        if (Math.abs(dx) < AGAIN_DP * d || Math.abs(dx) < Math.abs(dy)) return;
        performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
        if (away) {
            removeCallbacks(giveUp);
            postDelayed(giveUp, GIVE_UP_MS);
        }
        gestures.swiped(dx < 0);
    }

    private void release() {
        float went = x - startX;
        // A finger often twitches back a little as it leaves.
        boolean backwards = flick * went < 0 && Math.abs(flick) > BACK_DP * d;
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
        float to = toNext ? -out : out, way = Math.max(1, Math.abs(to - shift));
        // Goes on at the speed the finger had, and only gets faster. Starting from a standstill is felt as a jerk.
        float speed = flick * (to - shift) > 0 ? Math.abs(flick) * follow / 1000 : 0;
        float ms = Math.max(FASTEST_MS, Math.min(discOnly ? DISC_LEAVE_MS : LEAVE_MS, way / Math.max(speed, 0.01f)));
        float first = Math.min(1, speed * ms / way);
        slide(to, Math.round(ms), t -> first * t + (1 - first) * t * t, () -> {
            gone = true;
            gestures.left();
            if (arrived && away) comeBack(true);
        });
        gestures.swiped(toNext);
    }

    /** Still on its way out. Showing a new song takes a moment, which would be seen as a stutter. */
    boolean isLeaving() { return away && !gone; }

    /** Gone after a swipe, so what changes now isn't seen. */
    boolean isOutOfSight() { return away && gone && !discOnly; }

    /** Waiting for the next song after a swipe. */
    boolean isAway() { return away; }

    /** The next song is known, or the player is still fetching it: worth waiting for. */
    void keepWaiting() {
        if (!away || arrived) return;
        removeCallbacks(giveUp);
        postDelayed(giveUp, LOADING_MS);
    }

    /** The next song is here. Does nothing unless a swipe asked for it, and says so. */
    boolean arrive() {
        if (!away) return false;
        arrived = true;
        if (gone) comeBack(true);
        return true;
    }

    /** @param fromOtherSide as a new cover; otherwise the old one returns the way it went */
    private void comeBack(boolean fromOtherSide) {
        away = false;
        removeCallbacks(giveUp);
        if (fromOtherSide) {
            gestures.entering();
            setShift(-shift);
        }
        slide(0, discOnly ? 620 : 460, Motion.SOFT, null);
        if (fromOtherSide) slider.setStartDelay(SETTLE_MS);
    }

    private void slideHome() { if (shift != 0) slide(0, 340, Motion.SOFT, null); }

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
        if (!discOnly) ((HatView) getChildAt(getChildCount() - 1)).follow(to);
        shift = Math.max(-out, Math.min(out, to));
        float share = shift / out;
        if (discOnly) {
            gestures.pulled(share);
            return;
        }
        setTranslationX(shift);
        setAlpha(1 - share * share);
        float size = 1 - 0.06f * Math.abs(share); // a little further away
        setScaleX(size);
        setScaleY(size);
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
        // One move all the way round. In two halves, the speed would change just when the edge faces the viewer.
        ValueAnimator turn = ValueAnimator.ofFloat(0, 180);
        turn.setDuration(500);
        turn.setInterpolator(Motion.TURN);
        boolean[] turned = {false};
        turn.addUpdateListener(t -> {
            float angle = (float) t.getAnimatedValue(), size = 1 - 0.07f * (float) Math.sin(Math.toRadians(angle));
            if (angle >= 90 && !turned[0]) {
                turned[0] = true;
                halfway.run();
            }
            setRotationY(side * (angle < 90 ? angle : angle - 180));
            setScaleX(size);
            setScaleY(size);
            if (t.getAnimatedFraction() == 1) turning = false;
        });
        turn.start();
    }
}
