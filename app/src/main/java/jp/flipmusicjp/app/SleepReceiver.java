package jp.flipmusicjp.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;

/** スリープタイマー満了時に再生を一時停止し、フェード前の音量へ戻す。 */
public final class SleepReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        Prefs.setSleepEndMs(context, 0L);
        MediaSessions.pause(context);
        int orig = Prefs.sleepFadeOrigVol(context);
        if (orig >= 0) {
            Prefs.setSleepFadeOrigVol(context, -1);
            try {
                AudioManager am = (AudioManager)
                        context.getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, orig, 0);
                }
            } catch (Exception ignored) {}
        }
    }
}
