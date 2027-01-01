package jp.flipmusicjp.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 再起動後、自動表示がONなら待機サービスを再開する（ベストエフォート）。 */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            if (Prefs.autoShow(context)) AutoShowService.start(context);
            if (Prefs.islandMode(context) == 2) IslandService.start(context);
        }
    }
}
