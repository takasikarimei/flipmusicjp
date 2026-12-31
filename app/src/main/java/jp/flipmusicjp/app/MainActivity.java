package jp.flipmusicjp.app;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;

/**
 * FlipMusic JP - Galaxy Z Flip6 カバー画面（ほぼ正方形の小画面）向け
 * 音楽コントローラー。再生中のメディアセッション（Spotify等）を
 * 大きなボタンで操作する。ファイル再生はしない。
 */
public class MainActivity extends Activity {
    private ImageView art;
    private TextView title, artist, elapsed, total, volLabel, status;
    private SeekBar seek;
    private Button playBtn, actionBtn;
    private LinearLayout controls;

    private MediaSessionManager msm;
    private MediaController controller;
    private AudioManager audio;
    private boolean seeking = false;
    private boolean resumed = false;
    private long durationMs = 0;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            // 許可直後でリスナー未接続／セッション出現／別アプリ再生開始に追従
            if (controller == null) refreshController();
            else maybeSwitchToPlaying();
            updateProgress();
            updateVolLabel();
            handler.postDelayed(this, 1000);
        }
    };

    private final MediaController.Callback cb = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata m) { showMetadata(m); }
        @Override public void onPlaybackStateChanged(PlaybackState s) { showState(s); }
        @Override public void onSessionDestroyed() { refreshController(); }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override public void onActiveSessionsChanged(List<MediaController> list) {
                    refreshController();
                }
            };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        msm = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
        audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        buildUi();
    }

    // ---------- UI ----------
    private TextView tv(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button bigBtn(String label, float weight, View.OnClickListener l) {
        Button btn = new Button(this);
        btn.setText(label); btn.setTextSize(30);
        btn.setAllCaps(false);
        btn.setMinHeight(0); btn.setMinimumHeight(0);
        btn.setPadding(2, 2, 2, 2);
        btn.setTextColor(Color.WHITE);
        btn.setBackgroundColor(Color.rgb(38, 38, 38));
        btn.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, weight);
        p.setMargins(4, 4, 4, 4);
        btn.setLayoutParams(p);
        return btn;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(10, 8, 10, 8);

        // アルバムアート（残りスペースを全部使う）
        FrameLayout artBox = new FrameLayout(this);
        artBox.setBackgroundColor(Color.rgb(24, 24, 24));
        TextView note = tv("♪", 72, Color.rgb(90, 90, 90), false);
        artBox.addView(note, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artBox.addView(art, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(artBox, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        title = tv("再生中の曲なし", 21, Color.WHITE, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        title.setMarqueeRepeatLimit(-1);
        title.setSelected(true);
        title.setPadding(0, 6, 0, 0);
        root.addView(title);

        artist = tv("", 15, Color.rgb(170, 170, 170), false);
        artist.setSingleLine(true);
        artist.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        artist.setMarqueeRepeatLimit(-1);
        artist.setSelected(true);
        root.addView(artist);

        // 進捗バー＋時間
        seek = new SeekBar(this);
        seek.setMax(1000);
        seek.setPadding(16, 10, 16, 2);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser && durationMs > 0) {
                    elapsed.setText(fmt(durationMs * p / 1000));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { seeking = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                seeking = false;
                if (controller == null || durationMs <= 0) return;
                PlaybackState s = controller.getPlaybackState();
                if (s != null && (s.getActions() & PlaybackState.ACTION_SEEK_TO) != 0) {
                    controller.getTransportControls().seekTo(durationMs * sb.getProgress() / 1000);
                } else {
                    toast("このアプリはシークに対応していません");
                }
            }
        });
        root.addView(seek);

        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        elapsed = tv("0:00", 13, Color.rgb(170, 170, 170), false);
        total = tv("0:00", 13, Color.rgb(170, 170, 170), false);
        timeRow.addView(elapsed, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        timeRow.addView(total, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(timeRow);

        // 状態メッセージ＋アクションボタン（権限なし／セッションなし時）
        status = tv("", 15, Color.rgb(255, 200, 90), false);
        status.setPadding(4, 4, 4, 4);
        status.setVisibility(View.GONE);
        root.addView(status);
        actionBtn = new Button(this);
        actionBtn.setTextSize(17);
        actionBtn.setAllCaps(false);
        actionBtn.setVisibility(View.GONE);
        root.addView(actionBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        // 操作ボタン群
        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.addView(bigBtn("⏮", 1f, v -> cmd(0)));
        playBtn = bigBtn("▶", 1.5f, v -> cmd(1));
        playBtn.setTextSize(38);
        row1.addView(playBtn);
        row1.addView(bigBtn("⏭", 1f, v -> cmd(2)));
        controls.addView(row1, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.6f));

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.addView(bigBtn("🔉 −", 1f, v -> volume(false)));
        volLabel = tv("", 16, Color.rgb(200, 200, 200), false);
        row2.addView(volLabel, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 0.8f));
        row2.addView(bigBtn("🔊 ＋", 1f, v -> volume(true)));
        controls.addView(row2, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(controls, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.15f));

        setContentView(root);
        updateVolLabel();
    }

    // ---------- セッション管理 ----------
    private boolean hasListenerPermission() {
        try {
            String flat = Settings.Secure.getString(getContentResolver(),
                    "enabled_notification_listeners");
            if (flat == null) return false;
            String me = new ComponentName(this, MediaListener.class).flattenToString();
            for (String part : flat.split(":")) {
                if (part.equals(me)) return true;
            }
            return false;
        } catch (Exception e) { return false; }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener,
                    new ComponentName(this, MediaListener.class), handler);
        } catch (Exception ignored) {}
        refreshController();
        handler.post(tick);
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        handler.removeCallbacksAndMessages(null);
        try { msm.removeOnActiveSessionsChangedListener(sessionsListener); }
        catch (Exception ignored) {}
        setController(null);
    }

    @Override protected void onDestroy() {
        setController(null);
        super.onDestroy();
    }

    private void setController(MediaController c) {
        if (controller == c) return;
        if (controller != null) {
            try { controller.unregisterCallback(cb); } catch (Exception ignored) {}
        }
        controller = c;
        if (controller != null) {
            try {
                controller.registerCallback(cb, handler);
            } catch (Exception e) {
                controller = null;
                clearTrackUi();
                return;
            }
            try {
                showMetadata(controller.getMetadata());
                showState(controller.getPlaybackState());
            } catch (Exception e) {
                clearTrackUi();
            }
        }
    }

    private void clearTrackUi() {
        title.setText("再生中の曲なし");
        artist.setText("");
        art.setImageBitmap(null);
        durationMs = 0;
        seek.setProgress(0);
        elapsed.setText("0:00"); total.setText("0:00");
        playBtn.setText("▶");
    }

    /** 別アプリが再生を始めたらそちらへ切り替える（tickから毎秒確認）。 */
    private void maybeSwitchToPlaying() {
        try {
            PlaybackState cur = controller.getPlaybackState();
            if (cur != null && cur.getState() == PlaybackState.STATE_PLAYING) return;
            List<MediaController> list = msm.getActiveSessions(
                    new ComponentName(this, MediaListener.class));
            if (list == null) return;
            for (MediaController c : list) {
                try {
                    PlaybackState s = c.getPlaybackState();
                    if (s != null && s.getState() == PlaybackState.STATE_PLAYING
                            && c != controller) {
                        status.setVisibility(View.GONE);
                        actionBtn.setVisibility(View.GONE);
                        setController(c);
                        return;
                    }
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }

    private void refreshController() {
        if (!resumed) return;
        if (!hasListenerPermission()) {
            setController(null);
            clearTrackUi();
            showStatus("再生中の曲を操作するには「通知へのアクセス」許可が必要です"
                            + "（許可できない場合はアプリ情報→制限付き設定を許可）",
                    "許可設定を開く", v -> {
                        try {
                            startActivity(new Intent(
                                    Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                        } catch (Exception e) { toast("設定を開けませんでした"); }
                    });
            return;
        }
        List<MediaController> list = null;
        try {
            list = msm.getActiveSessions(new ComponentName(this, MediaListener.class));
        } catch (SecurityException e) {
            // 許可直後でリスナーがまだ接続されていない場合。tickで再試行する。
            setController(null);
            clearTrackUi();
            showStatus("許可を確認中です。少し待っても表示されない場合は設定を開いてください",
                    "許可設定を開く", v -> {
                        try {
                            startActivity(new Intent(
                                    Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                        } catch (Exception ex) { toast("設定を開けませんでした"); }
                    });
            return;
        } catch (Exception ignored) {}
        MediaController pick = null;
        if (list != null) {
            for (MediaController c : list) {
                try {
                    PlaybackState s = c.getPlaybackState();
                    if (s != null && s.getState() == PlaybackState.STATE_PLAYING) {
                        pick = c; break;
                    }
                } catch (Exception ignored) {}
            }
            if (pick == null && !list.isEmpty()) pick = list.get(0);
        }
        if (pick == null) {
            setController(null);
            clearTrackUi();
            showStatus("音楽アプリで再生を始めると、ここで操作できます",
                    "Spotifyを開く", v -> launchMusic());
        } else {
            status.setVisibility(View.GONE);
            actionBtn.setVisibility(View.GONE);
            setController(pick);
        }
    }

    private void showStatus(String msg, String btnLabel, View.OnClickListener l) {
        status.setText(msg);
        status.setVisibility(View.VISIBLE);
        actionBtn.setText(btnLabel);
        actionBtn.setOnClickListener(l);
        actionBtn.setVisibility(View.VISIBLE);
    }

    private void launchMusic() {
        String[] pkgs = {"com.spotify.music",
                "com.google.android.apps.youtube.music",
                "com.amazon.mp3",
                "com.google.android.youtube"};
        for (String p : pkgs) {
            Intent i = getPackageManager().getLaunchIntentForPackage(p);
            if (i != null) {
                try { startActivity(i); return; } catch (Exception ignored) {}
            }
        }
        toast("音楽アプリが見つかりません");
    }

    // ---------- 表示更新 ----------
    private void showMetadata(MediaMetadata m) {
        if (m == null) { clearTrackUi(); return; }
        String t = m.getString(MediaMetadata.METADATA_KEY_TITLE);
        if (t == null) t = m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        String a = m.getString(MediaMetadata.METADATA_KEY_ARTIST);
        if (a == null) a = m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        title.setText(t != null ? t : "（タイトルなし）");
        artist.setText(a != null ? a : "");
        durationMs = m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (durationMs < 0) durationMs = 0;
        total.setText(fmt(durationMs));
        Bitmap bmp = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (bmp == null) bmp = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (bmp == null) bmp = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        if (bmp != null && Math.max(bmp.getWidth(), bmp.getHeight()) > 720) {
            float scale = 720f / Math.max(bmp.getWidth(), bmp.getHeight());
            try {
                bmp = Bitmap.createScaledBitmap(bmp,
                        Math.max(1, Math.round(bmp.getWidth() * scale)),
                        Math.max(1, Math.round(bmp.getHeight() * scale)), true);
            } catch (Exception ignored) {}
        }
        art.setImageBitmap(bmp);
        updateProgress();
    }

    private void showState(PlaybackState s) {
        boolean playing = s != null && s.getState() == PlaybackState.STATE_PLAYING;
        playBtn.setText(playing ? "⏸" : "▶");
        updateProgress();
    }

    private void updateProgress() {
        if (controller == null || seeking) return;
        PlaybackState s;
        try {
            s = controller.getPlaybackState();
        } catch (Exception e) {
            setController(null);
            refreshController();
            return;
        }
        if (s == null) return;
        long pos = s.getPosition();
        if (s.getState() == PlaybackState.STATE_PLAYING
                && s.getLastPositionUpdateTime() > 0) {
            long dt = SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime();
            if (dt > 0) pos += (long) (dt * s.getPlaybackSpeed());
        }
        if (pos < 0) pos = 0;
        if (durationMs <= 0) {
            // ライブ配信など長さ不明: バーは0、経過だけ表示
            seek.setProgress(0);
            elapsed.setText(fmt(pos));
            total.setText("--:--");
            return;
        }
        if (pos > durationMs) pos = durationMs;
        seek.setProgress((int) (pos * 1000 / durationMs));
        elapsed.setText(fmt(pos));
    }

    private String fmt(long ms) {
        long sec = ms / 1000;
        return String.format(Locale.JAPAN, "%d:%02d", sec / 60, sec % 60);
    }

    // ---------- 操作 ----------
    private void cmd(int which) {
        if (controller == null) { refreshController(); return; }
        try {
            MediaController.TransportControls tc = controller.getTransportControls();
            if (which == 0) tc.skipToPrevious();
            else if (which == 2) tc.skipToNext();
            else {
                PlaybackState s = controller.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) tc.pause();
                else tc.play();
            }
        } catch (Exception e) {
            toast("操作できませんでした");
            refreshController();
        }
    }

    private void volume(boolean up) {
        try {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    up ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, 0);
        } catch (Exception ignored) {}
        updateVolLabel();
    }

    private void updateVolLabel() {
        try {
            int cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            volLabel.setText(max > 0 ? "音量 " + (cur * 100 / max) + "%" : "");
        } catch (Exception ignored) {}
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
