package app.musicbox;

import java.util.Arrays;
import java.util.Random;

/** Plays made-up movements to Pickup, at 25 readings a second. Run it with build\classes on the class path. */
class PickupTest {
    private static final long STEP = 40_000_000L;
    private static final double JOLT = 1_000;
    private static int wrong;

    /** Angles in degrees over time: 0 lies on its back, 90 stands upright, 180 lies on its face, below 0 hangs down. */
    private static long run(int answerAfter, boolean covered, double... angles) {
        Pickup p = new Pickup();
        Random r = new Random(4);
        long now = 1_000_000_000L;
        int asked = 0;
        for (int i = 0; i < 50; i++) if (step(p, angles[0], r, now += STEP, false, false)) return 0;
        long start = now;
        for (double a : angles) {
            asked = p.isRising() ? asked + 1 : 0;
            boolean answered = asked >= answerAfter;
            if (step(p, a, r, now += STEP, answered, answered && covered)) return (now - start) / 1_000_000;
        }
        return -1;
    }

    private static boolean step(Pickup p, double deg, Random r, long now, boolean answered, boolean covered) {
        if (deg == JOLT) return p.moved(4, 12, 12, now, false, false, answered, covered);
        double a = Math.toRadians(deg);
        return p.moved(noise(0, r), noise(9.8 * Math.sin(a), r), noise(9.8 * Math.cos(a), r), now, false, false, answered, covered);
    }

    private static float noise(double v, Random r) { return (float) (v + r.nextGaussian() * 0.2); }

    private static double[] go(double from, double to, int steps, int stay) {
        steps *= 2; // given in 80 ms
        stay *= 2;
        double[] all = new double[steps + stay];
        for (int i = 0; i < all.length; i++) all[i] = i < steps ? from + (to - from) * i / steps : to;
        return all;
    }

    private static double[] join(double[]... parts) { return Arrays.stream(parts).flatMapToDouble(Arrays::stream).toArray(); }

    private static void check(String what, boolean lights, long ms) {
        boolean right = lights == ms >= 0;
        if (!right) wrong++;
        System.out.println((right ? "ok     " : "WRONG  ") + what + ": " + (ms < 0 ? "stays dark" : "lights after " + ms + " ms"));
    }

    public static void main(String[] x) {
        check("table to 30 degrees", true, run(1, false, go(0, 30, 6, 12)));
        check("table to 45 degrees", true, run(1, false, go(0, 45, 6, 12)));
        check("table to 60, fast", true, run(1, false, go(0, 60, 3, 12)));
        check("table to 40, slowly", true, run(1, false, go(2, 40, 18, 12)));
        check("table to 45, distance sensor silent", true, run(99, false, go(0, 45, 6, 12)));
        check("hanging at the side, then raised", true, run(1, false, go(-80, 50, 8, 12)));
        check("lying on its face, then raised", true, run(1, false, go(178, 50, 8, 12)));
        double[] jolted = go(0, 45, 6, 12);
        jolted[7] = JOLT;
        check("table to 45, with a jolt on the way", true, run(1, false, jolted));
        check("put down", false, run(1, false, go(45, 0, 6, 30)));
        check("lowered to the side", false, run(1, false, go(45, -80, 8, 30)));
        check("held still in the hand", false, run(1, false, go(45, 45, 1, 60)));
        check("in the hand, moving a little", false, run(1, false, join(go(40, 60, 8, 8), go(60, 35, 8, 8), go(35, 50, 8, 20))));
        check("lifted while covered", false, run(1, true, go(0, 45, 6, 30)));
        check("walking, upright in a pocket", false, run(4, true, join(go(95, 74, 6, 6), go(74, 100, 6, 6), go(100, 70, 6, 6), go(70, 95, 6, 20))));
        check("table to pocket, upside down", false, run(1, true, go(0, -85, 6, 30)));
        check("nudged on the table", false, run(1, false, join(go(0, 9, 3, 3), go(9, 0, 3, 20))));
        System.out.println(wrong == 0 ? "all right" : wrong + " wrong");
        System.exit(wrong);
    }
}
