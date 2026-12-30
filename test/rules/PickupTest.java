package app.musicbox;

import java.util.Random;

/**
 * Plays made-up movements to Pickup, at 25 readings a second. Lifts take half a second to four seconds, as people do.
 * Run it with build\classes on the class path.
 */
class PickupTest {
    private static final double STEP = 0.04;
    private static int wrong;

    /** A phone in the hand of someone, or not. Angles: 0 lies on its back, 90 stands upright, below 0 hangs down. */
    static final class Phone {
        final Pickup pickup = new Pickup();
        final Random random;
        final double biasX, biasY, biasZ;
        double lean, roll, now = 1;
        /** Shaking, in m/s2 and radians a second. */
        double shake = 0.03, twist = 0.003;
        boolean gyro = true, covered, tilted;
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
            boolean on = pickup.moved((float) (x + noise(shake)), (float) (y + noise(shake)), (float) (z + noise(shake)), t, tilted, true, covered);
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
        int right = 0, all = 200;
        double late = 0;
        for (int i = 0; i < all; i++) {
            Phone p = new Phone(i, from);
            p.stay(3);
            boolean early = p.lit >= 0;
            story.play(p, new Random(i * 31L + 7));
            double end = p.now;
            if (lights) p.stay(1);
            if (!early && lights == p.lit >= 0) right++;
            if (p.lit >= 0) late += p.lit - end;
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

    private static void car(Phone p) {
        p.shake = 0.6;
        p.twist = 0.04;
    }

    public static void main(String[] x) {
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
        System.out.println(wrong == 0 ? "all right" : wrong + " wrong");
        System.exit(wrong);
    }
}
