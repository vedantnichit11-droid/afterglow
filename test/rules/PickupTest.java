package app.musicbox;

import java.util.Random;

/**
 * Plays made-up movements to Pickup, at 25 readings a second. Lifts take half a second to four seconds, as people do.
 * Run it with build\classes on the class path.
 */
class PickupTest {
    /** Seconds between readings: the phone's sensors get faster once something moves. */
    private static double STEP = 0.04;
    private static int wrong;

    /** A phone in the hand of someone, or not. Angles: 0 lies on its back, 90 stands upright, below 0 hangs down. */
    static final class Phone {
        final Pickup pickup = new Pickup();
        final Random random;
        final double biasX, biasY, biasZ;
        double lean, roll, now = 1;
        /** Shaking, in m/s2 and radians a second. */
        double shake = 0.03, twist = 0.003;
        boolean gyro = true, covered, tilted, answered = true;
        double lit = -1;

        Phone(int seed, double lean) {
            random = new Random(seed);
            this.lean = lean;
            biasX = random.nextGaussian() * 0.006;
            biasY = random.nextGaussian() * 0.006;
            biasZ = random.nextGaussian() * 0.006;
        }

        private double noise(double much) { return random.nextGaussian() * much; }

        /** @param up how fast it speeds up in the room, up and towards the viewer */
        void step(double newLean, double newRoll, double up, double towards) {
            now += STEP;
            long t = (long) (now * 1e9);
            double wx = Math.toRadians(newLean - lean) / STEP, wy = Math.toRadians(newRoll - roll) / STEP;
            lean = newLean;
            roll = newRoll;
            if (gyro) pickup.turned((float) (wx + biasX + noise(twist)), (float) (wy + biasY + noise(twist)), (float) (biasZ + noise(twist)), t);
            double a = Math.toRadians(lean), r = Math.toRadians(roll), g = 9.807 + up;
            double x = -Math.sin(r) * Math.cos(a) * g, y = Math.sin(a) * g + Math.cos(a) * towards, z = Math.cos(r) * Math.cos(a) * g - Math.sin(a) * towards;
            boolean on = pickup.moved((float) (x + noise(shake)), (float) (y + noise(shake)), (float) (z + noise(shake)), t, tilted, answered, covered);
            if (on && lit < 0) lit = now;
        }

        Phone stay(double seconds) {
            double from = lean, side = roll;
            for (double t = 0; t < seconds; t += STEP) step(from, side, 0, 0);
            return this;
        }

        /** Smoothly, as arms move, by so many metres. */
        Phone go(double to, double toRoll, double seconds, double metres) {
            double from = lean, side = roll;
            for (double t = STEP; t <= seconds + 1e-9; t += STEP) {
                double s = Math.min(1, t / seconds), way = s * s * s * (10 + s * (-15 + 6 * s)), push = 60 * s * (1 - s) * (1 - 2 * s) * metres / seconds / seconds;
                step(from + (to - from) * way, side + (toRoll - side) * way, push, push / 2);
            }
            return this;
        }

        /** To and fro. */
        Phone shaken(double seconds, double times, double much, double degrees) {
            double from = lean, side = roll;
            for (double t = 0; t < seconds; t += STEP) {
                double s = Math.sin(2 * Math.PI * times * t);
                step(from + degrees * s, side + degrees / 2 * s, much * s, much * Math.cos(2 * Math.PI * times * t));
            }
            step(from, side, 0, 0);
            return this;
        }

        /** Speeding up, slowing down or a bend: pushes it, but turns nothing. */
        Phone pushed(double seconds, double much) {
            for (double t = 0; t < seconds; t += STEP) step(lean, roll, noise(0.3), much * Math.sin(Math.PI * t / seconds));
            return this;
        }
    }

    interface Story { void play(Phone p, Random r); }

    private static void check(String what, double from, boolean lights, Story story) {
        int all = 200;
        boolean[] good = new boolean[all];
        double[] lateness = new double[all];
        java.util.stream.IntStream.range(0, all).parallel().forEach(i -> {
            Phone p = new Phone(i, from);
            p.stay(3);
            boolean early = p.lit >= 0;
            story.play(p, new Random(i * 31L + 7));
            double end = p.now;
            if (lights) p.stay(1);
            good[i] = !early && lights == p.lit >= 0;
            if (p.lit >= 0) lateness[i] = p.lit - end;
        });
        int right = 0;
        double late = 0;
        for (int i = 0; i < all; i++) {
            if (good[i]) right++;
            late += lateness[i];
        }
        boolean ok = right >= all * (lights ? 0.99 : 1);
        if (!ok) wrong++;
        System.out.printf("%s %s: %s %.1f %%%s%n", ok ? "ok   " : "WRONG", what, lights ? "lights" : "stays dark", 100.0 * right / all,
                lights ? String.format(", %.0f ms after the hand stops", 1000 * late / Math.max(1, right)) : "");
    }

    private static double some(Random r, double from, double to) { return from + (to - from) * r.nextDouble(); }

    /** To where someone reads it, in a time people take, by the way an arm goes. */
    private static void lift(Phone p, Random r) {
        p.twist = 0.03;
        p.shake = 0.15;
        p.go(some(r, 32, 65), some(r, -15, 15), some(r, 0.5, 4), some(r, 0.1, 0.4));
    }

    /** Lying on the back, held over the face: the screen looks down. */
    private static void overhead(Phone p, Random r) {
        p.twist = 0.03;
        p.shake = 0.15;
        p.go(some(r, 95, 145), some(r, -30, 30), some(r, 0.5, 3), some(r, 0.1, 0.4));
    }

    /** Lying on the side: the phone lies on its long edge, so to speak. */
    private static void sideways(Phone p, Random r) {
        p.twist = 0.03;
        p.shake = 0.15;
        p.go(some(r, -8, 8), (r.nextBoolean() ? 1 : -1) * some(r, 50, 110), some(r, 0.5, 3), some(r, 0.1, 0.3));
    }

    private static void car(Phone p) {
        p.shake = 0.6;
        p.twist = 0.04;
    }

    public static void main(String[] x) {
        for (double step : x.length > 0 ? new double[]{Double.parseDouble(x[0])} : new double[]{0.04, 0.02}) {
            STEP = step;
            System.out.println(Math.round(1 / step) + " readings a second");
            all();
        }
        System.out.println(wrong == 0 ? "all right" : wrong + " wrong");
        System.exit(wrong);
    }

    private static void all() {
        check("picked up from a table", 0, true, PickupTest::lift);
        check("picked up from a cushion", 15, true, (p, r) -> { p.go(some(r, 5, 18), some(r, -10, 10), 1, 0).stay(3); lift(p, r); });
        check("picked up lying on its face", 178, true, PickupTest::lift);
        check("raised from hanging down", -75, true, PickupTest::lift);
        check("raised while walking", -75, true, (p, r) -> { p.shake = 1; p.twist = 0.1; p.shaken(3, 1, 1.5, 8); lift(p, r); });
        check("pulled out, upright", 95, true, PickupTest::lift);
        check("picked up in a moving car", 12, true, (p, r) -> { car(p); p.stay(8); p.go(some(r, 42, 65), some(r, -15, 15), some(r, 0.5, 4), 0.3); p.shake = 0.5; });
        check("without a gyroscope", 0, true, (p, r) -> { p.gyro = false; p.stay(1); p.go(some(r, 40, 65), 0, some(r, 0.5, 3), 0.2); });
        check("from a stand, after a hand was felt", 70, true, (p, r) -> { p.pickup.mark(); p.twist = 0.03; p.shake = 0.15; p.go(some(r, 35, 50), 0, some(r, 0.5, 3), 0.2); });
        check("tilt sensor woke it, already up", 45, true, (p, r) -> { p.tilted = true; p.twist = 0.03; });

        check("in bed on the back, picked up from beside", 0, true, PickupTest::overhead);
        check("in bed on the side, picked up from beside", 0, true, PickupTest::sideways);
        check("in bed on the back, from its face", 178, true, PickupTest::overhead);
        check("in bed on the back, distance unknown", 0, true, (p, r) -> { p.answered = false; overhead(p, r); });
        check("in bed on the side, distance unknown", 0, true, (p, r) -> { p.answered = false; sideways(p, r); });
        check("in bed on the back, tilt sensor woke it", 125, true, (p, r) -> { p.pickup.forget(); p.lit = -1; p.tilted = true; p.twist = 0.03; });

        check("in bed, put down beside from over the face", 125, false, (p, r) -> p.go(some(r, 0, 8), 0, some(r, 0.5, 2), 0.3).stay(2));
        check("in bed, put down beside from the side", 0, false, (p, r) -> { p.go(0, 80, 1, 0); p.stay(6); p.lit = -1; p.go(some(r, 0, 8), 0, some(r, 0.5, 2), 0.3).stay(2); });
        check("picked up fast and put straight into a pocket", 0, false, (p, r) -> { p.twist = 0.03; p.go(some(r, 88, 100), 0, some(r, 0.25, 0.5), 0.3); p.covered = true; p.stay(2); });
        check("turned over quickly", 0, false, (p, r) -> p.go(some(r, 174, 180), 0, some(r, 0.3, 0.6), 0.15).stay(2));
        check("handed over flat", 0, false, (p, r) -> p.go(some(r, 8, 18), some(r, -12, 12), some(r, 0.4, 1), 0.5).go(some(r, 0, 10), 0, 0.6, 0.3).stay(2));
        check("held over the face, moving a little", 125, false, (p, r) -> { p.twist = 0.05; p.shaken(6, 0.4, 0.5, 12); });
        check("put on its face", 45, false, (p, r) -> p.go(some(r, 174, 180), 0, some(r, 0.5, 2), 0.3).stay(2));
        check("picked up and put on its face", 0, false, (p, r) -> p.go(some(r, 174, 180), 0, some(r, 0.5, 2), 0.3).stay(2));
        check("upright into a pocket from the table", 0, false, (p, r) -> { p.covered = true; p.go(95, 0, some(r, 0.4, 1), 0.3).stay(3); });
        check("walking, upright in the hand", 95, false, (p, r) -> { p.shake = 1; p.twist = 0.1; p.shaken(8, 1.8, 3, some(r, 4, 12)).stay(1); });
        check("bumpy road, lying on its long edge", 0, false, (p, r) -> { p.go(0, 85, 1, 0); p.stay(6); p.lit = -1; car(p); p.shaken(4, 2, 4, some(r, 4, 12)).stay(1); });
        check("lying in bed beside someone who turns", 3, false, (p, r) -> { p.shake = 0.15; p.shaken(4, 0.5, 0.8, some(r, 4, 14)).stay(2); });
        check("lying on a table", 0, false, (p, r) -> p.stay(20));
        check("nudged on a table", 0, false, (p, r) -> p.shaken(1, 2, 2, 6).stay(1));
        check("shaken on the table", 2, false, (p, r) -> p.shaken(some(r, 0.5, 3), some(r, 2, 6), some(r, 4, 14), some(r, 2, 9)).stay(2));
        check("carried off flat", 0, false, (p, r) -> p.go(some(r, 0, 12), some(r, -8, 8), 1, 0.4).stay(2));
        check("put down", 45, false, (p, r) -> p.go(0, 0, some(r, 0.5, 2), 0.3).stay(2));
        check("lowered to the side", 45, false, (p, r) -> p.go(-75, 0, some(r, 0.5, 2), 0.3).stay(2));
        check("held in the hand, moving a little", 45, false, (p, r) -> { p.twist = 0.05; p.shaken(6, 0.4, 0.5, 12); });
        check("lifted while covered", 0, false, (p, r) -> { p.covered = true; lift(p, r); p.stay(2); });
        check("put upright into a pocket", 0, false, (p, r) -> { p.go(some(r, 40, 60), 0, 0.3, 0.1); p.covered = true; p.lit = -1; p.go(95, 0, some(r, 0.4, 1), 0.3).stay(2); });
        check("walking, hanging from the hand", -75, false, (p, r) -> { p.shake = 1; p.twist = 0.15; p.shaken(8, 1, 3, 25); });
        check("walking, upright in a pocket", 95, false, (p, r) -> { p.covered = true; p.shake = 1.5; p.shaken(6, 1, 3, 18); });
        for (int lies : new int[]{0, 8, 14, 20, 75, 86}) {
            check("car braking hard, phone at " + lies, lies, false, (p, r) -> { car(p); p.stay(4); p.pushed(some(r, 1, 4), some(r, -7, 7)).stay(3); });
            check("pothole or puddle, phone at " + lies, lies, false, (p, r) -> { car(p); p.stay(4); p.shaken(some(r, 0.2, 0.8), some(r, 1.5, 5), some(r, 5, 18), some(r, 1, 9)).stay(3); });
        }
    }
}
