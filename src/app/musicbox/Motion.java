package app.musicbox;

import android.animation.TimeInterpolator;
import android.view.animation.PathInterpolator;

/** How things move. Shared, so that everything feels as if it were made of the same stuff. */
final class Motion {
    /** For what comes in or lets go: quick at first, then evenly slower. */
    static final TimeInterpolator SOFT = new PathInterpolator(0.25f, 0.5f, 0.4f, 1);
    /** From rest to rest. */
    static final TimeInterpolator GLIDE = new PathInterpolator(0.4f, 0, 0.2f, 1);
    /** For what a tap turns over. Near its rest a turn can hardly be seen, so a slow start would look like no answer. */
    static final TimeInterpolator TURN = new PathInterpolator(0.25f, 0.35f, 0.3f, 1);
    /** Goes a little too far, about 4%, and settles, like something with weight on a spring. */
    static final TimeInterpolator SPRING = t ->
            t >= 1 ? 1 : 1 - (float) (Math.exp(-8 * t) * (Math.cos(7.8 * t) + 8 / 7.8 * Math.sin(7.8 * t)));

    private Motion() {}
}
