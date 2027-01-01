package app.musicbox;

import android.os.Bundle;
import android.service.voice.VoiceInteractionService;
import android.service.voice.VoiceInteractionSession;
import android.util.Log;

/**
 * The phone's digital assistant may draw over the lock screen. That is all this is for, see {@link Cover}: it doesn't
 * listen, and it never asks what is on the screen. Nothing happens in here unless the user has chosen Afterglow in
 * Android's settings.
 */
public final class Assistant extends VoiceInteractionService {
    static final String COVERS = "covers", PREPARES = "prepares";
    private static Assistant instance;

    @Override public void onReady() {
        super.onReady();
        instance = this;
        setDisabledShowContext(VoiceInteractionSession.SHOW_WITH_ASSIST | VoiceInteractionSession.SHOW_WITH_SCREENSHOT);
        ask(PREPARES); // the first time takes Android more than a second
    }

    @Override public void onShutdown() {
        instance = null;
        Cover.drop();
        super.onShutdown();
    }

    /** Android brings the window a moment later. */
    static boolean cover() { return instance != null && instance.ask(COVERS); }

    private boolean ask(String why) {
        Bundle what = new Bundle();
        what.putBoolean(why, true);
        try {
            showSession(what, 0);
            return true;
        } catch (RuntimeException e) { // another assistant was chosen just now: then it goes without
            Log.w("Afterglow", "no cover", e);
            return false;
        }
    }
}
