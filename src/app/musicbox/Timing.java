package app.musicbox;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** When each line of a song is sung, and each word where that is known. Long breaks are lines without words. */
final class Timing {
    /** A break shorter than this isn't worth showing. */
    static final long LEAST_BREAK_MS = 6_000;
    /** With no end given, a line that has the next one this far away is taken to be sung for {@link #SUNG_MS}. */
    private static final long FAR_MS = 14_000, SUNG_MS = 8_000;
    /** A word that is followed by silence doesn't fill up all through it. */
    private static final long LONGEST_WORD_MS = 1_800;
    /** Lines and words are often timed by different people. */
    private static final long APART_MS = 1_000;
    private static final int LOOK_AHEAD = 6;
    private static final float LEAST_SHARE = 0.8f, LEAST_ALIKE = 0.7f;

    private static final Pattern STAMP = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]");
    private static final Pattern KEY = Pattern.compile("^(\\s*)(- +)?(\\w+):(?: +(.*))?$");

    final String[] lines;
    /** Where each line starts and, for a break, where it ends. */
    final long[] at, end;
    /** For each line the places its words start at, and when, with the end of the last word on top. Or null. */
    final int[][] from;
    final long[][] when;

    private Timing(List<Line> all) {
        int n = all.size();
        lines = new String[n];
        at = new long[n];
        end = new long[n];
        from = new int[n][];
        when = new long[n][];
        for (int i = 0; i < n; i++) {
            Line l = all.get(i);
            lines[i] = l.text;
            at[i] = l.at;
            end[i] = l.end;
            from[i] = l.from;
            when[i] = l.when;
        }
    }

    boolean isBreak(int line) { return lines[line].isEmpty(); }

    private static final class Line {
        String text;
        long at, end;
        int[] from;
        long[] when;
        final List<Word> words = new ArrayList<>();
        /** To compare it with others. */
        private List<String> plain;

        List<String> plain() {
            if (plain == null) plain = Timing.words(text);
            return plain;
        }

        Line(String text, long at) {
            this.text = text;
            this.at = at;
        }
    }

    private static final class Word {
        String text = ""; // not every file has one for each
        long at = -1;
    }

    /**
     * @param synced lines like "[01:23.45] words", sometimes with several times in front, or with none after it
     * @param file the same song with a time for each word, as lrclib.net writes it, or null
     * @return null if there are no times in it
     */
    static Timing of(String synced, String file) {
        List<Line> found = new ArrayList<>();
        for (String line : synced.split("\\r?\\n")) {
            Matcher m = STAMP.matcher(line);
            List<Long> times = new ArrayList<>();
            int end = 0;
            while (m.find() && line.substring(end, m.start()).trim().isEmpty()) {
                String part = m.group(3) == null ? "0" : m.group(3);
                long ms = Math.round(Integer.parseInt(part) * Math.pow(10, 3 - part.length()));
                times.add(Integer.parseInt(m.group(1)) * 60_000L + Integer.parseInt(m.group(2)) * 1_000L + ms);
                end = m.end();
            }
            String words = line.substring(end).trim();
            if (words.matches("[\u266a\u266b\\s]*")) words = "";
            for (long t : times) found.add(new Line(words, t));
        }
        found.sort((a, b) -> Long.compare(a.at, b.at));
        boolean any = false;
        for (Line l : found) any |= !l.text.isEmpty();
        if (!any) return null;
        if (file != null) addWords(found, file);
        return new Timing(withBreaks(found));
    }

    private static List<Line> withBreaks(List<Line> found) {
        List<Line> all = new ArrayList<>();
        long quiet = 0; // since when nobody sings
        for (int i = 0; i < found.size(); i++) {
            Line l = found.get(i);
            if (l.text.isEmpty()) continue;
            if (l.at - quiet >= LEAST_BREAK_MS) {
                Line rest = new Line("", quiet);
                rest.end = l.at;
                all.add(rest);
            }
            all.add(l);
            long next = i + 1 < found.size() ? found.get(i + 1).at : Long.MAX_VALUE;
            boolean told = i + 1 < found.size() && found.get(i + 1).text.isEmpty();
            quiet = l.when != null ? Math.min(next, l.when[l.when.length - 1])
                    : told || next - l.at < FAR_MS ? next : l.at + SUNG_MS;
            l.end = quiet;
        }
        return all;
    }

    // ---- words ----

    private static void addWords(List<Line> lines, String file) {
        List<Line> timed = read(file);
        List<Line> mine = new ArrayList<>();
        List<Line> theirs = new ArrayList<>();
        List<Long> off = new ArrayList<>();
        int k = 0, all = 0;
        for (Line l : lines) {
            if (l.text.isEmpty()) continue;
            all++;
            int best = -1;
            float most = LEAST_ALIKE;
            for (int i = k; i < Math.min(timed.size(), k + LOOK_AHEAD); i++) {
                float alike = alike(l, timed.get(i), most);
                if (alike < most || alike == most && best >= 0) continue;
                most = alike;
                best = i;
            }
            if (best < 0) continue;
            mine.add(l);
            theirs.add(timed.get(best));
            off.add(Math.abs(timed.get(best).at - l.at));
            k = best + 1;
        }
        // Often the words are from another recording. Lighting up at the wrong time is worse than not at all.
        off.sort(null);
        if (mine.size() < all * LEAST_SHARE || off.get(off.size() * 9 / 10) > APART_MS) return;
        for (int i = 0; i < mine.size(); i++) {
            if (Math.abs(mine.get(i).at - theirs.get(i).at) <= 2 * APART_MS) take(mine.get(i), theirs.get(i));
        }
        // The words know best when their line starts. The others stay in order around them.
        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            if (l.when != null) l.at = l.when[0];
            if (i > 0) l.at = Math.max(l.at, lines.get(i - 1).at);
        }
    }

    /** How many of the lines have a time for each word, 0..1. */
    float worded() {
        int all = 0, with = 0;
        for (int i = 0; i < lines.length; i++) {
            if (isBreak(i)) continue;
            all++;
            if (when[i] != null) with++;
        }
        return with / (float) all;
    }

    /**
     * The share of words that two lines have in common, 0..1. People spell and punctuate them differently.
     * @param least with less than this, 0 will do
     */
    private static float alike(Line a, Line b, float least) {
        if (a.text.equals(b.text)) return 1;
        List<String> x = a.plain(), y = b.plain();
        int all = x.size() + y.size(), same = 0;
        if (all == 0 || 2f * Math.min(x.size(), y.size()) / all < least) return 0;
        y = new ArrayList<>(y);
        for (String w : x) if (y.remove(w)) same++;
        return 2f * same / all;
    }

    private static List<String> words(String s) {
        List<String> all = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        s = s.toLowerCase(Locale.ROOT);
        for (int i = 0; i < s.length(); i += Character.charCount(s.codePointAt(i))) {
            int c = s.codePointAt(i);
            if (c == ' ' || c >= '\t' && c <= '\r') {
                if (word.length() > 0) all.add(word.toString());
                word.setLength(0);
            } else if (isPartOfWord(c)) {
                word.appendCodePoint(c);
            }
        }
        if (word.length() > 0) all.add(word.toString());
        return all;
    }

    private static boolean isPartOfWord(int c) {
        if (Character.isLetterOrDigit(c)) return true;
        int type = Character.getType(c);
        return type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK || type == Character.ENCLOSING_MARK
                || type == Character.LETTER_NUMBER || type == Character.OTHER_NUMBER;
    }

    /** Takes over the words too, if they are in order. */
    private static void take(Line l, Line timed) {
        int n = timed.words.size();
        if (n == 0) return;
        int[] from = new int[n];
        long[] when = new long[n + 1];
        int place = 0;
        for (int i = 0; i < n; i++) {
            Word w = timed.words.get(i);
            String text = w.text.trim();
            while (place < timed.text.length() && Character.isWhitespace(timed.text.charAt(place))) place++;
            if (text.isEmpty() || w.at < 0 || i > 0 && w.at < when[i - 1] || !timed.text.startsWith(text, place)) return;
            from[i] = place;
            when[i] = w.at;
            place += text.length();
        }
        if (!timed.text.substring(place).trim().isEmpty()) return;
        long longest = when[n - 1] + LONGEST_WORD_MS;
        when[n] = timed.end > when[n - 1] ? Math.min(timed.end, longest) : when[n - 1] + 600;
        l.text = timed.text;
        l.from = from;
        l.when = when;
    }

    /** When a word is all lit: as the next one starts, unless that takes too long. */
    static long done(long[] when, int word) { return Math.min(when[word + 1], when[word] + LONGEST_WORD_MS); }

    /** Reads the few kinds of YAML that these files are written in. */
    private static List<Line> read(String file) {
        List<Line> all = new ArrayList<>();
        boolean inLines = false;
        int outer = -1;
        Line line = null;
        Word word = null;
        StringBuilder text = null;
        for (String s : file.split("\\r?\\n")) {
            Matcher m = KEY.matcher(s);
            if (!m.matches()) { // a long text goes on in the next line
                if (text != null && !s.trim().isEmpty()) text.append(' ').append(s.trim());
                continue;
            }
            int indent = m.group(1).length();
            String key = m.group(3), value = m.group(4) == null ? "" : m.group(4);
            boolean item = m.group(2) != null;
            if (!item && indent == 0) {
                close(line, word, text);
                text = null;
                line = null;
                word = null;
                inLines = key.equals("lines");
                continue;
            }
            if (!inLines) continue;
            if (item) {
                close(line, word, text);
                text = null;
                if (outer < 0) outer = indent;
                if (indent == outer) {
                    word = null;
                    line = new Line("", -1);
                    all.add(line);
                } else if (line != null) {
                    word = new Word();
                    line.words.add(word);
                }
            }
            if (line == null) continue;
            if (key.equals("text")) {
                text = new StringBuilder(value);
                continue;
            }
            close(line, word, text);
            text = null;
            if (!value.matches("\\d{1,9}")) {
                if (key.equals("words")) word = null;
            } else if (key.equals("start_ms")) {
                if (word != null && !(!item && indent <= outer + 2)) word.at = Long.parseLong(value);
                else line.at = Long.parseLong(value);
            } else if (key.equals("end_ms") && (word == null || indent <= outer + 2)) {
                line.end = Long.parseLong(value);
            }
        }
        close(line, word, text);
        return all;
    }

    private static void close(Line line, Word word, StringBuilder text) {
        if (text == null || line == null) return;
        if (word != null) word.text = plain(text.toString());
        else line.text = plain(text.toString());
    }

    private static String plain(String s) {
        s = s.trim();
        if (s.length() < 2) return s;
        char q = s.charAt(0);
        if (q != s.charAt(s.length() - 1) || q != '\'' && q != '"') return s;
        s = s.substring(1, s.length() - 1);
        if (q == '\'') return s.replace("''", "'");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 == s.length()) {
                out.append(c);
                continue;
            }
            c = s.charAt(++i);
            int digits = c == 'x' ? 2 : c == 'u' ? 4 : 0;
            if (digits > 0 && i + digits < s.length() && s.substring(i + 1, i + 1 + digits).matches("[0-9a-fA-F]+")) {
                out.append((char) Integer.parseInt(s.substring(i + 1, i + 1 + digits), 16));
                i += digits;
            } else {
                out.append(c == 'n' || c == 't' ? ' ' : c);
            }
        }
        return out.toString();
    }
}
