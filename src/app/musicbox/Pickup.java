package app.musicbox;

/**
 * Tells from the pull of gravity whether a phone was picked up to be looked at: it lay flat, hung down or stood on
 * its head for a moment, and is now held at an angle someone would read from.
 */
final class Pickup {
    private static final long AWAY_NS = 300_000_000L, HOLD_NS = 80_000_000L, LIFT_NS = 3_000_000_000L;
    /** How long to wait for word on whether something covers the phone. The box looks again for itself. */
    private static final long ANSWER_NS = 160_000_000L;
    private static final float GRAVITY = 9.80665f;
    /** Between the screen facing the ceiling, 0, and standing upright, 90. */
    private static final float FLAT = 14, LEANS_FROM = 20, LEANS_TO = 80, UPRIGHT = 87;

    /** From when to when nobody could be reading it, and since when it is held up. 0 if not. */
    private long awayFrom, lastAway, heldFrom;
    float leans;
    boolean wasAway;

    void reset() {
        awayFrom = lastAway = heldFrom = 0;
        wasAway = false;
    }

    /** On its way up, or up already: time to find out whether something covers it. */
    boolean isRising() { return heldFrom != 0 || wasAway && awayFrom == 0; }

    /**
     * @param quick a hand was felt just now, so there is little time to see where the phone lay
     * @param turned the tilt sensor saw it turn, so where it lay doesn't matter
     * @param answered it is known whether the phone is covered
     */
    boolean moved(float x, float y, float z, long now, boolean quick, boolean turned, boolean answered, boolean covered) {
        double all = Math.sqrt(x * x + y * y + z * z);
        // While it is being shaken about, gravity can't be told apart.
        boolean calm = Math.abs(all - GRAVITY) < 3;
        leans = (float) Math.toDegrees(Math.acos(z / all));
        if (calm && (leans < FLAT || leans > UPRIGHT || y < 0)) {
            if (awayFrom == 0) awayFrom = now;
            if (now - awayFrom >= AWAY_NS || quick) lastAway = now;
        } else {
            awayFrom = 0;
        }
        wasAway = lastAway != 0 && now - lastAway < LIFT_NS;
        if (!calm) return false; // the lift itself shakes it, so that doesn't start the count again
        if (leans < LEANS_FROM || leans > LEANS_TO || y < 1.5f || !wasAway && !turned) {
            heldFrom = 0;
            return false;
        }
        if (heldFrom == 0) heldFrom = now;
        long held = now - heldFrom;
        return held >= HOLD_NS && !covered && (answered || held >= ANSWER_NS);
    }
}
