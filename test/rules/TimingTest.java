package app.musicbox;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Checks how timed lyrics are read. With a folder of "n.lrc" and "n.yaml" files it also says what is in those. */
final class TimingTest {
    private static int wrong;

    private static void check(String what, Object is, Object wanted) {
        if (String.valueOf(is).equals(String.valueOf(wanted))) return;
        wrong++;
        System.out.println(what + ": is " + is + ", not " + wanted);
    }

    public static void main(String[] a) throws Exception {
        if (a.length > 0) {
            for (int i = 0; Files.exists(Path.of(a[0], i + ".lrc")); i++) {
                Path yaml = Path.of(a[0], i + ".yaml");
                Timing t = Timing.of(Files.readString(Path.of(a[0], i + ".lrc")), Files.exists(yaml) ? Files.readString(yaml) : null);
                int lines = 0, worded = 0, words = 0, rests = 0;
                for (int k = 0; k < t.lines.length; k++) {
                    if (t.isBreak(k)) rests++; else lines++;
                    if (t.when[k] != null) { worded++; words += t.from[k].length; }
                }
                System.out.println(i + " " + lines + " " + worded + " " + words + " " + rests);
            }
            return;
        }
        // Breaks: before the first line, after a line that is told to end, and not for a short one.
        Timing t = Timing.of("[00:10.00] One two\n[00:12.50] \n[00:20.00] Three\n[00:23.00]\n[00:25.00] Four", null);
        check("lines", Arrays.toString(t.lines), "[, One two, , Three, Four]");
        check("starts", Arrays.toString(t.at), "[0, 10000, 12500, 20000, 25000]");
        check("break ends", t.end[2], 20000);
        // A slow line isn't a break, unless the next one is very far away.
        t = Timing.of("[00:01.00] Slow\n[00:11.00] Slower\n[00:40.00] Last", null);
        check("slow", Arrays.toString(t.lines), "[Slow, Slower, , Last]");
        check("starts late", t.at[2], 19000);
        check("notes only", Timing.of("[00:01.00] \u266a", null), null);
        check("no times", Timing.of("Just words", null), null);
        check("twice", Arrays.toString(Timing.of("[00:05.00][00:01.00] Again", null).at), "[1000, 5000]");

        String yaml = "version: '1.0'\nmetadata:\n  title: 'lines: no'\nlines:\n- text: 'It''s me: \"you\"'\n  start_ms: 1000\n  end_ms: 3000\n  words:\n"
                + "  - text: 'It''s '\n    start_ms: 1100\n  - text: 'me: '\n    start_ms: 1500\n  - text: '\"you\"'\n    start_ms: 2000\n"
                + "- text: A long one that goes\n    on\n  start_ms: 4000\n  words:\n  - text: 'A '\n    start_ms: 4000\n  - text: wrong\n    start_ms: 4100\n"
                + "- text: \"caf\\u00e9 \\\"x\\\"\"\n  words:\n    - text: \"caf\\u00e9 \"\n      start_ms: 6000\n      end_ms: 6200\n    - text: \"\\\"x\\\"\"\n      start_ms: 6500\n      end_ms: 6600\n  start_ms: 6000\n  end_ms: 7000\n"
                + "plain: |-\n  It's me\n";
        t = Timing.of("[00:01.00] It's me: \"you\"\n[00:04.00] A long one that goes on\n[00:06.00] caf\u00e9 \"x\"", yaml);
        check("places", Arrays.toString(t.from[0]), "[0, 5, 9]");
        check("times", Arrays.toString(t.when[0]), "[1100, 1500, 2000, 3000]");
        check("other words", t.when[1] == null, true);
        check("other order", Arrays.toString(t.when[2]), "[6000, 6500, 7000]");
        // Timed by someone else, and the same line twice.
        t = Timing.of("[00:01.00] Oh\n[00:02.00] Oh\n[00:03.00] ",
                "lines:\n- text: Oh\n  start_ms: 1600\n  words:\n  - text: Oh\n    start_ms: 1600\n- text: Oh\n  start_ms: 2500\n  words:\n  - text: Oh\n    start_ms: 2550\n");
        check("own time", Arrays.toString(t.at), "[1600, 2550]");
        t = Timing.of("[00:01.00] I said, ooh, I'm going on", "lines:\n- text: 'I said, \"Ooh, I''m goin'' on'\n  start_ms: 1000\n  words:\n"
                + "  - text: 'I '\n    start_ms: 1000\n  - text: 'said, '\n    start_ms: 1100\n  - text: '\"Ooh, '\n    start_ms: 1200\n  - text: 'I''m '\n    start_ms: 1300\n  - text: 'goin'' '\n    start_ms: 1400\n  - text: 'on'\n    start_ms: 1500\n");
        check("spelled differently", t.lines[0], "I said, \"Ooh, I'm goin' on");
        check("another recording", Timing.of("[00:04.00] Oh", "lines:\n- text: Oh\n  start_ms: 1600\n  words:\n  - text: Oh\n    start_ms: 1600\n").worded(), 0f);
        check("broken", Timing.of("[00:01.00] Hi", "lines:\n- text\n   - : x\n- text: 'Hi\n  start_ms: 99999999999").when[0] == null, true);
        System.out.println(wrong == 0 ? "TimingTest: all right" : wrong + " wrong");
        if (wrong > 0) System.exit(1);
    }
}
