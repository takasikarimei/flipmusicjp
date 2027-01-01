package jp.flipmusicjp.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.session.MediaController;
import android.view.View;
import android.widget.RemoteViews;

/**
 * カバー画面ウィジェット（自動表示がブロックされた場合のフォールバック）。
 * 曲名表示＋前へ／再生・一時停止／次へ。
 */
public class MusicWidgetProvider extends AppWidgetProvider {
    static final String ACTION_PREV = "jp.flipmusicjp.app.WIDGET_PREV";
    static final String ACTION_PLAY_PAUSE = "jp.flipmusicjp.app.WIDGET_PLAY_PAUSE";
    static final String ACTION_NEXT = "jp.flipmusicjp.app.WIDGET_NEXT";

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) {
            manager.updateAppWidget(id, buildViews(context));
        }
    }

    @Override public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        String action = intent.getAction();
        if (ACTION_PREV.equals(action)) {
            MediaSessions.control(context, 0);
        } else if (ACTION_PLAY_PAUSE.equals(action)) {
            MediaSessions.control(context, 1);
        } else if (ACTION_NEXT.equals(action)) {
            MediaSessions.control(context, 2);
        } else {
            return;
        }
        // 状態反映は少し待ってから（セッション側の更新待ち）
        final PendingResult result = goAsync();
        final Context appContext = context.getApplicationContext();
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                new Runnable() {
                    @Override public void run() {
                        updateAll(appContext);
                        result.finish();
                    }
                }, 600L);
    }

    static void updateAll(Context context) {
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            int[] ids = manager.getAppWidgetIds(
                    new ComponentName(context, MusicWidgetProvider.class));
            if (ids == null || ids.length == 0) return;
            RemoteViews views = buildViews(context);
            for (int id : ids) manager.updateAppWidget(id, views);
        } catch (Exception ignored) {}
    }

    private static RemoteViews buildViews(Context context) {
        RemoteViews views = new RemoteViews(context.getPackageName(),
                R.layout.widget_music);
        MediaController mc = MediaSessions.pick(context);
        String title = MediaSessions.titleOf(mc);
        String artist = MediaSessions.artistOf(mc);
        boolean playing = MediaSessions.isPlaying(mc);

        if (!MediaSessions.hasListenerPermission(context)) {
            views.setTextViewText(R.id.widget_title, "FlipMusic JP");
            views.setTextViewText(R.id.widget_artist, "通知アクセス許可が必要です");
        } else if (mc == null) {
            views.setTextViewText(R.id.widget_title, "再生中の曲なし");
            views.setTextViewText(R.id.widget_artist, "タップでアプリを開く");
        } else {
            views.setTextViewText(R.id.widget_title,
                    title != null ? title : "（タイトルなし）");
            views.setTextViewText(R.id.widget_artist, artist != null ? artist : "");
        }
        views.setTextViewText(R.id.widget_play, playing ? "⏸" : "▶");
        // ジャケットの縮小画像（大きすぎると反映に失敗するため128pxまで）
        Bitmap art = MediaSessions.artOf(mc);
        if (art != null) {
            try {
                int size = 128;
                Bitmap thumb = Bitmap.createScaledBitmap(art, size, size, true);
                views.setImageViewBitmap(R.id.widget_art, thumb);
                views.setViewVisibility(R.id.widget_art, View.VISIBLE);
            } catch (Exception e) {
                views.setViewVisibility(R.id.widget_art, View.GONE);
            }
        } else {
            views.setViewVisibility(R.id.widget_art, View.GONE);
        }

        views.setOnClickPendingIntent(R.id.widget_prev,
                broadcast(context, ACTION_PREV, 10));
        views.setOnClickPendingIntent(R.id.widget_play,
                broadcast(context, ACTION_PLAY_PAUSE, 11));
        views.setOnClickPendingIntent(R.id.widget_next,
                broadcast(context, ACTION_NEXT, 12));

        Intent open = new Intent(context, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(context, 13, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_title, openPi);
        views.setOnClickPendingIntent(R.id.widget_artist, openPi);
        return views;
    }

    private static PendingIntent broadcast(Context context, String action, int code) {
        Intent i = new Intent(context, MusicWidgetProvider.class);
        i.setAction(action);
        return PendingIntent.getBroadcast(context, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
