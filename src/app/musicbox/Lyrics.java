package app.musicbox;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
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
import java.util.Locale;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** A song's words, from lrclib.net. Only asked for when someone turns the cover over. */
final class Lyrics {
    private static final String TAG = "Afterglow", SITE = "https://lrclib.net/api/";
    private static final String FAILED = "Couldn't load lyrics";
    private static final int MAX_BYTES = 4 << 20;
    /** How long to believe that a song has no lyrics. */
    private static final long ASK_AGAIN_MS = 3 * 24 * 3600_000L;
    /** Recordings of the same song differ in length; timing only fits the right one. */
    private static final int MAX_SECONDS_OFF = 3;
    /** With fewer lines than this it looks broken. */
    private static final float LEAST_WORDED = 0.8f;
    static final String FINDING = "Finding lyrics\u2026";
    /** Of what is saved: 2 has a time for each word. */
    private static final int VERSION = 2;

    private static final Pattern EXTRAS = Pattern.compile(
            "\\s*[(\\[][^)\\]]*\\b(feat|ft|with|official|video|audio|lyrics?|remaster(ed)?|from)\\b[^)\\]]*[)\\]]"
                    + "|\\s+-\\s+[^-]*\\bremaster(ed)?\\b.*$", Pattern.CASE_INSENSITIVE);

    private static final Pattern MUSIC_ONLY = Pattern.compile("\\b(instrumental|karaoke)\\b", Pattern.CASE_INSENSITIVE);

    /** Many at once: a song that was skipped must not hold up the next one. */
    private static final ExecutorService workers = Executors.newCachedThreadPool(r -> new Thread(r, "lyrics"));
    /** Skipping through songs asks for the last one only. */
    private static final long IN_A_ROW_MS = 900, SKIP_WAIT_MS = 300;
    /** How long to wait for the times of the words once there is something to read. */
    private static final long WORDS_WAIT_MS = 6_000;
    private static volatile int turn;
    private static volatile long askedAt;
    private static final Handler main = new Handler(Looper.getMainLooper());

    /** For lyrics that nobody has timed, and for messages. */
    final String[] lines;
    /** Or null if the service doesn't know. Has its own lines. */
    final Timing timing;
    /** Shown in place of lyrics. */
    final String message;
    /** No connection, or no sensible answer: worth another try. */
    final boolean failed;

    private Lyrics(String[] lines, Timing timing, String message) {
        this.lines = lines;
        this.timing = timing;
        this.message = message;
        failed = FAILED.equals(message);
    }

    static Lyrics message(String m) { return new Lyrics(new String[]{m}, null, m); }

    /**
     * @param then gets the lyrics as soon as there are any
     * @param better gets them once more if the words turn out to have times as well, with the same lines
     */
    static void find(Context c, Song song, Consumer<Lyrics> then, Consumer<Lyrics> better) {
        File dir = new File(c.getCacheDir(), "lyrics");
        int mine = ++turn;
        workers.execute(() -> {
            boolean[] told = {false};
            Lyrics found = find(dir, song, () -> mine == turn, early -> {
                told[0] = true;
                main.post(() -> then.accept(early));
            });
            if (found == null) return;
            if (!told[0]) main.post(() -> then.accept(found));
            else if (found.timing != null && found.timing.worded() > 0) main.post(() -> better.accept(found));
        });
    }

    /** @return null if nobody wants to know any more */
    private static Lyrics find(File dir, Song song, BooleanSupplier wanted, Consumer<Lyrics> early) {
        if (song.title == null) return message("No lyrics found");
        File saved = new File(dir, Integer.toHexString(song.key().hashCode()) + "-" + song.key().length() + ".json");
        try {
            JSONObject o = read(saved, song.key());
            // Saved without the times of the words, which may be there by now.
            boolean old = o != null && has(o, "syncedLyrics") && o.optInt("version") < VERSION;
            if (old) early.accept(parse(o));
            if (o == null || old) {
                if (!mayAsk(wanted)) return null;
                try {
                    JSONObject found = ask(song, old ? any -> {} : any -> early.accept(parse(any)));
                    found.put("key", song.key());
                    save(saved, found);
                    o = found;
                } catch (IOException e) {
                    if (o == null) throw e;
                }
            }
            return parse(o);
        } catch (IOException e) {
            Log.w(TAG, "lyrics: " + e.getClass().getSimpleName());
            return new Lyrics(new String[]{FAILED}, null, FAILED);
        } catch (JSONException e) {
            Log.w(TAG, "lyrics: answer not understood");
            return new Lyrics(new String[]{FAILED}, null, FAILED);
        } catch (InterruptedException e) {
            return null;
        }
    }

    private static boolean mayAsk(BooleanSupplier wanted) throws InterruptedException {
        long now = SystemClock.elapsedRealtime(), last = askedAt;
        askedAt = now;
        if (last != 0 && now - last < IN_A_ROW_MS) Thread.sleep(SKIP_WAIT_MS);
        return wanted.getAsBoolean();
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

    /**
     * The parts we use of the best match, or an empty object if there is none. Asks for exactly this song and searches
     * for it at the same time, as either may be slow, or not know it.
     * @param early gets the first lines with times, if those of the words are still to come
     */
    private static JSONObject ask(Song song, Consumer<JSONObject> early) throws IOException, JSONException, InterruptedException {
        long seconds = Math.round(song.length / 1000.0);
        // Players add things to names that the lyrics service doesn't have.
        String title = EXTRAS.matcher(song.title).replaceAll("").trim();
        if (title.isEmpty()) title = song.title;

        CompletionService<String> asked = new ExecutorCompletionService<>(workers);
        Future<String> exact = null;
        int left = 1;
        if (song.artist != null && seconds > 0) {
            Uri.Builder same = Uri.parse(SITE + "get").buildUpon()
                    .appendQueryParameter("track_name", song.title)
                    .appendQueryParameter("artist_name", song.artist)
                    .appendQueryParameter("duration", Long.toString(seconds));
            if (song.album != null) same.appendQueryParameter("album_name", song.album);
            exact = asked.submit(() -> get(same.build()));
            left++;
        }
        Uri.Builder search = Uri.parse(SITE + "search").buildUpon().appendQueryParameter("track_name", title);
        if (song.artist != null) search.appendQueryParameter("artist_name", song.artist.replaceAll(" - Topic$", "").split(APART)[0].trim());
        asked.submit(() -> get(search.build()));

        JSONObject one = null, best = new JSONObject();
        JSONArray all = null;
        IOException failed = null;
        boolean told = false;
        for (; left > 0; left--) {
            Future<String> next = told ? asked.poll(WORDS_WAIT_MS, TimeUnit.MILLISECONDS) : asked.take();
            if (next == null) break;
            try {
                String answer = next.get();
                if (answer != null && next == exact) one = new JSONObject(answer);
                else if (answer != null) all = new JSONArray(answer);
            } catch (ExecutionException e) {
                failed = e.getCause() instanceof IOException ? (IOException) e.getCause() : new IOException(e.getCause());
            }
            best = best(one, all, title, seconds);
            if (has(best, "words")) return best.put("version", VERSION);
            if (!told && left > 1 && has(best, "syncedLyrics")) {
                told = true;
                early.accept(best);
            }
        }
        if (!has(best, "syncedLyrics") && !MUSIC_ONLY.matcher(title).find() && song.artist != null && seconds > 0) { // it may be known under another of its artists
            try {
                String answer = get(Uri.parse(SITE + "search").buildUpon().appendQueryParameter("track_name", title).build());
                JSONObject other = answer == null ? new JSONObject() : best(null, by(song.artist, new JSONArray(answer)), title, seconds);
                if (has(other, "syncedLyrics") || best.length() == 0) best = other;
            } catch (IOException e) {
                failed = e;
            }
        }
        if (best.length() == 0 && failed != null) throw failed;
        return failed != null || left > 0 ? best : best.put("version", VERSION);
    }

    /** Between the names of several artists. */
    private static final String APART = ", | & |;| feat| x ";

    /** Only what is by one of these. */
    private static JSONArray by(String artists, JSONArray all) throws JSONException {
        JSONArray fit = new JSONArray();
        for (int i = 0; i < all.length(); i++) {
            for (String a : artists.replaceAll(" - Topic$", "").split(APART)) {
                if (plain(a).length() < 2 || !sameTitle(a, all.getJSONObject(i).optString("artistName"))) continue;
                fit.put(all.getJSONObject(i));
                break;
            }
        }
        return fit;
    }

    /**
     * @param one the answer for exactly this song, or null
     * @param all what a search found, or null
     */
    private static JSONObject best(JSONObject one, JSONArray all, String title, long seconds) throws JSONException {
        JSONObject known = null; // right, but someone else may have timed the words too
        if (one != null) {
            JSONObject both = withWords(one, one);
            if (both != null) return both;
            if (has(one, "syncedLyrics")) known = one;
        }
        JSONObject lines = known, plain = one != null && (has(one, "plainLyrics") || one.optBoolean("instrumental")) ? one : null;
        // Songs with words are sometimes listed as music only, so the others are asked too, unless its name says so.
        if (plain != null && plain.optBoolean("instrumental") && MUSIC_ONLY.matcher(plain.optString("trackName")).find()) return keep(plain);
        for (int i = 0; all != null && i < all.length(); i++) {
            JSONObject o = all.getJSONObject(i);
            if (seconds > 0 && Math.abs(o.optDouble("duration", 0) - seconds) > MAX_SECONDS_OFF) continue;
            if (!sameTitle(title, o.optString("trackName"))) continue;
            JSONObject both = withWords(known == null ? o : known, o);
            if (both != null) return both;
            if (lines == null && has(o, "syncedLyrics")) lines = o;
            if (plain == null && (has(o, "plainLyrics") || o.optBoolean("instrumental"))) plain = o;
        }
        return lines != null ? keep(lines) : plain != null ? keep(plain) : new JSONObject();
    }

    /** @return the words of one answer for the lines of another, or null if they don't belong together */
    private static JSONObject withWords(JSONObject lines, JSONObject words) throws JSONException {
        if (!words.optBoolean("hasWordSync") || !has(words, "lyricsfile") || !has(lines, "syncedLyrics")) return null;
        Timing t = Timing.of(lines.optString("syncedLyrics"), words.optString("lyricsfile"));
        return t == null || t.worded() < LEAST_WORDED ? null : keep(lines).put("words", words.optString("lyricsfile"));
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
        try {
            return getOnce(uri);
        } catch (Busy e) {
            SystemClock.sleep(BUSY_WAIT_MS);
            return getOnce(uri);
        }
    }

    private static final long BUSY_WAIT_MS = 1_200;

    private static final class Busy extends IOException {}

    private static String getOnce(Uri uri) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(uri.toString()).openConnection();
        c.setConnectTimeout(8_000);
        c.setReadTimeout(12_000);
        c.setRequestProperty("User-Agent", "Afterglow (Android)");
        int code = c.getResponseCode();
        // Read to its end, a connection is kept for the next question, which then takes half the time.
        try (InputStream in = code == HttpURLConnection.HTTP_OK ? c.getInputStream() : c.getErrorStream()) {
            byte[] all = in == null ? new byte[0] : in.readNBytes(MAX_BYTES + 1);
            if (code == HttpURLConnection.HTTP_NOT_FOUND) return null;
            if (code == 429 || code == HttpURLConnection.HTTP_UNAVAILABLE) throw new Busy();
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("answered " + code);
            if (all.length > MAX_BYTES) throw new IOException("too long");
            return new String(all, StandardCharsets.UTF_8);
        }
    }

    // ---- reading it ----

    private static Lyrics parse(JSONObject o) {
        if (has(o, "syncedLyrics")) {
            Timing t = Timing.of(o.optString("syncedLyrics"), has(o, "words") ? o.optString("words") : null);
            if (t != null) return new Lyrics(null, t, null);
        }
        if (has(o, "plainLyrics")) return new Lyrics(o.optString("plainLyrics").trim().split("\\r?\\n"), null, null);
        return message(o.optBoolean("instrumental") ? "No words, just music" : "No lyrics found");
    }
}
