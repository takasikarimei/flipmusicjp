package jp.flipmusicjp.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 歌詞取得（v5.2.24）。
 *
 * 取得元は LRCLIB（https://lrclib.net）の無料API。登録・APIキー不要。
 * 歌詞ボタンで開いたときだけ取得し、結果は端末内キャッシュへ保存して
 * 同じ曲で再取得しない（見つからなかった結果も7日間キャッシュする）。
 * 429（レート制限）のときは自動リトライせず、その旨を返す。
 */
final class Lyrics {
    private Lyrics() {}

    static final class Line {
        final long timeMs;
        final String text;
        Line(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text;
        }
    }

    static final class Result {
        boolean found = false;
        boolean instrumental = false;
        boolean rateLimited = false;
        String error = null;
        String plain = null;
        final List<Line> synced = new ArrayList<>();
    }

    private static final String BASE = "https://lrclib.net/api";
    private static final String UA =
            "FlipMusicJP/5.2.24 (https://github.com/takasikarimei/flipmusicjp)";
    private static final long NOT_FOUND_CACHE_MS = 7L * 24 * 60 * 60 * 1000;

    /** 背景スレッドで呼ぶこと。 */
    static Result fetch(Context ctx, String title, String artist,
                        String album, long durationMs) {
        Result r = new Result();
        if (title == null || title.trim().isEmpty()) {
            r.error = "再生中の曲がありません";
            return r;
        }
        long durationSec = durationMs > 0 ? Math.round(durationMs / 1000.0) : 0;
        File cache = cacheFile(ctx, title, artist, durationSec);
        File notFound = new File(cache.getAbsolutePath() + ".nf");
        try {
            if (cache.isFile()) {
                JSONObject obj = new JSONObject(readFile(cache));
                fill(r, obj);
                if (r.found || r.instrumental) return r;
            }
            if (notFound.isFile()
                    && System.currentTimeMillis() - notFound.lastModified()
                            < NOT_FOUND_CACHE_MS) {
                return r; // found=false のまま（再取得しない）
            }
        } catch (Exception ignored) {}

        try {
            JSONObject obj = null;
            // アルバム名と長さが分かれば正確な署名検索を先に試す
            if (album != null && !album.trim().isEmpty() && durationSec > 0) {
                String url = BASE + "/get?track_name=" + enc(title)
                        + "&artist_name=" + enc(artist != null ? artist : "")
                        + "&album_name=" + enc(album)
                        + "&duration=" + durationSec;
                HttpResult hr = httpGet(url);
                if (hr.code == 200) obj = new JSONObject(hr.body);
                else if (hr.code == 429) { r.rateLimited = true; return r; }
            }
            if (obj == null) {
                String url = BASE + "/search?track_name=" + enc(title)
                        + "&artist_name=" + enc(artist != null ? artist : "");
                HttpResult hr = httpGet(url);
                if (hr.code == 429) { r.rateLimited = true; return r; }
                if (hr.code != 200) {
                    r.error = "歌詞を取得できませんでした（通信エラー）";
                    return r;
                }
                obj = pickBest(new JSONArray(hr.body), title, artist,
                        durationSec);
            }
            if (obj == null) {
                writeFile(notFound, "1");
                return r;
            }
            fill(r, obj);
            if (r.found || r.instrumental) {
                writeFile(cache, obj.toString());
                //noinspection ResultOfMethodCallIgnored
                notFound.delete();
            } else {
                writeFile(notFound, "1");
            }
            return r;
        } catch (Exception e) {
            r.error = "歌詞を取得できませんでした（通信エラー）";
            return r;
        }
    }

    static void clearCache(Context ctx) {
        File dir = new File(ctx.getCacheDir(), "lyrics");
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    private static void fill(Result r, JSONObject obj) {
        r.instrumental = obj.optBoolean("instrumental", false);
        String synced = obj.optString("syncedLyrics", "");
        if (synced != null && !synced.trim().isEmpty()
                && !"null".equals(synced)) {
            parseLrc(synced, r.synced);
        }
        String plain = obj.optString("plainLyrics", "");
        if (plain != null && !plain.trim().isEmpty()
                && !"null".equals(plain)) {
            r.plain = plain.trim();
        }
        r.found = !r.synced.isEmpty() || r.plain != null;
    }

    /** 検索結果から曲名・アーティスト・長さが最も合うものを選ぶ。 */
    private static JSONObject pickBest(JSONArray arr, String title,
                                       String artist, long durationSec) {
        JSONObject best = null;
        double bestScore = -1;
        String nt = normalize(title);
        String na = normalize(artist);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            boolean hasSynced = !o.optString("syncedLyrics", "").trim().isEmpty();
            boolean hasPlain = !o.optString("plainLyrics", "").trim().isEmpty();
            if (!hasSynced && !hasPlain && !o.optBoolean("instrumental", false)) {
                continue;
            }
            double score = 0;
            if (normalize(o.optString("trackName", "")).equals(nt)) score += 40;
            if (!na.isEmpty()
                    && normalize(o.optString("artistName", "")).equals(na)) {
                score += 40;
            }
            if (durationSec > 0) {
                double d = o.optDouble("duration", 0);
                if (d > 0) {
                    double diff = Math.abs(d - durationSec);
                    if (diff <= 2) score += 30;
                    else if (diff <= 5) score += 18;
                    else if (diff <= 15) score += 6;
                    else score -= Math.min(30, diff);
                }
            }
            if (hasSynced) score += 10;
            if (score > bestScore) {
                bestScore = score;
                best = o;
            }
        }
        // あまりに合わない候補（別曲の可能性）は採用しない
        return bestScore >= 40 ? best : null;
    }

    private static String normalize(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}　・〜~]", "");
    }

    private static final Pattern TIME_TAG =
            Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern OFFSET_TAG =
            Pattern.compile("\\[offset:\\s*([+-]?\\d+)\\s*\\]",
                    Pattern.CASE_INSENSITIVE);

    private static void parseLrc(String lrc, List<Line> out) {
        long offset = 0;
        Matcher om = OFFSET_TAG.matcher(lrc);
        if (om.find()) {
            try { offset = Long.parseLong(om.group(1)); } catch (Exception ignored) {}
        }
        for (String raw : lrc.split("\n")) {
            String line = raw.trim();
            Matcher m = TIME_TAG.matcher(line);
            List<Long> times = new ArrayList<>();
            int end = 0;
            while (m.find()) {
                if (m.start() > end + 1) break; // 行頭のタグだけ対象
                long min = Long.parseLong(m.group(1));
                long sec = Long.parseLong(m.group(2));
                long frac = 0;
                String f = m.group(3);
                if (f != null) {
                    frac = Long.parseLong(f);
                    if (f.length() == 1) frac *= 100;
                    else if (f.length() == 2) frac *= 10;
                }
                times.add(min * 60000 + sec * 1000 + frac);
                end = m.end();
            }
            if (times.isEmpty()) continue;
            String text = line.substring(end).trim();
            for (long t : times) {
                out.add(new Line(Math.max(0, t - offset), text));
            }
        }
        Collections.sort(out, (a, b) -> Long.compare(a.timeMs, b.timeMs));
    }

    // ---- HTTP / キャッシュ ----
    private static final class HttpResult {
        int code;
        String body = "";
    }

    private static HttpResult httpGet(String url) throws Exception {
        HttpURLConnection conn =
                (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(10000);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Accept", "application/json");
        HttpResult hr = new HttpResult();
        hr.code = conn.getResponseCode();
        InputStream in = hr.code >= 200 && hr.code < 300
                ? conn.getInputStream() : conn.getErrorStream();
        if (in != null) {
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8))) {
                char[] buf = new char[8192];
                int n;
                while ((n = br.read(buf)) > 0) {
                    sb.append(buf, 0, n);
                    if (sb.length() > 2_000_000) break;
                }
            }
            hr.body = sb.toString();
        }
        conn.disconnect();
        return hr;
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s != null ? s.trim() : "", "UTF-8");
    }

    private static File cacheFile(Context ctx, String title, String artist,
                                  long durationSec) {
        File dir = new File(ctx.getCacheDir(), "lyrics");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        String key = normalize(title) + "|" + normalize(artist)
                + "|" + durationSec;
        return new File(dir, sha256(key) + ".json");
    }

    private static String sha256(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256")
                    .digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(s.hashCode());
        }
    }

    private static String readFile(File f) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(
                new FileInputStream(f), StandardCharsets.UTF_8))) {
            char[] buf = new char[8192];
            int n;
            while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
        }
        return sb.toString();
    }

    private static void writeFile(File f, String content) {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }
}
