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

    /** 曲を持つセッションが生きているか（一時停止中もtrue）。
     *  セッションなし・曲なし・停止状態ではfalse。 */
    static boolean hasTrackSession(MediaController mc) {
        if (mc == null) return false;
        String t = titleOf(mc);
        if (t == null || t.isEmpty()) return false;
        try {
            PlaybackState s = mc.getPlaybackState();
            if (s != null && (s.getState() == PlaybackState.STATE_NONE
                    || s.getState() == PlaybackState.STATE_STOPPED)) {
                return false;
            }
        } catch (Exception e) {
            return false;
        }
        return true;
    }

    /** 一時停止のまま放置とみなす時間（これを超えたら島を消す）。 */
    private static final long PAUSED_IDLE_LIMIT_MS = 60L * 60L * 1000L;

    /**
     * 曲を持つセッションが「今も生きている」かの厳密判定（v5.2.37）。
     * Spotify等を閉じても古いコントローラーには曲情報が残るため、
     * ①現在のアクティブセッション一覧に実在するか
     * ②再生状態が有効か（停止・エラー・状態なしは不可）
     * ③一時停止中はメディア通知が残っているか
     *    （アプリを閉じると通知が消える。再生中は通知不要）
     * ④一時停止のまま長時間放置されていないか
     * をすべて満たす場合のみtrue。一時停止直後は従来どおり残る。
     */
    static boolean hasLiveTrackSession(Context c, MediaController mc) {
        if (!hasTrackSession(mc)) return false;
        try {
            PlaybackState s = mc.getPlaybackState();
            if (s == null) return false;
            int state = s.getState();
            if (state == PlaybackState.STATE_NONE
                    || state == PlaybackState.STATE_STOPPED
                    || state == PlaybackState.STATE_ERROR) {
                return false;
            }
            // ① 古いセッションを掴んだままになっていないか
            MediaSessionManager msm = (MediaSessionManager)
                    c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return false;
            List<MediaController> list =
                    msm.getActiveSessions(listenerComponent(c));
            boolean alive = false;
            if (list != null) {
                for (MediaController live : list) {
                    if (live.getSessionToken() != null
                            && live.getSessionToken()
                                    .equals(mc.getSessionToken())) {
                        alive = true;
                        break;
                    }
                }
            }
            if (!alive) return false;
            if (state == PlaybackState.STATE_PLAYING
                    || state == PlaybackState.STATE_BUFFERING
                    || state == PlaybackState.STATE_CONNECTING) {
                return true;
            }
            // ③ 一時停止中: メディア通知が消えていたらアプリ終了とみなす
            Boolean notified =
                    MediaListener.hasMediaNotification(mc.getPackageName());
            if (notified != null && !notified) return false;
            // ④ 一時停止のまま長時間放置
            long updated = s.getLastPositionUpdateTime();
            if (updated > 0 && android.os.SystemClock.elapsedRealtime()
                    - updated > PAUSED_IDLE_LIMIT_MS) {
                return false;
            }
            return true;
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

    /** 現在の再生位置ms（再生中は経過ぶんを足す）。不明なら0。 */
    static long positionOf(MediaController mc) {
        if (mc == null) return 0L;
        try {
            PlaybackState st = mc.getPlaybackState();
            if (st == null) return 0L;
            long pos = st.getPosition();
            if (st.getState() == PlaybackState.STATE_PLAYING
                    && st.getLastPositionUpdateTime() > 0) {
                long dt = android.os.SystemClock.elapsedRealtime()
                        - st.getLastPositionUpdateTime();
                if (dt > 0) pos += (long) (dt * st.getPlaybackSpeed());
            }
            return Math.max(0L, pos);
        } catch (Exception e) {
            return 0L;
        }
    }

    /** 総時間ms。不明なら0。 */
    static long durationOf(MediaController mc) {
        if (mc == null) return 0L;
        try {
            MediaMetadata m = mc.getMetadata();
            if (m == null) return 0L;
            return Math.max(0L,
                    m.getLong(MediaMetadata.METADATA_KEY_DURATION));
        } catch (Exception e) {
            return 0L;
        }
    }

    /** 再生位置を変更する（アイランドのシーク用）。 */
    static void seekTo(Context c, long positionMs) {
        MediaController mc = pick(c);
        if (mc == null) return;
        try {
            mc.getTransportControls().seekTo(Math.max(0L, positionMs));
        } catch (Exception ignored) {}
    }

    static Bitmap artOf(MediaController mc) {
        if (mc == null) return null;
        try {
            MediaMetadata m = mc.getMetadata();
            if (m == null) return null;
            Bitmap b = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (b == null) {
                b = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            }
            return b != null && !b.isRecycled() ? b : null;
        } catch (Exception e) {
            return null;
        }
    }

    static String artUriOf(MediaController mc) {
        if (mc == null) return null;
        try {
            MediaMetadata m = mc.getMetadata();
            if (m == null) return null;
            String u = m.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI);
            if (u == null) u = m.getString(MediaMetadata.METADATA_KEY_ART_URI);
            if (u == null) {
                u = m.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI);
            }
            return u;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * ジャケットをURI（Spotify CDN高解像度候補含む）→iTunes検索の順で
     * 取得する（オーバーレイ用フォールバック、背景スレッドで呼ぶ）。
     * メタデータBitmapがプレースホルダーのまま届く場合の差し替え用。
     */
    static Bitmap fetchArt(Context c, String title, String artist,
                           String uri) {
        if (uri != null && uri.contains("scdn.co")) {
            int idx = uri.indexOf("ab67616d");
            if (idx >= 0 && uri.length() >= idx + 16) {
                for (String code : new String[]{"0000b273", "00001e02"}) {
                    Bitmap b = loadArtUri(c, uri.substring(0, idx + 8)
                            + code + uri.substring(idx + 16));
                    if (b != null) return b;
                }
            }
        }
        Bitmap b = loadArtUri(c, uri);
        if (b != null) return b;
        if (title == null || title.isEmpty()) return null;
        try {
            String term = title + (artist != null && !artist.isEmpty()
                    ? " " + artist.split(",")[0].trim() : "");
            String url = "https://itunes.apple.com/search?media=music"
                    + "&entity=song&limit=1&term="
                    + java.net.URLEncoder.encode(term, "UTF-8");
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                    new java.net.URL(url).openConnection();
            conn.setConnectTimeout(2500);
            conn.setReadTimeout(4000);
            if (conn.getResponseCode() != 200) return null;
            String json;
            try (java.io.InputStream in = conn.getInputStream();
                 java.io.ByteArrayOutputStream bos =
                         new java.io.ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                json = bos.toString("UTF-8");
            }
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("\"artworkUrl100\"\\s*:\\s*\"([^\"]+)\"")
                    .matcher(json);
            if (!m.find()) return null;
            return loadArtUri(c,
                    m.group(1).replace("100x100bb", "800x800bb"));
        } catch (Exception e) {
            return null;
        }
    }

    private static Bitmap loadArtUri(Context c, String uriStr) {
        if (uriStr == null || uriStr.isEmpty()) return null;
        try {
            java.io.InputStream in;
            if (uriStr.startsWith("content://")) {
                in = c.getContentResolver()
                        .openInputStream(android.net.Uri.parse(uriStr));
            } else if (uriStr.startsWith("http://")
                    || uriStr.startsWith("https://")) {
                java.net.HttpURLConnection conn =
                        (java.net.HttpURLConnection)
                                new java.net.URL(uriStr).openConnection();
                conn.setConnectTimeout(2500);
                conn.setReadTimeout(4000);
                conn.setInstanceFollowRedirects(true);
                if (conn.getResponseCode() != 200) return null;
                in = conn.getInputStream();
            } else {
                return null;
            }
            if (in == null) return null;
            try (java.io.InputStream src = in) {
                return android.graphics.BitmapFactory.decodeStream(src);
            }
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
