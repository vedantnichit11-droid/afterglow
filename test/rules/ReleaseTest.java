package app.musicbox;

import java.util.List;

/** Run it with build\classes on the class path. */
class ReleaseTest {
    private static int wrong;

    private static void check(String what, Object wanted, Object got) {
        boolean right = wanted.equals(got);
        if (!right) wrong++;
        System.out.println((right ? "ok     " : "WRONG  ") + what + (right ? "" : ": " + got));
    }

    public static void main(String[] x) {
        check("3.11 is newer than 3.10", true, Release.isNewer("3.11", "3.10"));
        check("3.10 is newer than 3.9", true, Release.isNewer("3.10", "3.9"));
        check("3.11.1 is newer than 3.11", true, Release.isNewer("3.11.1", "3.11"));
        check("4 is newer than 3.99", true, Release.isNewer("4", "3.99"));
        check("the same isn't newer", false, Release.isNewer("3.11", "3.11"));
        check("3.11.0 is the same as 3.11", false, Release.isNewer("3.11.0", "3.11"));
        check("older isn't newer", false, Release.isNewer("3.9", "3.11"));
        check("a name isn't newer", false, Release.isNewer("beta", "3.11"));
        check("nothing isn't newer", false, Release.isNewer("", "3.11"));
        check("a huge number does no harm", false, Release.isNewer("99999999999", "3.11"));
        check("only the first list, without the Markdown", List.of("Lift: pick it up", "See the page, or a.b"),
                Release.news("Hello.\r\n\r\n**New in 3.12**\r\n- **Lift:** pick it up\r\n\r\n* See [the page](https://x.y), or `a.b`\r\n\r\n**Install**\r\n- not this"));
        check("no list", List.of(), Release.news("Just words"));
        System.out.println(wrong == 0 ? "all right" : wrong + " wrong");
        System.exit(wrong);
    }
}
