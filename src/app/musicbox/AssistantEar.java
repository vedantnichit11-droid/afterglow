package app.musicbox;

import android.content.Intent;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

/** Android wants every assistant to have one. This one is deaf. */
public final class AssistantEar extends RecognitionService {
    @Override protected void onStartListening(Intent i, Callback c) {
        try {
            c.error(SpeechRecognizer.ERROR_CLIENT);
        } catch (android.os.RemoteException e) {
            // whoever asked is gone
        }
    }
    @Override protected void onStopListening(Callback c) {}
    @Override protected void onCancel(Callback c) {}
}
