package jp.flipmusicjp.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Spotifyプレイリスト（v5.2.17）。
 *
 * 2つの経路がある。
 * 1) 登録なし: プレイリストURL/URIを手動保存し、メディアセッションの
 *    playFromUri か spotify: ディープリンクで再生を試みる。
 * 2) 任意のWeb API連携: ユーザー自身がSpotify Developer Dashboardで
 *    登録したClient IDを使い、Authorization Code + PKCE（S256）で認可する。
 *    Client Secretは使わない・入力させない・埋め込まない。
 *    トークンは端末内のみ（Keystore鍵で暗号化して保存）、ログに出さない。
 */
final class SpotifyPlaylists {
    private SpotifyPlaylists() {}

    static final String REDIRECT_URI = "flipmusicjp://spotify-callback";
    private static final String SCOPES =
            "playlist-read-private playlist-read-collaborative"
                    + " user-modify-playback-state user-read-playback-state";
    private static final String PREFS = "flipmusicjp";
    private static final Object TOKEN_LOCK = new Object();

    static final class Item {
        String name = "";
        String id = "";
        String imageUrl = "";
        int trackCount = -1;
        boolean manual;
        boolean linked;

        String uri() { return "spotify:playlist:" + id; }

        String sourceLabel() {
            if (manual && linked) return "保存済み＋Spotify連携";
            return linked ? "Spotify連携" : "保存済み";
        }
    }

    static final class Result {
        final boolean ok;
        final String message;
        Result(boolean ok, String message) {
            this.ok = ok;
            this.message = message;
        }
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------- プレイリストURL/URIの解析 ----------
    private static final Pattern ID_PATTERN =
            Pattern.compile("[A-Za-z0-9]{10,40}");

    /**
     * 貼られたURL/URIからプレイリストIDを取り出す。対応形式以外はnull。
     * spotify:playlist:ID / spotify:user:X:playlist:ID /
     * https://open.spotify.com/playlist/ID（intl-xx/ や ?si= 付きも可）
     */
    static String parsePlaylistId(String input) {
        if (input == null) return null;
        String s = input.trim();
        if (s.isEmpty()) return null;
        // 共有テキストにURLが埋まっている場合はURL部分だけ拾う
        Matcher urlM = Pattern.compile(
                "https?://open\\.spotify\\.com/[^\\s]+").matcher(s);
        if (urlM.find()) s = urlM.group();
        Matcher uriM = Pattern.compile(
                "spotify:(?:user:[^:\\s]+:)?playlist:([A-Za-z0-9]+)")
                .matcher(s);
        if (uriM.find()) {
            String id = uriM.group(1);
            return ID_PATTERN.matcher(id).matches() ? id : null;
        }
        Matcher webM = Pattern.compile(
                "open\\.spotify\\.com/(?:intl-[a-zA-Z-]+/)?"
                        + "(?:embed/)?playlist/([A-Za-z0-9]+)")
                .matcher(s);
        if (webM.find()) {
            String id = webM.group(1);
            return ID_PATTERN.matcher(id).matches() ? id : null;
        }
        return null;
    }

    // ---------- 手動保存リスト ----------
    static List<Item> manualItems(Context c) {
        List<Item> out = new ArrayList<>();
        String raw = sp(c).getString("spotify_manual", "");
        if (raw == null || raw.isEmpty()) return out;
        for (String line : raw.split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length < 2) continue;
            String id = parsePlaylistId(f[1]);
            if (id == null) continue;
            Item it = new Item();
            it.name = f[0].isEmpty() ? "プレイリスト" : f[0];
            it.id = id;
            it.manual = true;
            out.add(it);
        }
        return out;
    }

    /** 同じIDは名前を更新して先頭へ。最大50件。 */
    static void addManual(Context c, String name, String id) {
        List<Item> items = manualItems(c);
        List<Item> kept = new ArrayList<>();
        for (Item it : items) {
            if (!it.id.equals(id)) kept.add(it);
        }
        Item item = new Item();
        item.name = name == null || name.trim().isEmpty()
                ? "プレイリスト" : name.trim();
        item.id = id;
        item.manual = true;
        kept.add(0, item);
        saveManual(c, kept);
    }

    static void removeManual(Context c, String id) {
        List<Item> kept = new ArrayList<>();
        for (Item it : manualItems(c)) {
            if (!it.id.equals(id)) kept.add(it);
        }
        saveManual(c, kept);
    }

    private static void saveManual(Context c, List<Item> items) {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (Item it : items) {
            if (n >= 50) break;
            if (n > 0) sb.append('\n');
            sb.append(it.name.replace('\t', ' ').replace('\n', ' '))
                    .append('\t').append(it.uri());
            n++;
        }
        sp(c).edit().putString("spotify_manual", sb.toString()).apply();
    }

    // ---------- Client ID / トークン保存 ----------
    static String clientId(Context c) {
        String v = sp(c).getString("spotify_client_id", "");
        return v != null ? v : "";
    }

    static void setClientId(Context c, String v) {
        sp(c).edit().putString("spotify_client_id",
                v != null ? v.trim() : "").apply();
    }

    static boolean isLinked(Context c) {
        return !readSecret(c, "spotify_refresh").isEmpty();
    }

    static void unlink(Context c) {
        sp(c).edit()
                .remove("spotify_access")
                .remove("spotify_refresh")
                .remove("spotify_expiry")
                .remove("spotify_verifier")
                .remove("spotify_state")
                .remove("spotify_state_at")
                .apply();
    }

    /** トークンはKeystore鍵でAES-GCM暗号化して保存する（失敗時は平文）。 */
    private static void writeSecret(Context c, String key, String value) {
        String stored;
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, secretKey());
            byte[] iv = cipher.getIV();
            byte[] enc = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            stored = "enc:" + Base64.encodeToString(iv, Base64.NO_WRAP)
                    + ":" + Base64.encodeToString(enc, Base64.NO_WRAP);
        } catch (Exception e) {
            stored = "plain:" + value;
        }
        sp(c).edit().putString(key, stored).apply();
    }

    private static String readSecret(Context c, String key) {
        String stored = sp(c).getString(key, "");
        if (stored == null || stored.isEmpty()) return "";
        if (stored.startsWith("plain:")) return stored.substring(6);
        if (!stored.startsWith("enc:")) return "";
        try {
            String[] parts = stored.split(":", 3);
            byte[] iv = Base64.decode(parts[1], Base64.NO_WRAP);
            byte[] enc = Base64.decode(parts[2], Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, secretKey(),
                    new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(enc), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static SecretKey secretKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        String alias = "flipmusicjp_spotify";
        if (ks.containsAlias(alias)) {
            return ((KeyStore.SecretKeyEntry) ks.getEntry(alias, null))
                    .getSecretKey();
        }
        KeyGenerator gen = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return gen.generateKey();
    }

    // ---------- PKCE認可 ----------
    private static String randomToken(int len) {
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
                + "abcdefghijklmnopqrstuvwxyz0123456789-._~";
        SecureRandom rnd = new SecureRandom();
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(chars.charAt(rnd.nextInt(chars.length())));
        }
        return sb.toString();
    }

    private static String base64Url(byte[] data) {
        return Base64.encodeToString(data,
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    /** 認可URLを作る。code_verifierとstateは端末内に保存し、戻りで検証する。 */
    static String buildAuthUrl(Context c, String clientId) throws Exception {
        String verifier = randomToken(64);
        String state = randomToken(32);
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        String challenge = base64Url(
                md.digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        sp(c).edit()
                .putString("spotify_verifier", verifier)
                .putString("spotify_state", state)
                .putLong("spotify_state_at", System.currentTimeMillis())
                .apply();
        return "https://accounts.spotify.com/authorize"
                + "?response_type=code"
                + "&client_id=" + URLEncoder.encode(clientId, "UTF-8")
                + "&scope=" + URLEncoder.encode(SCOPES, "UTF-8")
                + "&redirect_uri=" + URLEncoder.encode(REDIRECT_URI, "UTF-8")
                + "&state=" + URLEncoder.encode(state, "UTF-8")
                + "&code_challenge_method=S256"
                + "&code_challenge=" + URLEncoder.encode(challenge, "UTF-8");
    }

    /** リダイレクト（flipmusicjp://spotify-callback）を受けてトークン交換する。 */
    static Result handleCallback(Context c, Uri data) {
        if (data == null) return new Result(false, "連携がキャンセルされました");
        String error = data.getQueryParameter("error");
        String code = data.getQueryParameter("code");
        String state = data.getQueryParameter("state");
        String savedState = sp(c).getString("spotify_state", "");
        String verifier = sp(c).getString("spotify_verifier", "");
        long stateAt = sp(c).getLong("spotify_state_at", 0L);
        // 待ち受けは一度きり。結果によらず消す
        sp(c).edit().remove("spotify_verifier")
                .remove("spotify_state").remove("spotify_state_at").apply();
        if (error != null) {
            return new Result(false, "Spotify連携が許可されませんでした");
        }
        if (code == null || code.isEmpty() || verifier == null
                || verifier.isEmpty()) {
            return new Result(false, "連携コードを受け取れませんでした");
        }
        if (savedState == null || savedState.isEmpty()
                || !savedState.equals(state)
                || System.currentTimeMillis() - stateAt > 10 * 60_000L) {
            return new Result(false,
                    "連携の確認に失敗しました。もう一度連携してください");
        }
        try {
            String body = "grant_type=authorization_code"
                    + "&code=" + URLEncoder.encode(code, "UTF-8")
                    + "&redirect_uri="
                    + URLEncoder.encode(REDIRECT_URI, "UTF-8")
                    + "&client_id="
                    + URLEncoder.encode(clientId(c), "UTF-8")
                    + "&code_verifier="
                    + URLEncoder.encode(verifier, "UTF-8");
            JSONObject json = postForm(
                    "https://accounts.spotify.com/api/token", body);
            saveTokens(c, json);
            return new Result(true, "Spotifyと連携しました");
        } catch (Exception e) {
            return new Result(false,
                    "トークン交換に失敗しました。Client IDとRedirect URI"
                            + "（" + REDIRECT_URI + "）の登録を確認してください");
        }
    }

    private static void saveTokens(Context c, JSONObject json)
            throws Exception {
        String access = json.optString("access_token", "");
        if (access.isEmpty()) throw new Exception("no access token");
        writeSecret(c, "spotify_access", access);
        String refresh = json.optString("refresh_token", "");
        if (!refresh.isEmpty()) writeSecret(c, "spotify_refresh", refresh);
        long expiresIn = json.optLong("expires_in", 3600L);
        sp(c).edit().putLong("spotify_expiry",
                System.currentTimeMillis() + expiresIn * 1000L).apply();
    }

    /** 有効なアクセストークンを返す（期限切れならリフレッシュ）。無ければnull。 */
    private static String accessToken(Context c, boolean forceRefresh) {
        synchronized (TOKEN_LOCK) {
            long expiry = sp(c).getLong("spotify_expiry", 0L);
            String access = readSecret(c, "spotify_access");
            if (!forceRefresh && !access.isEmpty()
                    && expiry > System.currentTimeMillis() + 60_000L) {
                return access;
            }
            String refresh = readSecret(c, "spotify_refresh");
            if (refresh.isEmpty() || clientId(c).isEmpty()) return null;
            try {
                String body = "grant_type=refresh_token"
                        + "&refresh_token="
                        + URLEncoder.encode(refresh, "UTF-8")
                        + "&client_id="
                        + URLEncoder.encode(clientId(c), "UTF-8");
                JSONObject json = postForm(
                        "https://accounts.spotify.com/api/token", body);
                saveTokens(c, json);
                return readSecret(c, "spotify_access");
            } catch (Exception e) {
                return null;
            }
        }
    }

    // ---------- Web API ----------
    /** 自分のプレイリスト一覧（最大200件までページング）。 */
    static List<Item> fetchPlaylists(Context c) throws Exception {
        String token = accessToken(c, false);
        if (token == null) throw new Exception("連携が切れています");
        List<Item> out = new ArrayList<>();
        String url = "https://api.spotify.com/v1/me/playlists?limit=50";
        for (int page = 0; page < 4 && url != null; page++) {
            HttpResult res = http("GET", url, token, null);
            if (res.code == 401 && page == 0) {
                token = accessToken(c, true);
                if (token == null) throw new Exception("連携が切れています");
                res = http("GET", url, token, null);
            }
            if (res.code == 429) {
                throw new Exception("Spotify側で少し待つ必要があります"
                        + "（レート制限）");
            }
            if (res.code != 200) {
                throw new Exception("プレイリスト取得に失敗しました（"
                        + res.code + "）");
            }
            JSONObject json = new JSONObject(res.body);
            JSONArray items = json.optJSONArray("items");
            if (items != null) {
                for (int i = 0; i < items.length(); i++) {
                    JSONObject o = items.optJSONObject(i);
                    if (o == null) continue;
                    String id = o.optString("id", "");
                    if (id.isEmpty()) continue;
                    Item it = new Item();
                    it.id = id;
                    it.name = o.optString("name", "プレイリスト");
                    it.linked = true;
                    JSONObject tracks = o.optJSONObject("tracks");
                    if (tracks != null) {
                        it.trackCount = tracks.optInt("total", -1);
                    }
                    JSONArray images = o.optJSONArray("images");
                    if (images != null && images.length() > 0) {
                        // 小さい方（末尾寄り）を選んで取得を軽くする
                        JSONObject img = images.optJSONObject(
                                Math.min(1, images.length() - 1));
                        if (img != null) it.imageUrl = img.optString("url", "");
                    }
                    out.add(it);
                }
            }
            String next = json.optString("next", "");
            url = next.isEmpty() || "null".equals(next) ? null : next;
        }
        return out;
    }

    /**
     * Web APIで再生する。戻り値はHTTPステータス（204=成功）。
     * 404=アクティブデバイスなし、403=Premium等で不可、-1=通信/連携エラー。
     */
    static int playViaApi(Context c, String playlistUri) {
        String token = accessToken(c, false);
        if (token == null) return -1;
        try {
            String body = "{\"context_uri\":\"" + playlistUri + "\"}";
            HttpResult res = http("PUT",
                    "https://api.spotify.com/v1/me/player/play", token, body);
            if (res.code == 401) {
                token = accessToken(c, true);
                if (token == null) return -1;
                res = http("PUT",
                        "https://api.spotify.com/v1/me/player/play",
                        token, body);
            }
            return res.code;
        } catch (Exception e) {
            return -1;
        }
    }

    // ---------- HTTP ----------
    private static final class HttpResult {
        int code;
        String body = "";
    }

    private static JSONObject postForm(String url, String body)
            throws Exception {
        HttpURLConnection conn = (HttpURLConnection)
                new URL(url).openConnection();
        conn.setConnectTimeout(6000);
        conn.setReadTimeout(10000);
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type",
                "application/x-www-form-urlencoded");
        conn.setDoOutput(true);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.getBytes(StandardCharsets.UTF_8));
        }
        int code = conn.getResponseCode();
        String text = readAll(code >= 200 && code < 300
                ? conn.getInputStream() : conn.getErrorStream());
        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code);
        }
        return new JSONObject(text);
    }

    private static HttpResult http(String method, String url, String token,
                                   String jsonBody) throws Exception {
        HttpURLConnection conn = (HttpURLConnection)
                new URL(url).openConnection();
        conn.setConnectTimeout(6000);
        conn.setReadTimeout(10000);
        conn.setRequestMethod(method);
        conn.setRequestProperty("Authorization", "Bearer " + token);
        if (jsonBody != null) {
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(jsonBody.getBytes(StandardCharsets.UTF_8));
            }
        }
        HttpResult res = new HttpResult();
        res.code = conn.getResponseCode();
        res.body = readAll(res.code >= 200 && res.code < 300
                ? conn.getInputStream() : conn.getErrorStream());
        return res;
    }

    private static String readAll(InputStream in) {
        if (in == null) return "";
        try (InputStream src = in;
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = src.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > 4 * 1024 * 1024) break;
            }
            return bos.toString("UTF-8");
        } catch (Exception e) {
            return "";
        }
    }
}
