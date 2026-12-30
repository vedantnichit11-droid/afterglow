package app.musicbox;

/** Run it with build\classes on the class path. */
class CountTest {
    private static int wrong;

    private static void check(String what, Object wanted, Object got) {
        boolean right = wanted.equals(got);
        if (!right) wrong++;
        System.out.println((right ? "ok     " : "WRONG  ") + what + (right ? "" : ": " + got));
    }

    public static void main(String[] x) {
        long min = 60_000, day = 24 * 60 * min, noon = 20_000 * day + day / 2;
        check("never counted: at once", 0L, LiveCount.wait(0, noon));
        check("4 minutes ago: 6 more", 6 * min, LiveCount.wait(noon - 4 * min, noon));
        check("10 minutes ago: at once", 0L, LiveCount.wait(noon - 10 * min, noon));
        check("the clock was set back: at once, not in a year", 0L, LiveCount.wait(noon + 365 * day, noon));
        check("never counted is the first", true, LiveCount.isFirst(0, noon));
        check("an hour later isn't", false, LiveCount.isFirst(noon - 60 * min, noon));
        check("the next day is", true, LiveCount.isFirst(noon, noon + day));
        check("a minute before midnight, a minute after", true, LiveCount.isFirst(noon + day / 2 - min, noon + day / 2 + min));
        System.out.println(wrong == 0 ? "all right" : wrong + " wrong");
        System.exit(wrong);
    }
}
