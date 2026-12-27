package app.musicbox;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Knows a Christmas song by its name. The box puts a hat on for those, see HatView and SnowView. */
final class Christmas {
    /** In a song's or an album's name these leave no doubt. */
    private static final Pattern SURE = Pattern.compile("christmas|\\bx-?mas\\b|\\bnavidad\\b|\\bnavidena|\\bnatale?\\b|\\bnoel\\b"
            + "|weihnacht|jingle ?bell|\\bsanta claus\\b|\\bsanta baby\\b|\\byuletide\\b|\\bkerst(mis|feest)?\\b");
    /** Songs that everybody knows, and that don't say it. Only as the song's own name. */
    private static final Pattern KNOWN = Pattern.compile("\\bsanta\\b(?! (monica|fe|cruz|maria|barbara|lucia|clara|ana|rosa|teresa|marta)\\b)"
            + "|\\brudolph\\b.*\\breindeer\\b|\\bfrosty the snow ?man\\b|\\blet it snow\\b|\\bwinter wonderland\\b|\\bsleigh ride\\b"
            + "|\\bsilent night\\b|\\bo(h)? holy night\\b|\\bdeck the halls?\\b|\\bholly jolly\\b|\\bmistletoe\\b|\\blittle drummer boy\\b"
            + "|\\bcarol of the bells\\b|\\bsilver bells\\b|\\bmost wonderful time of the year\\b|\\bhark!? the herald\\b"
            + "|\\bo come,? all ye faithful\\b|\\badeste fideles\\b|\\baway in a manger\\b|\\bo little town of bethlehem\\b"
            + "|\\bgod rest (ye|you) merry\\b|\\bwe three kings\\b|\\blittle saint nick\\b|\\bup on the house ?top\\b"
            + "|\\bunderneath the tree\\b|\\bbaby,? it'?s cold outside\\b|\\bhere we come a[- ]?(wassailing|caroling)\\b"
            + "|\\bchestnuts roasting\\b|\\bstille nacht\\b|\\bo tannenbaum\\b|\\bfairytale of new york\\b|\\bhappy holidays?\\b"
            + "|\\bstep into christmas\\b|\\bding dong!? merrily\\b|\\bi saw mommy kissing\\b|\\bgrandma got run over\\b");

    private Christmas() {}

    static boolean is(Song song) { return song != null && is(song.title, song.album); }

    static boolean is(String title, String album) {
        String t = plain(title);
        return SURE.matcher(t).find() || KNOWN.matcher(t).find() || SURE.matcher(plain(album)).find();
    }

    /** Small letters without accents: "Noël" and "NOEL" are the same. */
    private static String plain(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").replace('\u2019', '\'').toLowerCase(Locale.ROOT);
    }
}
