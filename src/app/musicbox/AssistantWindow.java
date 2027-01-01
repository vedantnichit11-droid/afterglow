package app.musicbox;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.voice.VoiceInteractionSession;
import android.service.voice.VoiceInteractionSessionService;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsAnimationControlListener;
import android.view.WindowInsetsAnimationController;
import android.view.WindowInsetsController;
import android.view.WindowManager;

/** Where Android lets its assistant draw. */
public final class AssistantWindow extends VoiceInteractionSessionService {
    @Override public VoiceInteractionSession onNewSession(Bundle args) { return new Session(this); }

    static final class Session extends VoiceInteractionSession {
        private final Context context;
        private boolean barsDropped;

        Session(Context c) {
            super(c);
            context = c;
        }

        /** Called by the user, with the side button for one, there is nothing to cover. */
        @Override public void onPrepareShow(Bundle args, int flags) {
            setUiEnabled(args != null && args.getBoolean(Assistant.COVERS));
        }

        @Override public View onCreateContentView() {
            Window w = getWindow().getWindow();
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            lp.width = lp.height = WindowManager.LayoutParams.MATCH_PARENT;
            lp.format = PixelFormat.OPAQUE;
            lp.windowAnimations = 0;
            lp.setFitInsetsTypes(0);
            lp.setTitle("Afterglow cover");
            w.setAttributes(lp);

            w.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
            WindowInsetsController bars = w.getInsetsController();
            if (bars != null) {
                bars.hide(WindowInsets.Type.systemBars());
                bars.addOnControllableInsetsChangedListener(this::dropBars);
            }
            return Cover.view(context);
        }

        /** Android fades its bars out on top of this, see the same in {@link BoxActivity}. */
        private void dropBars(WindowInsetsController c, int types) {
            int bars = types & WindowInsets.Type.systemBars();
            if (bars == 0) barsDropped = false;
            if (bars == 0 || barsDropped) return;
            try {
                c.controlWindowInsetsAnimation(bars, 0, null, null, new WindowInsetsAnimationControlListener() {
                    @Override public void onReady(WindowInsetsAnimationController all, int which) { all.finish(false); }
                    @Override public void onFinished(WindowInsetsAnimationController all) {
                        barsDropped = true;
                        Log.i("Afterglow", "cover dropped the bars");
                    }
                    @Override public void onCancelled(WindowInsetsAnimationController all) {
                        new Handler(Looper.getMainLooper()).post(() -> c.hide(WindowInsets.Type.systemBars()));
                    }
                });
            } catch (IllegalStateException e) { // then they fade
                Log.w("Afterglow", "cover did not drop the bars", e);
            }
        }

        /** All of it can be touched. */
        @Override public void onComputeInsets(Insets out) {
            super.onComputeInsets(out);
            out.touchableInsets = Insets.TOUCHABLE_INSETS_FRAME;
        }

        @Override public void onShow(Bundle args, int flags) {
            super.onShow(args, flags);
            if (args != null && args.getBoolean(Assistant.COVERS)) {
                Cover.isHere(this);
                return;
            }
            hide();
            if (args != null && args.getBoolean(Assistant.PREPARES)) return;
            context.startActivity(new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }

        @Override public void onHide() {
            super.onHide();
            Cover.isGone(this);
        }

        // Android sends these while the phone locks, which is just when this is needed. It goes by itself, see Cover.
        @Override public void onCloseSystemDialogs() {}
        @Override public void onLockscreenShown() {}
    }
}
