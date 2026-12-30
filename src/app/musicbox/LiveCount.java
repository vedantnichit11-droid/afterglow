package app.musicbox;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Tells a counter that someone's box is showing: the version, and whether it is the first time that day. Nothing about
 * the phone, its owner or the music. The other end is in counter/worker.js. Only once the user has been told about it,
 * and not when it is switched off.
 */
final class LiveCount {
    private static final String COUNTER = "https://count.afterglow-app.workers.dev/ping";
    /** The counter takes this long for "now", so nobody is in it twice. */
    static final long EVERY_MS = 10 * 60_000L;
    private static final long DAY_MS = 24 * 60 * 60_000L;

    /** Since the phone started, so a changed clock does no harm. */
    private static long next;

    private LiveCount() {}

    /** The box just came up. A short glimpse isn't counted. */
    static void begin() { next = Math.max(next, SystemClock.elapsedRealtime() + 5_000); }

    /** Every few seconds while the box is lit, so it has to be cheap. */
    static void tick(Context context) {
        long up = SystemClock.elapsedRealtime();
        if (up < next) return;
        next = up + EVERY_MS; // also when it fails: no hurry
        if (!Prefs.is(context, Prefs.COUNT) || !Prefs.is(context, Prefs.COUNT_TOLD)) return;
        long now = System.currentTimeMillis(), last = Prefs.countedAt(context), wait = wait(last, now);
        if (wait > 0) { // Android had closed the app in between
            next = up + wait;
            return;
        }
        Context c = context.getApplicationContext();
        String words = "version=" + Updater.self(c).versionName + "&first=" + (isFirst(last, now) ? 1 : 0);
        new Thread(() -> {
            try {
                send(words);
                Prefs.setCountedAt(c, now);
            } catch (IOException | RuntimeException e) {
                Log.i("Afterglow", "not counted: " + e);
            }
        }, "count").start();
    }

    /** How long until the next one may go. */
    static long wait(long last, long now) { return last > now ? 0 : Math.max(0, last + EVERY_MS - now); }

    /** Days are the counter's, which start at midnight UTC. */
    static boolean isFirst(long last, long now) { return Math.floorDiv(last, DAY_MS) != Math.floorDiv(now, DAY_MS); }

    private static void send(String words) throws IOException {
        byte[] body = words.getBytes(StandardCharsets.US_ASCII);
        HttpURLConnection c = (HttpURLConnection) new URL(COUNTER).openConnection();
        try {
            c.setConnectTimeout(8_000);
            c.setReadTimeout(8_000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "Afterglow (Android)"); // or Android names the phone in it
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(body.length); // never sent twice
            try (OutputStream out = c.getOutputStream()) {
                out.write(body);
            }
            int code = c.getResponseCode();
            if (code != HttpURLConnection.HTTP_NO_CONTENT) throw new IOException("answered " + code);
        } finally {
            c.disconnect();
        }
    }
}
