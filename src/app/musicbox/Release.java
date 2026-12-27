package app.musicbox;

import java.util.ArrayList;
import java.util.List;

/** A version of the app that can be downloaded. */
final class Release {
    final String version, url, sha256;
    final long size;
    /** What is new in it, one line each. */
    final List<String> news;

    Release(String version, String url, String sha256, long size, List<String> news) {
        this.version = version;
        this.url = url;
        this.sha256 = sha256;
        this.size = size;
        this.news = news;
    }

    /** "3.10" comes after "3.9". Anything that isn't a plain version number is never newer. */
    static boolean isNewer(String version, String than) {
        int[] a = numbers(version), b = numbers(than);
        if (a == null || b == null) return false;
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? a[i] : 0, y = i < b.length ? b[i] : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    private static int[] numbers(String version) {
        if (!version.matches("\\d{1,6}(\\.\\d{1,6}){0,3}")) return null;
        String[] parts = version.split("\\.");
        int[] all = new int[parts.length];
        for (int i = 0; i < all.length; i++) all[i] = Integer.parseInt(parts[i]);
        return all;
    }

    /** The first list in the release notes, which are written in Markdown. */
    static List<String> news(String notes) {
        List<String> all = new ArrayList<>();
        for (String line : notes.split("\\r?\\n")) {
            String s = line.trim();
            if (s.startsWith("- ") || s.startsWith("* ")) {
                s = s.substring(2).replaceAll("\\[([^]]*)]\\([^)]*\\)", "$1").replaceAll("\\*\\*|`", "").trim();
                if (!s.isEmpty() && all.size() < 12) all.add(s);
            } else if (!s.isEmpty() && !all.isEmpty()) {
                break;
            }
        }
        return all;
    }
}
