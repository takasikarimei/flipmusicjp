package jp.flipmusicjp.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * GitHub Releases によるアプリ内アップデート確認・ダウンロード。
 * 認証なしの公開APIのみ使用。失敗しても音楽UIを止めない。
 */
final class Updater {
    private static final String API =
            "https://api.github.com/repos/takasikarimei/flipmusicjp/releases/latest";

    static final class Release {
        String version;   // "0.3.2"（vなし）
        String notes;
        String apkUrl;
        long size;
    }

    interface CheckCallback {
        /** release=null かつ error=null は「最新です」。 */
        void onResult(Release release, String error);
    }

    interface DownloadCallback {
        void onProgress(int percent);
        void onDone(File file, String error);
    }

    private Updater() {}

    /** 現在のバージョン名（例 "0.3.2"）。取得失敗時は "0.0.0"。 */
    static String currentVersion(Context c) {
        try {
            String v = c.getPackageManager()
                    .getPackageInfo(c.getPackageName(), 0).versionName;
            return v != null ? v : "0.0.0";
        } catch (Exception e) {
            return "0.0.0";
        }
    }

    /** a が b より新しいセマンティックバージョンか。 */
    static boolean isNewer(String a, String b) {
        int[] pa = parse(a), pb = parse(b);
        for (int i = 0; i < 3; i++) {
            if (pa[i] != pb[i]) return pa[i] > pb[i];
        }
        return false;
    }

    private static int[] parse(String v) {
        int[] out = {0, 0, 0};
        if (v == null) return out;
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int dash = s.indexOf('-');
        if (dash >= 0) s = s.substring(0, dash);
        String[] parts = s.split("\\.");
        for (int i = 0; i < Math.min(3, parts.length); i++) {
            try {
                out[i] = Integer.parseInt(parts[i].replaceAll("[^0-9]", ""));
            } catch (Exception ignored) {}
        }
        return out;
    }

    static void check(Context ctx, CheckCallback cb) {
        final Handler main = new Handler(Looper.getMainLooper());
        final String current = currentVersion(ctx);
        new Thread(() -> {
            Release rel = null;
            String error = null;
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(API).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                conn.setRequestProperty("User-Agent", "FlipMusicJP/" + current);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                int code = conn.getResponseCode();
                if (code == 403 || code == 429) {
                    error = "GitHubの制限にかかりました。しばらくしてから試してください";
                } else if (code != 200) {
                    error = "確認できませんでした（HTTP " + code + "）";
                } else {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader r = new BufferedReader(new InputStreamReader(
                            conn.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = r.readLine()) != null) {
                            sb.append(line);
                            if (sb.length() > 1024 * 1024) {
                                throw new IllegalStateException("response too large");
                            }
                        }
                    }
                    JSONObject json = new JSONObject(sb.toString());
                    String tag = json.optString("tag_name", "");
                    String version = tag.startsWith("v") ? tag.substring(1) : tag;
                    if (version.isEmpty()) {
                        error = "更新情報を読み取れませんでした";
                    } else if (!isNewer(version, current)) {
                        rel = null; // 最新
                    } else {
                        Release found = new Release();
                        found.version = version;
                        found.notes = json.optString("body", "");
                        JSONArray assets = json.optJSONArray("assets");
                        if (assets != null) {
                            JSONObject fallback = null;
                            for (int i = 0; i < assets.length(); i++) {
                                JSONObject a = assets.optJSONObject(i);
                                if (a == null) continue;
                                String name = a.optString("name", "");
                                if (!name.toLowerCase().endsWith(".apk")) continue;
                                if (name.contains("FlipMusicJP")) {
                                    fallback = a;
                                    break;
                                }
                                if (fallback == null) fallback = a;
                            }
                            if (fallback != null) {
                                found.apkUrl = fallback.optString(
                                        "browser_download_url", "");
                                found.size = fallback.optLong("size", 0);
                            }
                        }
                        if (found.apkUrl == null || found.apkUrl.isEmpty()
                                || !isTrustedUrl(found.apkUrl)) {
                            error = "新しいバージョンがありますが、APKが見つかりませんでした";
                        } else {
                            rel = found;
                        }
                    }
                }
            } catch (Exception e) {
                error = "ネットワークに接続できませんでした";
            } finally {
                if (conn != null) conn.disconnect();
            }
            final Release r = rel;
            final String err = error;
            main.post(() -> cb.onResult(r, err));
        }, "update-check").start();
    }

    static void download(Context ctx, Release rel, DownloadCallback cb) {
        final Handler main = new Handler(Looper.getMainLooper());
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            File out = null;
            String error = null;
            HttpURLConnection conn = null;
            try {
                if (!isTrustedUrl(rel.apkUrl)) {
                    throw new IllegalStateException("untrusted url");
                }
                File dir = new File(app.getCacheDir(), "updates");
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new IllegalStateException("保存先を作れません");
                }
                out = new File(dir, "FlipMusicJP-v"
                        + rel.version.replaceAll("[^0-9A-Za-z._-]", "_") + ".apk");
                conn = (HttpURLConnection) new URL(rel.apkUrl).openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                conn.setRequestProperty("User-Agent",
                        "FlipMusicJP/" + currentVersion(app));
                conn.setInstanceFollowRedirects(true);
                int code = conn.getResponseCode();
                if (code != 200) {
                    error = "ダウンロードできませんでした（HTTP " + code + "）";
                    out = null;
                } else {
                    long total = rel.size > 0 ? rel.size : conn.getContentLengthLong();
                    long done = 0;
                    int lastPct = -1;
                    try (InputStream in = conn.getInputStream();
                         FileOutputStream fos = new FileOutputStream(out)) {
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            fos.write(buf, 0, n);
                            done += n;
                            if (done > 50L * 1024 * 1024) {
                                throw new IllegalStateException("too large");
                            }
                            if (total > 0) {
                                int pct = (int) (done * 100 / total);
                                if (pct != lastPct) {
                                    lastPct = pct;
                                    final int p = pct;
                                    main.post(() -> cb.onProgress(p));
                                }
                            }
                        }
                    }
                    if (total > 0 && done != total) {
                        error = "ダウンロードが途中で切れました。もう一度試してください";
                        //noinspection ResultOfMethodCallIgnored
                        out.delete();
                        out = null;
                    }
                }
            } catch (Exception e) {
                error = "ダウンロードに失敗しました。通信環境を確認してください";
                if (out != null) {
                    //noinspection ResultOfMethodCallIgnored
                    out.delete();
                    out = null;
                }
            } finally {
                if (conn != null) conn.disconnect();
            }
            final File f = out;
            final String err = error;
            main.post(() -> cb.onDone(f, err));
        }, "update-download").start();
    }

    /** GitHub配布ドメインのhttps URLだけ許可する。 */
    private static boolean isTrustedUrl(String url) {
        try {
            URL u = new URL(url);
            if (!"https".equalsIgnoreCase(u.getProtocol())) return false;
            String host = u.getHost().toLowerCase();
            return host.equals("github.com")
                    || host.endsWith(".githubusercontent.com");
        } catch (Exception e) {
            return false;
        }
    }
}
