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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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
    /** Of what is saved: 2 has a time for each word, and for 3 the answers were compared. */
    private static final int VERSION = 3;

    private static final Pattern EXTRAS = Pattern.compile(
            "\\s*[(\\[][^)\\]]*\\b(feat|ft|with|official|video|audio|lyrics?|remaster(ed)?|from)\\b[^)\\]]*[)\\]]"
                    + "|\\s+-\\s+[^-]*\\bremaster(ed)?\\b.*$", Pattern.CASE_INSENSITIVE);

    private static final Pattern MUSIC_ONLY = Pattern.compile("\\b(instrumental|karaoke)\\b", Pattern.CASE_INSENSITIVE);

    /** Many at once: a song that was skipped must not hold up the next one. */
    private static final ExecutorService workers = Executors.newCachedThreadPool(r -> new Thread(r, "lyrics"));
    /** Skipping through songs asks for the last one only. */
    private static final long IN_A_ROW_MS = 900, SKIP_WAIT_MS = 300;
    /** How long to wait for what the others say before the first answer is shown. */
    private static final long COMPARE_WAIT_MS = 1_500;
    /** And for that, or the times of the words, once there is something to read. */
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
            Lyrics[] told = {null};
            Lyrics found = find(dir, song, () -> mine == turn, early -> {
                told[0] = early;
                main.post(() -> then.accept(early));
            });
            if (found == null) return;
            // The first ones may turn out to be of another song.
            if (told[0] == null || alike(told[0].count(), found.count()) < SAME_SONG) main.post(() -> then.accept(found));
            else if (found.timing != null && found.timing.worded() > 0) main.post(() -> better.accept(found));
        });
    }

    /** @return null if nobody wants to know any more */
    private static Lyrics find(File dir, Song song, BooleanSupplier wanted, Consumer<Lyrics> early) {
        if (song.title == null) return message("No lyrics found");
        File saved = new File(dir, Integer.toHexString(song.key().hashCode()) + "-" + song.key().length() + ".json");
        try {
            JSONObject o = read(saved, song.key());
            // Saved without the times of the words, which may be there by now, or without a look at the other answers.
            boolean old = o != null && o.optInt("version") < VERSION, sure = old && o.optBoolean("compared") && has(o, "syncedLyrics");
            if (sure) early.accept(parse(o));
            if (o == null || old) {
                if (!mayAsk(wanted)) return null;
                try {
                    JSONObject found = ask(song, sure ? any -> {} : any -> early.accept(parse(any)));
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
            boolean none = !has(o, "syncedLyrics") && !has(o, "plainLyrics") && !o.optBoolean("instrumental");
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
     * for it at the same time, as either may be slow, or not know it. Anyone can send lyrics there, so what is filed
     * under exactly this song is sometimes that of another one: the others have a say as well.
     * @param early gets the first lines with times, if the rest takes long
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
        if (song.artist != null) search.appendQueryParameter("artist_name", lead(song.artist));
        asked.submit(() -> get(search.build()));

        JSONObject one = null, best = new JSONObject();
        JSONArray all = null;
        IOException failed = null;
        boolean told = false;
        for (; left > 0; left--) {
            Future<String> next = isNothing(best) && !told ? asked.take() : asked.poll(told ? WORDS_WAIT_MS : COMPARE_WAIT_MS, TimeUnit.MILLISECONDS);
            if (next == null && !told) { // enough waiting, so this will have to do for now
                told = true;
                if (has(best, "syncedLyrics")) early.accept(best);
                next = asked.poll(WORDS_WAIT_MS, TimeUnit.MILLISECONDS);
            }
            if (next == null) break;
            try {
                String answer = next.get();
                if (answer != null && next == exact) one = new JSONObject(answer);
                else if (answer != null) all = new JSONArray(answer);
            } catch (ExecutionException e) {
                failed = e.getCause() instanceof IOException ? (IOException) e.getCause() : new IOException(e.getCause());
            } catch (JSONException e) { // the other answer may still be a good one
                failed = new IOException(e);
            }
            best = best(one, all, title, seconds);
        }
        if (all != null) best.put("compared", true);
        if (!has(best, "syncedLyrics") && !MUSIC_ONLY.matcher(title).find() && song.artist != null && seconds > 0) { // it may be known under another of its artists
            try {
                String answer = get(Uri.parse(SITE + "search").buildUpon().appendQueryParameter("track_name", title).build());
                JSONObject other = answer == null ? new JSONObject() : best(null, by(song.artist, new JSONArray(answer)), title, seconds);
                if (has(other, "syncedLyrics") || isNothing(best)) best = other.put("compared", true);
            } catch (IOException e) {
                failed = e;
            } catch (JSONException e) {
                failed = new IOException(e);
            }
        }
        if (isNothing(best) && failed != null) throw failed;
        return failed != null || left > 0 ? best : best.put("version", VERSION);
    }

    private static boolean isNothing(JSONObject o) { return !has(o, "syncedLyrics") && !has(o, "plainLyrics") && !o.optBoolean("instrumental"); }

    /** Between the names of several artists. */
    private static final String APART = ", | & |;| feat| x ";

    private static String[] artists(String all) { return all.replaceAll(" - Topic$", "").split(APART); }

    /** The first artist with a name to search for: some only have signs. */
    private static String lead(String all) {
        for (String a : artists(all)) if (plain(a).length() > 1) return a.trim();
        return artists(all)[0].trim();
    }

    /** Whether one of them is this artist, and not only someone whose name has the same letters in it. */
    private static boolean isBy(String artist, String names) {
        String a = plain(artist);
        if (a.length() < 2) return false;
        return a.length() > 4 ? plain(names).contains(a) : (" " + spaced(names) + " ").contains(" " + spaced(artist) + " ") || plain(names).equals(a);
    }

    private static String spaced(String s) { return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{M}\\p{N}]+", " ").trim(); }

    /** Only what is by one of these. */
    private static JSONArray by(String artists, JSONArray all) throws JSONException {
        JSONArray fit = new JSONArray();
        for (int i = 0; i < all.length(); i++) {
            for (String a : artists(artists)) {
                if (!isBy(a, all.getJSONObject(i).optString("artistName"))) continue;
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
        // Songs with words are sometimes listed as music only, so the others are asked too, unless its name says so.
        if (one != null && one.optBoolean("instrumental") && MUSIC_ONLY.matcher(one.optString("trackName")).find()) return keep(one);
        List<JSONObject> same = new ArrayList<>(), close = new ArrayList<>();
        for (int i = 0; all != null && i < all.length(); i++) {
            JSONObject o = all.getJSONObject(i);
            if (one != null && one.optLong("id", -1) == o.optLong("id", -2)) continue;
            if (seconds > 0 && Math.abs(o.optDouble("duration", 0) - seconds) > MAX_SECONDS_OFF) continue;
            if (isTitle(title, o.optString("trackName"))) same.add(o);
            else if (sameTitle(title, o.optString("trackName"))) close.add(o);
        }
        // "Do It" is in the name of many songs, so those only count if there is nothing better.
        boolean told = one != null && (has(one, "syncedLyrics") || has(one, "plainLyrics"));
        List<JSONObject> fit = told || !same.isEmpty() ? same : close;
        if (one != null) fit.add(0, one);
        List<JSONObject> agreed = agreed(fit, told);
        if (told && agreed.contains(one)) for (JSONObject o : close) if (alike(count(o), count(one)) >= SAME_SONG) agreed.add(o);

        JSONObject known = told && agreed.contains(one) && has(one, "syncedLyrics") ? one : null, lines = known, plain = null;
        Set<String> tried = new HashSet<>(); // the same file is often there many times
        for (JSONObject o : agreed) {
            boolean again = !tried.add((known == null ? o.optString("syncedLyrics") : "") + o.optString("lyricsfile"));
            JSONObject both = again ? null : withWords(known == null ? o : known, o);
            if (both != null) return both;
            if (lines == null && has(o, "syncedLyrics")) lines = o;
            if (plain == null && has(o, "plainLyrics")) plain = o;
        }
        if (lines == null && plain == null) for (JSONObject o : fit) if (plain == null && o.optBoolean("instrumental")) plain = o;
        return lines != null ? keep(lines) : plain != null ? keep(plain) : new JSONObject();
    }

    /** From this share of the same words on it is the same song, sung or written a bit differently. */
    private static final float SAME_SONG = 0.5f;
    /** With this share of its words in a longer one, it is that song too: often only the chorus was written down. */
    private static final float PART = 0.85f;
    /** Two songs of one language still share this much, but a song and its translation, or its other alphabet, don't. */
    private static final float SAME_LANGUAGE = 0.15f;
    /** So many have to say the same against the answer for exactly this song, and this many times as many as say what it does. */
    private static final int LEAST_AGREED = 3, TIMES_MORE = 2;

    /**
     * Those with the words that most of them have, in the language of the one that would be taken without asking around.
     * @param first whether the first one is the answer for exactly this song, which needs more to be wrong
     */
    private static List<JSONObject> agreed(List<JSONObject> all, boolean first) throws JSONException {
        List<List<JSONObject>> groups = new ArrayList<>();
        List<Map<String, Integer>> words = new ArrayList<>();
        for (JSONObject o : all) {
            Map<String, Integer> w = count(o);
            if (w.isEmpty()) continue;
            int at = 0;
            while (at < groups.size() && alike(words.get(at), w) < SAME_SONG && !isPart(words.get(at), w)) at++;
            if (at == groups.size()) {
                groups.add(new ArrayList<>());
                words.add(w);
            }
            groups.get(at).add(o);
        }
        if (groups.isEmpty()) return new ArrayList<>();
        int mine = 0;
        if (!first && groups.size() > 1) {
            JSONObject worded = null;
            Set<String> tried = new HashSet<>();
            for (JSONObject o : all) if (worded == null && tried.add(o.optString("lyricsfile")) && withWords(o, o) != null) worded = o;
            for (int i = 0; worded != null && i < groups.size(); i++) if (groups.get(i).contains(worded)) mine = i;
        }
        int most = mine, own = groups.get(mine).size();
        for (int i = 0; i < groups.size(); i++) {
            int n = groups.get(i).size();
            if (n > groups.get(most).size() && (!first || n >= LEAST_AGREED && n > TIMES_MORE * own)
                    && alike(words.get(i), words.get(mine)) >= SAME_LANGUAGE) most = i;
        }
        return groups.get(most);
    }

    private static final Pattern STAMPS = Pattern.compile("[\\[<]\\d+:[\\d.:]+[]>]");

    private static Map<String, Integer> count(String lyrics) {
        Map<String, Integer> all = new HashMap<>();
        for (String w : spaced(STAMPS.matcher(lyrics).replaceAll(" ")).split(" ")) if (!w.isEmpty()) all.merge(w, 1, Integer::sum);
        return all;
    }

    private static Map<String, Integer> count(JSONObject o) { return count(has(o, "syncedLyrics") ? o.optString("syncedLyrics") : has(o, "plainLyrics") ? o.optString("plainLyrics") : ""); }

    private Map<String, Integer> count() { return count(message != null ? "" : String.join(" ", timing != null ? timing.lines : lines)); }

    /** 1 for the same words, however they are ordered, and 0 for none in common. */
    private static float alike(Map<String, Integer> a, Map<String, Integer> b) {
        int all = size(a) + size(b);
        return all == 0 ? 1 : 2f * both(a, b) / all;
    }

    /** Whether one is the other with verses missing. */
    private static boolean isPart(Map<String, Integer> a, Map<String, Integer> b) { return both(a, b) >= PART * Math.min(size(a), size(b)); }

    private static int size(Map<String, Integer> a) {
        int all = 0;
        for (int n : a.values()) all += n;
        return all;
    }

    private static int both(Map<String, Integer> a, Map<String, Integer> b) {
        int both = 0;
        for (Map.Entry<String, Integer> e : a.entrySet()) both += Math.min(e.getValue(), b.getOrDefault(e.getKey(), 0));
        return both;
    }

    /** @return the words of one answer for the lines of another, or null if they don't belong together */
    private static JSONObject withWords(JSONObject lines, JSONObject words) throws JSONException {
        if (!words.optBoolean("hasWordSync") || !has(words, "lyricsfile") || !has(lines, "syncedLyrics")) return null;
        Timing t = Timing.of(lines.optString("syncedLyrics"), words.optString("lyricsfile"));
        return t == null || t.worded() < LEAST_WORDED ? null : keep(lines).put("words", words.optString("lyricsfile"));
    }

    /** Exactly this name, apart from what players and people add to it, as in "07 - Do It" or "Do It (feat. Someone)". */
    private static boolean isTitle(String title, String name) {
        String a = plain(title);
        if (a.isEmpty()) return title.equals(name);
        name = EXTRAS.matcher(name).replaceAll("");
        if (a.equals(plain(name))) return true;
        for (String part : name.split("\\s+[-\u2013|]\\s+")) if (a.equals(plain(part))) return true;
        return a.equals(plain(name.replaceFirst("^\\d{1,3}[.\\s-]+", "")));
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
