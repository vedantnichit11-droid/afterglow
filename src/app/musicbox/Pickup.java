package app.musicbox;

/**
 * Tells whether a phone was picked up to be looked at: it lay flat, stood upright or hung down for a moment, was
 * really turned, and is now held still at an angle someone would read from. In bed that is another one: over the face
 * the screen looks down, and on the side the phone lies on its long edge. A pocket, a bag or a table is close to those
 * too, so they take a bigger turn and a longer look.
 *
 * The pull of gravity alone can't tell. In a car that brakes, turns or goes through a pothole it points elsewhere too,
 * by 15 degrees and more, while the phone lies still. The gyroscope only feels real turning, so it has the last word.
 */
final class Pickup {
    private static final float GRAVITY = 9.80665f;
    /** Between the screen facing the ceiling, 0, and standing upright, 90. */
    private static final float FLAT = 22, UPRIGHT = 84, LEANS_FROM = 20, LEANS_TO = 80;
    /** How far it has to be turned: at home, on the move, and without word from the gyroscope. In degrees. */
    private static final float TURN = 15, ROUGH_TURN = 24, BLIND_TURN = 25;
    /** How long it has to be held up then. */
    private static final long HOLD_NS = 120_000_000L, ROUGH_HOLD_NS = 280_000_000L, BLIND_HOLD_NS = 400_000_000L;
    /** How long it has to be out of sight first. Shaking it only passes by there. */
    private static final long AWAY_NS = 400_000_000L;
    /** People take half a second to four seconds to pick a phone up. */
    private static final long LIFT_NS = 4_200_000_000L;
    /** How long to wait for word on whether something covers the phone. The box looks again for itself. */
    private static final long ANSWER_NS = 200_000_000L;
    /** Above this many m/s2 of shaking, on average, it is taken along in a car, a bag or a hand. */
    private static final float ROUGH = 0.2f;
    /** Turned this far, there is little doubt: it needn't be quite still yet. */
    private static final float CLEAR_TURN = 35, SLOWING = 2;
    private static final long CLEAR_HOLD_NS = 60_000_000L;
    /** In bed: over the face up to here, for flat on its face is more; and on the side with this much pull on the edge. */
    private static final float OVER_FACE_TO = 155, ON_EDGE = 5, BED_TURN = 30;
    private static final long BED_HOLD_NS = 200_000_000L, BED_ROUGH_HOLD_NS = 350_000_000L, BED_ANSWER_NS = 450_000_000L;
    /** Just woken by the tilt sensor, it can't know from where the phone was turned. */
    private static final long WOKEN_NS = 3_000_000_000L;
    /** In radians a second: turning fast enough to be a lift, and slow enough to be read. */
    private static final float TURNS = 0.35f, STILL = 0.9f;
    private static final long GAP_NS = 400_000_000L, EVERY_NS = 35_000_000L;

    /** Where gravity pulls, as seen from the phone. */
    private final double[] pull = new double[3];
    /** How the phone was turned since the start, by the gyroscope alone. */
    private final double[] turned = {1, 0, 0, 0, 1, 0, 0, 0, 1};
    private long begunAt, movedAt, turnedAt, awayFrom, heldFrom;
    private float rate, shaking;
    private boolean marked, likely;
    float leans, turn;

    /** The last few seconds of having been out of sight, going round. */
    private static final int PLACES = 128;
    private final long[] placeAt = new long[PLACES];
    private final double[][] placePull = new double[PLACES][3], placeTurned = new double[PLACES][9];
    private final float[] placeShaking = new float[PLACES];
    private final boolean[] placeBlind = new boolean[PLACES], placeInBed = new boolean[PLACES];
    private int place;

    void reset() {
        java.util.Arrays.fill(placeAt, 0);
        awayFrom = heldFrom = 0;
        likely = false;
        // What it knows about the way down stays true.
    }

    /** Starts from nothing, as after a time without readings. */
    void forget() {
        reset();
        movedAt = turnedAt = 0;
        rate = shaking = 0;
    }

    /** A hand was felt: wherever it is now, it may be picked up from there. */
    void mark() { marked = true; }

    boolean isRough() { return shaking > ROUGH; }

    /** No word from the gyroscope. */
    boolean isBlind(long now) { return turnedAt == 0 || now - turnedAt > GAP_NS; }

    /** On its way up, or up already: time to find out whether something covers it. */
    boolean isRising() {
        return heldFrom != 0 || (awayFrom == 0 || !isRough()) && rate > TURNS && lastPlace() != 0 && movedAt - lastPlace() < LIFT_NS;
    }

    /** Turned far enough already, only not held still yet: time to get ready. */
    boolean isLikely() { return likely; }

    private long lastPlace() { return placeAt[(place + PLACES - 1) % PLACES]; }

    /** From the gyroscope, in radians a second. */
    void turned(float x, float y, float z, long now) {
        if (!Float.isFinite(x + y + z)) return; // would spoil everything after it
        double seconds = turnedAt == 0 || now - turnedAt > GAP_NS ? 0 : (now - turnedAt) / 1e9;
        turnedAt = now;
        rate = (float) Math.sqrt(x * x + y * y + z * z);
        double by = rate * seconds;
        if (by < 1e-9) return;
        // Seen from the phone, the world turns the other way.
        double s = Math.sin(-by), c = Math.cos(by), k = 1 - c, ux = x / rate, uy = y / rate, uz = z / rate;
        double[] r = {c + ux * ux * k, ux * uy * k - uz * s, ux * uz * k + uy * s,
                uy * ux * k + uz * s, c + uy * uy * k, uy * uz * k - ux * s,
                uz * ux * k - uy * s, uz * uy * k + ux * s, c + uz * uz * k};
        double[] all = turned.clone();
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) turned[i * 3 + j] = r[i * 3] * all[j] + r[i * 3 + 1] * all[3 + j] + r[i * 3 + 2] * all[6 + j];
        double px = pull[0], py = pull[1], pz = pull[2];
        for (int i = 0; i < 3; i++) pull[i] = r[i * 3] * px + r[i * 3 + 1] * py + r[i * 3 + 2] * pz;
    }

    /**
     * From the motion sensor.
     * @param tilted the tilt sensor saw it turn just now, so where it lay may have been missed
     * @param answered it is known whether the phone is covered
     */
    boolean moved(float x, float y, float z, long now, boolean tilted, boolean answered, boolean covered) {
        if (!Float.isFinite(x + y + z)) return false;
        double all = Math.sqrt(x * x + y * y + z * z), off = Math.abs(all - GRAVITY);
        long since = now - movedAt;
        if (movedAt == 0 || since > GAP_NS) {
            forget();
            begunAt = now;
            pull[0] = x;
            pull[1] = y;
            pull[2] = z;
            since = 40_000_000;
        }
        movedAt = now;
        boolean blind = isBlind(now), calm = off < 1.5;
        float seconds = since / 1e9f;
        shaking += (float) (Math.min(off, 4) - shaking) * (1 - (float) Math.exp(-seconds / 5));
        // While it moves, the gyroscope knows better. A phone at rest slowly takes over what the motion sensor says.
        double tau = blind ? 0.12 : off < 0.25 && rate < 0.05 ? 0.4 : 5;
        if (off < 3) {
            double by = 1 - Math.exp(-seconds / tau);
            pull[0] += (x - pull[0]) * by;
            pull[1] += (y - pull[1]) * by;
            pull[2] += (z - pull[2]) * by;
        }
        double size = Math.sqrt(pull[0] * pull[0] + pull[1] * pull[1] + pull[2] * pull[2]);
        leans = (float) Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, pull[2] / size))));

        if (leans < FLAT || leans > UPRIGHT || pull[1] < 0) {
            if (awayFrom == 0) awayFrom = now;
            if (now - awayFrom >= AWAY_NS || marked) remember(now, blind);
        } else {
            if (marked) remember(now, blind); // from a stand, say
            awayFrom = 0;
        }
        marked = false;

        likely = false;
        if (isInBed()) return heldInBed(now, blind, calm, tilted, answered, covered);
        if (leans < LEANS_FROM || leans > LEANS_TO || pull[1] < 1.5) {
            heldFrom = 0;
            return false;
        }
        int from = farthest(now, blind);
        boolean guess = tilted && from < 0;
        if (from < 0 && !guess) {
            heldFrom = 0;
            return false;
        }
        boolean rough = from >= 0 ? placeShaking[from] > ROUGH : isRough();
        if (from >= 0 && turn < (blind || placeBlind[from] ? BLIND_TURN : rough ? ROUGH_TURN : TURN)) {
            heldFrom = 0;
            return false;
        }
        // From over the face it also comes by here on its way down to the bed.
        boolean clear = from >= 0 && !blind && !placeBlind[from] && !placeInBed[from] && turn >= CLEAR_TURN;
        likely = !blind;
        if (!calm && !clear || rate > (clear ? SLOWING : STILL)) {
            heldFrom = 0;
            return false;
        }
        if (heldFrom == 0) heldFrom = now;
        long held = now - heldFrom;
        return held >= (clear ? CLEAR_HOLD_NS : blind ? BLIND_HOLD_NS : rough || guess ? ROUGH_HOLD_NS : HOLD_NS) && !covered && (answered || held >= ANSWER_NS);
    }

    /** Held as people do lying down, on their back or on their side. */
    private boolean isInBed() {
        if (leans > OVER_FACE_TO || leans < 30) return false;
        return pull[1] >= 1.5 ? leans > LEANS_TO : pull[1] > -4 && Math.abs(pull[0]) > ON_EDGE;
    }

    private boolean heldInBed(long now, boolean blind, boolean calm, boolean tilted, boolean answered, boolean covered) {
        int from = farthest(now, blind);
        boolean turned = from >= 0 && !blind && !placeBlind[from] && turn >= BED_TURN, woken = tilted && now - begunAt < WOKEN_NS;
        likely = turned && rate < SLOWING;
        if (!turned && !woken || !calm || rate > STILL) {
            heldFrom = 0;
            return false;
        }
        if (heldFrom == 0) heldFrom = now;
        // The distance sensor often has nothing to say here, but would tell of a pocket.
        return !covered && now - heldFrom >= (!answered || !turned ? BED_ANSWER_NS : isRough() ? BED_ROUGH_HOLD_NS : BED_HOLD_NS);
    }

    private void remember(long now, boolean blind) {
        if (now - lastPlace() < EVERY_NS) return;
        placeAt[place] = now;
        System.arraycopy(pull, 0, placePull[place], 0, 3);
        System.arraycopy(turned, 0, placeTurned[place], 0, 9);
        placeShaking[place] = shaking;
        placeBlind[place] = blind;
        placeInBed[place] = isInBed();
        place = (place + 1) % PLACES;
    }

    /** Which of the last places it was turned away from the most, see {@link #turn}. Below 0 if there is none. */
    private int farthest(long now, boolean blind) {
        int best = -1;
        turn = 0;
        for (int i = 0; i < PLACES; i++) {
            if (placeAt[i] == 0 || now - placeAt[i] > LIFT_NS) continue;
            float by = blind || placeBlind[i] ? angle(placePull[i], pull) : turnedFrom(i);
            if (best >= 0 && by <= turn) continue;
            best = i;
            turn = by;
        }
        return best;
    }

    /** How far the way down moved since then, counting only what the gyroscope felt. */
    private float turnedFrom(int i) {
        double[] then = placeTurned[i], p = placePull[i], world = new double[3], now = new double[3];
        for (int k = 0; k < 3; k++) world[k] = then[k] * p[0] + then[3 + k] * p[1] + then[6 + k] * p[2];
        for (int k = 0; k < 3; k++) now[k] = turned[k * 3] * world[0] + turned[k * 3 + 1] * world[1] + turned[k * 3 + 2] * world[2];
        return angle(p, now);
    }

    private static float angle(double[] a, double[] b) {
        double dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
        double sizes = Math.sqrt((a[0] * a[0] + a[1] * a[1] + a[2] * a[2]) * (b[0] * b[0] + b[1] * b[1] + b[2] * b[2]));
        return (float) Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, dot / sizes))));
    }

    /** How far the phone now lies from this way down, in degrees. */
    float awayFrom(double[] other) { return angle(other, pull); }

    /** Lies or hangs somewhere without being turned. */
    boolean isResting() { return awayFrom != 0 && movedAt - awayFrom > 2_000_000_000L && rate < 0.1f; }

    double[] pull() { return pull.clone(); }
}
