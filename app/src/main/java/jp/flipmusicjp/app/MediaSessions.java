package jp.flipmusicjp.app;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.provider.Settings;

import java.util.List;

/** サービス／ウィジェットから使うメディアセッション共通処理。 */
final class MediaSessions {
    private MediaSessions() {}

    static ComponentName listenerComponent(Context c) {
        return new ComponentName(c, MediaListener.class);
    }

    static boolean hasListenerPermission(Context c) {
        try {
            String flat = Settings.Secure.getString(c.getContentResolver(),
                    "enabled_notification_listeners");
            if (flat == null) return false;
            String me = listenerComponent(c).flattenToString();
            for (String part : flat.split(":")) {
                if (part.equals(me)) return true;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /** 再生中のセッションを優先して1つ返す。なければ先頭、無ければnull。 */
    static MediaController pick(Context c) {
        try {
            MediaSessionManager msm = (MediaSessionManager)
                    c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return null;
            List<MediaController> list = msm.getActiveSessions(listenerComponent(c));
            if (list == null || list.isEmpty()) return null;
            for (MediaController mc : list) {
                if (isPlaying(mc)) return mc;
            }
            return list.get(0);
        } catch (Exception e) {
            return null;
        }
    }

    static boolean isPlaying(MediaController mc) {
        if (mc == null) return false;
        try {
            PlaybackState s = mc.getPlaybackState();
            return s != null && s.getState() == PlaybackState.STATE_PLAYING;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean isAnythingPlaying(Context c) {
        return isPlaying(pick(c));
    }

    /** which: 0=前へ 1=再生/一時停止 2=次へ */
    static void control(Context c, int which) {
        MediaController mc = pick(c);
        if (mc == null) return;
        try {
            MediaController.TransportControls tc = mc.getTransportControls();
            if (which == 0) tc.skipToPrevious();
            else if (which == 2) tc.skipToNext();
            else if (isPlaying(mc)) tc.pause();
            else tc.play();
        } catch (Exception ignored) {}
    }

    /** 再生中なら一時停止する（スリープタイマー用）。 */
    static void pause(Context c) {
        MediaController mc = pick(c);
        if (mc == null) return;
        try {
            if (isPlaying(mc)) mc.getTransportControls().pause();
        } catch (Exception ignored) {}
    }

    static Bitmap artOf(MediaController mc) {
        if (mc == null) return null;
        try {
            MediaMetadata m = mc.getMetadata();
            if (m == null) return null;
            Bitmap b = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
            return b != null && !b.isRecycled() ? b : null;
        } catch (Exception e) {
            return null;
        }
    }

    static String titleOf(MediaController mc) {
        if (mc == null) return null;
        try {
            MediaMetadata m = mc.getMetadata();
            if (m == null) return null;
            String t = m.getString(MediaMetadata.METADATA_KEY_TITLE);
            if (t == null) t = m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
            return t;
        } catch (Exception e) {
            return null;
        }
    }

    static String artistOf(MediaController mc) {
        if (mc == null) return null;
        try {
            MediaMetadata m = mc.getMetadata();
            if (m == null) return null;
            String a = m.getString(MediaMetadata.METADATA_KEY_ARTIST);
            if (a == null) a = m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
            return a;
        } catch (Exception e) {
            return null;
        }
    }
}
