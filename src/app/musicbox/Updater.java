package app.musicbox;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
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
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

/**
 * Finds newer versions on GitHub and hands them to Android to install. Android asks the user first, and only takes a
 * file signed with the same key as the app itself. The box looks for them too, but only the app's own screen installs
 * them. Everything but the downloading happens on the main thread.
 */
final class Updater {
    private static final String TAG = "Afterglow", HOME = "vedantnichit11-droid/afterglow", FILE = "Afterglow.apk",
            LATEST = "https://api.github.com/repos/" + HOME + "/releases/latest",
            DOWNLOADS = "https://github.com/" + HOME + "/releases/download/";
    private static final long HOUR_MS = 60 * 60_000L, REOPEN_WITHIN_MS = 5 * 60_000L;
    /** How old the last answer may be: for the app's own screen, where a new version should be there at once, and for the box. */
    private static final long SCREEN_MS = 15 * 60_000L, BOX_MS = 6 * HOUR_MS;
    private static final int MAX_NOTES = 1 << 20, MAX_FILE = 30 << 20;

    static final int IDLE = 0, LOOKING = 1, LOADING = 2, INSTALLING = 3;
    static int state = IDLE;
    /** Of the download. */
    static int percent;
    /** The newer version, if there is one. */
    static Release newer;
    /** How the last thing the user asked for ended, if there is something to say. */
    static String said;
    /** Told about every change, while the app's screen is open. */
    static Runnable listener;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Updater() {}

    /** Not every copy of the app has all permissions in its manifest, see build.ps1. */
    static boolean asksFor(Context c, String permission) {
        try {
            String[] asked = c.getPackageManager().getPackageInfo(c.getPackageName(), PackageManager.GET_PERMISSIONS).requestedPermissions;
            return asked != null && Arrays.asList(asked).contains(permission);
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** Only the copy that is shared as a file may install: a store has its own updates. */
    static boolean isPossible(Context c) {
        return asksFor(c, Manifest.permission.REQUEST_INSTALL_PACKAGES) && !Allow.isFromPlayStore(c);
    }

    static PackageInfo self(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- looking ----

    /** Whether what GitHub said last time was read since the app started, and when it was asked last, answer or not. */
    private static boolean remembered;
    private static long triedAt = -HOUR_MS;

    /** For the box, which opens all the time. The user hears about a new version there once. */
    static void lookQuietly(Context c) {
        remember(c);
        long now = SystemClock.elapsedRealtime();
        if (now - triedAt < HOUR_MS) return; // offline, probably
        triedAt = now;
        lookAfter(c, BOX_MS);
    }

    /** The version the user hasn't heard of yet, or null. */
    static String unheard(Context c) {
        remember(c);
        return newer == null || newer.version.equals(Prefs.updateSeen(c)) || !isPossible(c) ? null : newer.version;
    }

    private static void remember(Context c) {
        if (remembered) return;
        remembered = true;
        try {
            String known = Prefs.release(c);
            if (known != null) newer = ifNewer(c, read(known));
        } catch (JSONException | IOException e) {
            newer = null;
        }
    }

    /** For the app's own screen. Shows what was found before, and looks again. */
    static void lookNow(Context c) { lookAfter(c, SCREEN_MS); }

    private static void lookAfter(Context c, long age) {
        if (state != IDLE) return;
        remember(c);
        if (Math.abs(System.currentTimeMillis() - Prefs.lookedAt(c)) > age) look(c, false);
    }

    /** @param asked by the user, who wants to hear how it went */
    static void look(Context context, boolean asked) {
        if (state != IDLE) return;
        Context c = context.getApplicationContext();
        change(LOOKING, null);
        new Thread(() -> {
            try {
                String answer = get();
                Release latest = read(answer);
                MAIN.post(() -> {
                    Prefs.setRelease(c, answer, System.currentTimeMillis());
                    newer = ifNewer(c, latest);
                    Log.i(TAG, "newest version is " + latest.version);
                    change(IDLE, asked && newer == null ? "You have the newest version" : null);
                    if (listener == null) tell(c);
                    BoxActivity.messagesChanged();
                });
            } catch (IOException | JSONException | RuntimeException e) {
                Log.w(TAG, "could not look for updates: " + e);
                MAIN.post(() -> change(IDLE, asked ? "Couldn't check. Are you online?" : null));
            }
        }, "updates").start();
    }

    private static final String NEWS = "updates";

    /** A notification, once for each version. Without a sound: it comes while music plays. */
    private static void tell(Context c) {
        if (newer == null || newer.version.equals(Prefs.updateTold(c)) || newer.version.equals(Prefs.updateSeen(c))
                || !isPossible(c) || !Allow.notifies(c)) return;
        NotificationManager all = c.getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(NEWS, "Updates", NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription("When there is a new version of Afterglow");
        channel.setSound(null, null);
        all.createNotificationChannel(channel);
        all.notify(NEWS, 1, new Notification.Builder(c, NEWS).setSmallIcon(R.drawable.ic_tile)
                .setContentTitle("Afterglow " + newer.version + " is here").setContentText("Tap to see what's new and update")
                .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true).build());
        Prefs.setUpdateTold(c, newer.version);
        Log.i(TAG, "told about " + newer.version);
    }

    /** They know by now. */
    static void untell(Context c) { c.getSystemService(NotificationManager.class).cancel(NEWS, 1); }

    private static Release ifNewer(Context c, Release r) {
        return Release.isNewer(r.version, self(c).versionName) ? r : null;
    }

    private static Release read(String answer) throws JSONException, IOException {
        JSONObject o = new JSONObject(answer);
        JSONArray files = o.getJSONArray("assets");
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.getJSONObject(i);
            if (!FILE.equals(f.getString("name"))) continue;
            String url = f.getString("browser_download_url"), digest = f.getString("digest");
            if (!url.startsWith(DOWNLOADS) || !digest.startsWith("sha256:")) throw new IOException("unexpected file");
            return new Release(o.getString("tag_name").replaceFirst("^v", ""), url, digest.substring(7),
                    f.getLong("size"), Release.news(o.optString("body")));
        }
        throw new IOException("no file in it");
    }

    private static String get() throws IOException {
        HttpURLConnection c = open(LATEST);
        try (InputStream in = c.getInputStream()) {
            byte[] all = in.readNBytes(MAX_NOTES + 1);
            if (all.length > MAX_NOTES) throw new IOException("too long");
            return new String(all, StandardCharsets.UTF_8);
        } finally {
            c.disconnect();
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8_000);
        c.setReadTimeout(20_000);
        c.setRequestProperty("User-Agent", "Afterglow (Android)");
        if (c.getResponseCode() != HttpURLConnection.HTTP_OK) {
            int code = c.getResponseCode();
            c.disconnect();
            throw new IOException("answered " + code);
        }
        return c;
    }

    // ---- installing ----

    static void install(Context context) {
        if (state != IDLE || newer == null) return;
        Context c = context.getApplicationContext();
        percent = 0;
        questioned = false;
        change(LOADING, null);
        new Thread(() -> {
            File file = new File(c.getCacheDir(), "update.apk");
            try {
                // What was found may be a day old, and there may be something newer by now.
                download(read(get()), file);
                MAIN.post(() -> change(INSTALLING, null));
                hand(c, file);
            } catch (IOException | JSONException | NoSuchAlgorithmException | RuntimeException e) {
                Log.w(TAG, "could not update: " + e);
                MAIN.post(() -> change(IDLE, "That didn't work. Tap to try again"));
            } finally {
                file.delete();
            }
        }, "update").start();
    }

    private static void download(Release r, File to) throws IOException, NoSuchAlgorithmException {
        if (r.size <= 0 || r.size > MAX_FILE) throw new IOException("odd size " + r.size);
        MessageDigest sum = MessageDigest.getInstance("SHA-256");
        HttpURLConnection c = open(r.url);
        long got = 0;
        try (InputStream in = c.getInputStream(); OutputStream out = new DigestOutputStream(Files.newOutputStream(to.toPath()), sum)) {
            byte[] part = new byte[16_384];
            for (int n; (n = in.read(part)) >= 0; ) {
                got += n;
                if (got > r.size) throw new IOException("longer than promised");
                out.write(part, 0, n);
                int now = (int) (100 * got / r.size);
                MAIN.post(() -> {
                    if (percent == now || state != LOADING) return;
                    percent = now;
                    change(LOADING, null);
                });
            }
        } finally {
            c.disconnect();
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : sum.digest()) hex.append(String.format("%02x", b));
        if (got != r.size || !hex.toString().equalsIgnoreCase(r.sha256)) throw new IOException("damaged on the way");
    }

    private static void hand(Context c, File file) throws IOException {
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName()); // anything else is refused
        p.setSize(file.length());
        int id = installer.createSession(p);
        try (PackageInstaller.Session s = installer.openSession(id)) {
            try (OutputStream out = s.openWrite("app", 0, file.length())) {
                Files.copy(file.toPath(), out);
                s.fsync(out);
            }
            Prefs.setUpdating(c, System.currentTimeMillis());
            // Android fills in how it went, so it has to be changeable.
            s.commit(PendingIntent.getBroadcast(c, id, new Intent(c, Answers.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE).getIntentSender());
        } catch (IOException | RuntimeException e) {
            installer.abandonSession(id);
            throw e;
        }
    }

    /** Android has asked the user whether to install it. */
    private static boolean questioned;

    /** The app's screen is back in front. Whoever left Android's question without an answer may want to try again: nothing is heard of that. */
    static void cameBack() {
        if (state != INSTALLING || !questioned) return;
        questioned = false;
        change(IDLE, null);
    }

    private static void change(int now, String words) {
        state = now;
        said = words;
        if (listener != null) listener.run();
    }

    /** How the installing goes. The last word comes to the new version, which then opens itself again. */
    public static final class Answers extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) {
                long ago = System.currentTimeMillis() - Prefs.updating(c);
                Prefs.setUpdating(c, 0);
                untell(c);
                Log.i(TAG, "updated to " + self(c).versionName);
                if (ago >= 0 && ago < REOPEN_WITHIN_MS) show(c, new Intent(c, MainActivity.class));
                return;
            }
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_SUCCESS) return;
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent question = i.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
                if (question != null && show(c, question)) {
                    questioned = true;
                    return;
                }
            }
            Prefs.setUpdating(c, 0);
            Log.w(TAG, "not updated: " + status + " " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
            change(IDLE, status == PackageInstaller.STATUS_FAILURE_ABORTED ? null
                    : status == PackageInstaller.STATUS_FAILURE_BLOCKED ? "Your phone blocked it. See the install steps on GitHub"
                    : status == PackageInstaller.STATUS_FAILURE_STORAGE ? "Not enough space on your phone"
                    : "That didn't work. Tap to try again");
        }

        private static boolean show(Context c, Intent page) {
            try {
                c.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            } catch (RuntimeException e) {
                Log.w(TAG, "could not open: " + e);
                return false;
            }
        }
    }
}
