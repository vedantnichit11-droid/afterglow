package app.musicbox;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A song's words, from lrclib.net. Only asked for when someone turns the cover over. */
final class Lyrics {
    private static final String TAG = "Afterglow", SITE = "https://lrclib.net/api/";
    private static final String FAILED = "Couldn't load lyrics";
    private static final int MAX_BYTES = 1 << 20;
    /** How long to believe that a song has no lyrics. */
    private static final long ASK_AGAIN_MS = 3 * 24 * 3600_000L;
    /** Recordings of the same song differ in length; timing only fits the right one. */
    private static final int MAX_SECONDS_OFF = 3;

    private static final Pattern STAMP = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]");
    private static final Pattern EXTRAS = Pattern.compile(
            "\\s*[(\\[][^)\\]]*\\b(feat|ft|with|official|video|audio|lyrics?|remaster(ed)?|from)\\b[^)\\]]*[)\\]]"
                    + "|\\s+-\\s+[^-]*\\bremaster(ed)?\\b.*$", Pattern.CASE_INSENSITIVE);

    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());

    final String[] lines;
    /** When each line starts, or null if the service doesn't know. */
    final long[] at;
    /** Shown in place of lyrics. */
    final String message;
    /** No connection, or no sensible answer: worth another try. */
    final boolean failed;

    private Lyrics(String[] lines, long[] at, String message) {
        this.lines = lines;
        this.at = at;
        this.message = message;
        failed = FAILED.equals(message);
    }

    static Lyrics message(String m) { return new Lyrics(new String[]{m}, null, m); }

    static void find(Context c, Song song, Consumer<Lyrics> then) {
        File dir = new File(c.getCacheDir(), "lyrics");
        worker.execute(() -> {
            Lyrics found = find(dir, song);
            main.post(() -> then.accept(found));
        });
    }

    private static Lyrics find(File dir, Song song) {
        if (song.title == null) return message("No lyrics found");
        File saved = new File(dir, Integer.toHexString(song.key().hashCode()) + "-" + song.key().length() + ".json");
        try {
            JSONObject o = read(saved, song.key());
            if (o == null) {
                o = ask(song);
                o.put("key", song.key());
                save(saved, o);
            }
            return parse(o);
        } catch (IOException e) {
            Log.w(TAG, "lyrics: " + e.getClass().getSimpleName());
            return new Lyrics(new String[]{FAILED}, null, FAILED);
        } catch (JSONException e) {
            Log.w(TAG, "lyrics: answer not understood");
            return new Lyrics(new String[]{FAILED}, null, FAILED);
        }
    }

    private static JSONObject read(File f, String key) {
        try {
            if (!f.exists()) return null;
            JSONObject o = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            boolean none = o.length() == 1;
            if (!key.equals(o.optString("key"))) return null;
            return none && System.currentTimeMillis() - f.lastModified() > ASK_AGAIN_MS ? null : o;
        } catch (IOException | JSONException e) {
            return null;
        }
    }

    private static void save(File f, JSONObject o) {
        try {
            Files.createDirectories(f.getParentFile().toPath());
            Files.write(f.toPath(), o.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.w(TAG, "lyrics not saved");
        }
    }

    // ---- lrclib.net ----

    /** The parts we use of the best match, or an empty object if there is none. */
    private static JSONObject ask(Song song) throws IOException, JSONException {
        long seconds = Math.round(song.length / 1000.0);
        if (song.artist != null && seconds > 0) {
            Uri.Builder exact = Uri.parse(SITE + "get").buildUpon()
                    .appendQueryParameter("track_name", song.title)
                    .appendQueryParameter("artist_name", song.artist)
                    .appendQueryParameter("duration", Long.toString(seconds));
            if (song.album != null) exact.appendQueryParameter("album_name", song.album);
            String answer = get(exact.build());
            if (answer != null) {
                JSONObject o = new JSONObject(answer);
                if (has(o, "syncedLyrics") || o.optBoolean("instrumental")) return keep(o);
            }
        }
        // Players add things to names that the lyrics service doesn't have.
        String title = EXTRAS.matcher(song.title).replaceAll("").trim();
        if (title.isEmpty()) title = song.title;
        Uri.Builder search = Uri.parse(SITE + "search").buildUpon().appendQueryParameter("track_name", title);
        if (song.artist != null) {
            search.appendQueryParameter("artist_name",
                    song.artist.replaceAll(" - Topic$", "").split(", | & |;| feat| x ")[0].trim());
        }
        String answer = get(search.build());
        if (answer == null) return new JSONObject();
        JSONArray all = new JSONArray(answer);
        JSONObject best = null;
        for (int i = 0; i < all.length(); i++) {
            JSONObject o = all.getJSONObject(i);
            if (seconds > 0 && Math.abs(o.optDouble("duration", 0) - seconds) > MAX_SECONDS_OFF) continue;
            if (!sameTitle(title, o.optString("trackName"))) continue;
            if (has(o, "syncedLyrics")) return keep(o);
            if (best == null && (has(o, "plainLyrics") || o.optBoolean("instrumental"))) best = o;
        }
        return best == null ? new JSONObject() : keep(best);
    }

    private static boolean sameTitle(String a, String b) {
        a = plain(a);
        b = plain(b);
        return !a.isEmpty() && !b.isEmpty() && (a.contains(b) || b.contains(a));
    }

    private static String plain(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{M}\\p{N}]", "");
    }

    private static boolean has(JSONObject o, String key) { return !o.isNull(key) && !o.optString(key).trim().isEmpty(); }

    private static JSONObject keep(JSONObject o) throws JSONException {
        JSONObject k = new JSONObject();
        for (String key : new String[]{"syncedLyrics", "plainLyrics"}) if (has(o, key)) k.put(key, o.getString(key));
        if (o.optBoolean("instrumental")) k.put("instrumental", true);
        return k;
    }

    /** @return null if the service has nothing */
    private static String get(Uri uri) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(uri.toString()).openConnection();
        try {
            c.setConnectTimeout(8_000);
            c.setReadTimeout(12_000);
            c.setRequestProperty("User-Agent", "Afterglow (Android)");
            int code = c.getResponseCode();
            if (code == HttpURLConnection.HTTP_NOT_FOUND) return null;
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("answered " + code);
            try (InputStream in = c.getInputStream()) {
                byte[] all = in.readNBytes(MAX_BYTES + 1);
                if (all.length > MAX_BYTES) throw new IOException("too long");
                return new String(all, StandardCharsets.UTF_8);
            }
        } finally {
            c.disconnect();
        }
    }

    // ---- reading it ----

    private static Lyrics parse(JSONObject o) {
        if (has(o, "syncedLyrics")) {
            Lyrics l = timed(o.optString("syncedLyrics"));
            if (l != null) return l;
        }
        if (has(o, "plainLyrics")) return new Lyrics(o.optString("plainLyrics").trim().split("\\r?\\n"), null, null);
        return message(o.optBoolean("instrumental") ? "No words, just music" : "No lyrics found");
    }

    /** Lines look like "[01:23.45] words", sometimes with several times in front. */
    private static Lyrics timed(String text) {
        List<Object[]> found = new ArrayList<>();
        for (String line : text.split("\\r?\\n")) {
            Matcher m = STAMP.matcher(line);
            List<Long> times = new ArrayList<>();
            int end = 0;
            while (m.find() && TextUtils.isEmpty(line.substring(end, m.start()).trim())) {
                String part = m.group(3) == null ? "0" : m.group(3);
                long ms = Math.round(Integer.parseInt(part) * Math.pow(10, 3 - part.length()));
                times.add(Integer.parseInt(m.group(1)) * 60_000L + Integer.parseInt(m.group(2)) * 1_000L + ms);
                end = m.end();
            }
            String words = line.substring(end).trim();
            for (long t : times) found.add(new Object[]{t, words.isEmpty() ? "\u266a" : words});
        }
        if (found.isEmpty()) return null;
        found.sort((a, b) -> Long.compare((long) a[0], (long) b[0]));
        String[] lines = new String[found.size()];
        long[] at = new long[found.size()];
        for (int i = 0; i < lines.length; i++) {
            at[i] = (long) found.get(i)[0];
            lines[i] = (String) found.get(i)[1];
        }
        return new Lyrics(lines, at, null);
    }
}
