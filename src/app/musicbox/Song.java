package app.musicbox;

import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.text.TextUtils;

/** What a player says it is playing. Fields are null when the player doesn't say. */
final class Song {
    final String title, artist, album;
    /** In milliseconds, 0 if unknown. */
    final long length;
    final Bitmap cover;
    /** False if the cover is missing or borrowed from the notification, which may still show the last song. */
    final boolean coverIsSure;

    private Song(String title, String artist, String album, long length, Bitmap cover, boolean coverIsSure) {
        this.title = title;
        this.artist = artist;
        this.album = album;
        this.length = length;
        this.cover = cover;
        this.coverIsSure = coverIsSure;
    }

    static Song of(MediaController c) {
        if (c == null) return new Song(null, null, null, 0, null, false);
        MediaMetadata m = c.getMetadata();
        Bitmap art = null;
        if (m != null) {
            art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        }
        boolean sure = art != null;
        if (art == null) art = MediaWatcher.notificationCover(c.getPackageName());
        return new Song(
                first(m, MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE),
                first(m, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                        MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
                first(m, MediaMetadata.METADATA_KEY_ALBUM),
                m == null ? 0 : Math.max(0, m.getLong(MediaMetadata.METADATA_KEY_DURATION)),
                art, sure);
    }

    /** Tells songs apart when looking for lyrics. */
    String key() { return title + "\n" + artist + "\n" + album + "\n" + length / 1000; }

    private static String first(MediaMetadata m, String... keys) {
        if (m == null) return null;
        for (String k : keys) {
            CharSequence s = m.getText(k);
            if (!TextUtils.isEmpty(s)) return s.toString();
        }
        return null;
    }
}
