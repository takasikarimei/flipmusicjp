package jp.flipmusicjp.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** スリープタイマー満了時に再生を一時停止する。 */
public final class SleepReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        Prefs.setSleepEndMs(context, 0L);
        MediaSessions.pause(context);
    }
}
