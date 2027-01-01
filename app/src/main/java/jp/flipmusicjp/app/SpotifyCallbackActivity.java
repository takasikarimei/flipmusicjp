package jp.flipmusicjp.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Spotify認可のリダイレクト（flipmusicjp://spotify-callback）を受ける。
 * state検証とトークン交換（PKCE）をして、メイン画面へ戻る。
 */
public class SpotifyCallbackActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        TextView t = new TextView(this);
        t.setText("Spotifyと連携しています…");
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(16);
        t.setGravity(Gravity.CENTER);
        t.setBackgroundColor(0xFF050508);
        setContentView(t);

        final android.net.Uri data =
                getIntent() != null ? getIntent().getData() : null;
        new Thread(() -> {
            SpotifyPlaylists.Result r =
                    SpotifyPlaylists.handleCallback(this, data);
            runOnUiThread(() -> {
                Toast.makeText(this, r.message, Toast.LENGTH_LONG).show();
                Intent i = new Intent(this, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                i.putExtra("spotify_msg", r.message);
                try { startActivity(i); } catch (Exception ignored) {}
                finish();
            });
        }).start();
    }
}
