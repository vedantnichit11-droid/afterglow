package app.musicbox;

import android.view.MotionEvent;

/**
 * One finger up or down the screen: the left half is for brightness, the right half for volume. It takes a clear
 * up or down move to begin, and goes on from the present value, so a clumsy swipe never makes it suddenly loud.
 */
final class SideSlide {
    interface Target {
        /** 0..1, where it is now. */
        float value(boolean right);
        /** @return where it really is after that */
        float set(boolean right, float to);
        void ended(boolean right);
    }

    private static final int BEGIN_DP = 14, EDGE_DP = 40;
    /** The whole range takes this much of the screen's height. */
    private static final float WAY = 0.45f;

    private final Target target;
    private final float d;
    private float downX, downY, lastY, value;
    private boolean watching, sliding, right;

    SideSlide(float density, Target target) {
        d = density;
        this.target = target;
    }

    /** @param allowed false where up and down already mean something else */
    void down(MotionEvent e, int height, boolean allowed) {
        end();
        downX = e.getX();
        downY = e.getY();
        // Swipes from the top and bottom edges are the phone's own.
        watching = allowed && downY > EDGE_DP * d && downY < height - EDGE_DP * d;
    }

    /** @return true if this move is part of a slide */
    boolean move(MotionEvent e, int width, int height) {
        if (sliding) {
            value = target.set(right, Math.max(0, Math.min(1, value + (lastY - e.getY()) / (height * WAY))));
            lastY = e.getY();
            return true;
        }
        if (!watching) return false;
        float x = Math.abs(e.getX() - downX), y = Math.abs(e.getY() - downY);
        if (Math.max(x, y) < BEGIN_DP * d) return false;
        watching = false; // sideways is for skipping
        if (y < 2 * x) return false;
        sliding = true;
        right = downX > width / 2f;
        lastY = e.getY();
        value = target.value(right);
        target.set(right, value);
        return true;
    }

    boolean isSliding() { return sliding; }

    void end() {
        watching = false;
        if (!sliding) return;
        sliding = false;
        target.ended(right);
    }
}
