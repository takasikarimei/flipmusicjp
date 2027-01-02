package jp.flipmusicjp.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.hardware.display.DisplayManager;
import android.os.IBinder;
import android.view.Display;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import rikka.shizuku.Shizuku;

/**
 * Shizuku連携（任意機能）。
 *
 * 公式API（dev.rikka.shizuku 13.1.5、api+provider+aidl+sharedで約60KB）を
 * 最小取り込みし、UserService経由でシェル権限コマンドを実行する。
 * 実行するのは固定文字列のコマンドのみで、外部入力は連結しない
 * （displayId等の数値のみ埋め込む）。
 *
 * Shizukuが無い／未許可でもアプリは従来どおり動作する。
 * カバー画面への直接起動はOne UIの制限で効かない場合がある（実機未確認）。
 */
final class ShizukuHelper {
    private ShizukuHelper() {}

    interface Callback { void onResult(String message); }

    private static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";
    private static final int REQUEST_CODE = 1001;
    private static IShellService shellService;
    private static ServiceConnection connection;
    private static boolean listenersAdded = false;
    private static Callback stateListener;
    private static Callback pendingPermissionCallback;

    /**
     * 起動時に1回呼ぶ。binder受信（sticky）・binder死亡・許可結果を
     * 監視し、状態が変わるたび stateListener へ通知する。
     * v5.2.0ではリスナーを許可要求時にしか張らず結果も捨てていたため、
     * 許可しても表示が更新されなかった。
     */
    static void init(Callback listener) {
        stateListener = listener;
        if (listenersAdded) return;
        listenersAdded = true;
        try {
            Shizuku.addBinderReceivedListenerSticky(() -> notifyState(null));
            Shizuku.addBinderDeadListener(() -> {
                shellService = null;
                notifyState(null);
            });
            Shizuku.addRequestPermissionResultListener(
                    (requestCode, grantResult) -> {
                        if (requestCode != REQUEST_CODE) return;
                        String msg = grantResult
                                == PackageManager.PERMISSION_GRANTED
                                ? "Shizukuを許可しました"
                                : "Shizukuの許可が拒否されました。"
                                        + "Shizukuアプリの「許可されたアプリ」"
                                        + "からも許可できます";
                        Callback cb = pendingPermissionCallback;
                        pendingPermissionCallback = null;
                        if (cb != null) cb.onResult(msg);
                        notifyState(null);
                    });
        } catch (Exception ignored) {}
    }

    private static void notifyState(String message) {
        Callback l = stateListener;
        if (l != null) l.onResult(message);
    }

    static boolean isInstalled(Context c) {
        // binderが届いていれば確実に入っている
        if (isRunning()) return true;
        try {
            c.getPackageManager().getPackageInfo(SHIZUKU_PKG, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean isRunning() {
        try {
            return Shizuku.pingBinder();
        } catch (Exception e) {
            return false;
        }
    }

    static boolean isGranted(Context c) {
        if (!isRunning()) return false;
        try {
            if (Shizuku.isPreV11()) {
                return c.checkSelfPermission(
                        "moe.shizuku.manager.permission.API_V23")
                        == PackageManager.PERMISSION_GRANTED;
            }
            return Shizuku.checkSelfPermission()
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return false;
        }
    }

    /** 診断付き状態表示（binder受信・バージョン・uid・権限）。 */
    static String statusText(Context c) {
        boolean installed = isInstalled(c);
        boolean binder = isRunning();
        StringBuilder sb = new StringBuilder();
        if (!installed) {
            sb.append("状態: Shizuku未インストール（連携なしでも使えます）");
        } else if (!binder) {
            sb.append("状態: Shizukuは入っていますが、まだ連携できていません。"
                    + "Shizukuアプリで開始したあと、このアプリを"
                    + "再起動してみてください");
        } else if (!isGranted(c)) {
            sb.append("状態: Shizuku連携済み・未許可。"
                    + "下のボタンで許可ダイアログを出してください");
        } else {
            sb.append("状態: Shizuku許可済み（カバー画面への直接起動や"
                    + "権限付与の簡略化が使えます）");
        }
        sb.append("\n診断: インストール=").append(installed ? "あり" : "なし")
                .append(" / binder=").append(binder ? "受信済み" : "未受信");
        if (binder) {
            try {
                sb.append(" / Shizuku v").append(Shizuku.getVersion())
                        .append(".").append(Shizuku.getServerPatchVersion())
                        .append(" / uid=").append(Shizuku.getUid())
                        .append(" / 権限=")
                        .append(isGranted(c) ? "許可" : "未許可");
            } catch (Exception e) {
                sb.append(" / 詳細取得エラー: ").append(e.getMessage());
            }
        }
        int savedId = Prefs.coverDisplayId(c);
        sb.append("\nカバーディスプレイ: 保存済みdisplayId=")
                .append(savedId >= 0 ? String.valueOf(savedId) : "なし");
        String diag = Prefs.displayDiag(c);
        if (diag != null && !diag.isEmpty()) {
            sb.append("\nディスプレイ診断: ").append(diag);
        }
        sb.append("\n").append(Displays.diagnostics(c));
        return sb.toString();
    }

    static void requestPermission(Context c, Callback cb) {
        if (!isInstalled(c)) {
            cb.onResult("Shizukuが入っていません。Playストア等で"
                    + "「Shizuku」を入れてからもう一度どうぞ");
            return;
        }
        if (!isRunning()) {
            // binder未受信: Shizuku未起動か、起動前にこのアプリが
            // 立ち上がっていた可能性。Shizukuアプリを開いて案内する
            try {
                Intent i = c.getPackageManager()
                        .getLaunchIntentForPackage(SHIZUKU_PKG);
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    c.startActivity(i);
                    cb.onResult("まだShizukuと連携できていません。"
                            + "Shizukuアプリで「開始」になっているか確認し、"
                            + "このアプリを再起動してからもう一度どうぞ");
                    return;
                }
            } catch (Exception ignored) {}
            cb.onResult("まだShizukuと連携できていません（binder未受信）。"
                    + "Shizukuを開始してこのアプリを再起動してください");
            return;
        }
        if (isGranted(c)) {
            cb.onResult("すでに許可済みです");
            return;
        }
        try {
            if (Shizuku.shouldShowRequestPermissionRationale()) {
                // 「今後表示しない」で拒否済みだとダイアログが出ない
                cb.onResult("許可ダイアログが出ない状態です。"
                        + "Shizukuアプリの「許可されたアプリ」から"
                        + "FlipMusic JPを許可してください");
                return;
            }
        } catch (Exception ignored) {}
        try {
            pendingPermissionCallback = cb;
            Shizuku.requestPermission(REQUEST_CODE);
            // 結果はinit()のリスナーで受け取り、表示を即時更新する
        } catch (Exception e) {
            pendingPermissionCallback = null;
            cb.onResult("許可を要求できませんでした: "
                    + e.getClass().getSimpleName()
                    + (e.getMessage() != null ? " " + e.getMessage() : ""));
        }
    }

    interface ServiceCallback { void onService(IShellService service); }

    /** UserServiceへ接続する（接続済みなら即時）。未許可ならnullを渡す。 */
    private static void ensureService(Context c, ServiceCallback cb) {
        if (!isGranted(c)) {
            cb.onService(null);
            return;
        }
        if (shellService != null) {
            cb.onService(shellService);
            return;
        }
        try {
            Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(
                    new ComponentName(c.getPackageName(),
                            ShellUserService.class.getName()))
                    .daemon(false)
                    .processNameSuffix("shell")
                    .debuggable(false)
                    .version(2);
            connection = new ServiceConnection() {
                @Override public void onServiceConnected(
                        ComponentName name, IBinder service) {
                    shellService = IShellService.Stub.asInterface(service);
                    cb.onService(shellService);
                }

                @Override public void onServiceDisconnected(ComponentName name) {
                    shellService = null;
                }
            };
            Shizuku.bindUserService(args, connection);
        } catch (Exception e) {
            cb.onService(null);
        }
    }

    /** シェル権限で固定コマンドを実行する（未許可なら失敗メッセージ）。 */
    private static void exec(Context c, String command, Callback cb) {
        if (!isGranted(c)) {
            cb.onResult("Shizukuが未許可のため実行できません");
            return;
        }
        ensureService(c, service -> {
            if (service == null) {
                cb.onResult("Shizukuサービスに接続できませんでした");
                return;
            }
            runExec(command, cb);
        });
    }

    /**
     * Shizuku経由ビジュアライザー開始。シェルuidプロセス側で
     * Visualizer(0)を動かすため、アプリにマイク権限は要らない。
     * 結果はCallbackへ "ok" またはエラー文を渡す。
     */
    static void startVisualizer(Context c, IVizCallback vizCallback,
            Callback cb) {
        ensureService(c, service -> {
            if (service == null) {
                cb.onResult("Shizukuが未許可のため開始できません");
                return;
            }
            new Thread(() -> {
                String result;
                try {
                    result = service.startVisualizer(vizCallback);
                } catch (Exception e) {
                    shellService = null;
                    result = "error: " + e.getMessage();
                }
                cb.onResult(result);
            }).start();
        });
    }

    static void stopVisualizer() {
        IShellService s = shellService;
        if (s == null) return;
        new Thread(() -> {
            try { s.stopVisualizer(); } catch (Exception ignored) {}
        }).start();
    }

    private static void runExec(String command, Callback cb) {
        new Thread(() -> {
            String result;
            try {
                result = shellService.exec(command);
            } catch (Exception e) {
                shellService = null;
                result = "error: " + e.getMessage();
            }
            cb.onResult(result);
        }).start();
    }

    /** 検出できたディスプレイ1件分。 */
    private static final class DisplayInfo {
        int id = -1;
        String name = "";
        int width = 0;
        int height = 0;
        String state = "";
        String source = "";

        String summary() {
            StringBuilder sb = new StringBuilder();
            sb.append("id=").append(id);
            if (!name.isEmpty()) sb.append("「").append(name).append("」");
            if (width > 0 && height > 0) {
                sb.append(" ").append(width).append("x").append(height);
            }
            if (!state.isEmpty()) sb.append(" state=").append(state);
            sb.append(" (").append(source).append(")");
            return sb.toString();
        }

        boolean looksLikeCover() {
            if (id <= 0) return false;
            String n = name.toLowerCase();
            if (n.contains("cover") || n.contains("sub")
                    || n.contains("front") || name.contains("カバー")
                    || name.contains("サブ")) {
                return true;
            }
            // カバー画面はほぼ正方形〜横長の小さい画面
            // （Flip6: 720x748、Flip4以前: 512x260）
            return width > 0 && width <= 900 && height > 0
                    && height <= width * 1.4f;
        }
    }

    /** DisplayManagerから見えるディスプレイ一覧（開いた状態では
     *  カバー画面が出てこないことがある）。 */
    private static List<DisplayInfo> localDisplays(Context c) {
        List<DisplayInfo> list = new ArrayList<>();
        try {
            DisplayManager dm = (DisplayManager)
                    c.getSystemService(Context.DISPLAY_SERVICE);
            if (dm == null) return list;
            for (Display d : dm.getDisplays()) {
                DisplayInfo info = new DisplayInfo();
                info.id = d.getDisplayId();
                try { info.name = d.getName() != null ? d.getName() : ""; }
                catch (Exception ignored) {}
                android.graphics.Point size = new android.graphics.Point();
                d.getRealSize(size);
                info.width = size.x;
                info.height = size.y;
                try {
                    int st = d.getState();
                    info.state = st == Display.STATE_ON ? "ON"
                            : st == Display.STATE_OFF ? "OFF"
                            : String.valueOf(st);
                } catch (Exception ignored) {}
                info.source = "アプリ";
                list.add(info);
            }
        } catch (Exception ignored) {}
        return list;
    }

    /**
     * `dumpsys display` の出力から全ディスプレイを拾う。
     * OFF状態のカバー画面も含まれる想定だが、形式は端末・One UIで
     * 変わるため、複数の手がかり（Display N: 見出し、displayId、
     * 解像度、state、名前）を堅牢にパースする。
     */
    private static List<DisplayInfo> parseDumpsysDisplays(String out) {
        Map<Integer, DisplayInfo> byId = new LinkedHashMap<>();
        if (out == null) return new ArrayList<>();
        // 論理ディスプレイの見出し「Display 0:」で区切る
        Pattern headPat = Pattern.compile("(?m)^\\s*Display (\\d+)\\s*:");
        Matcher hm = headPat.matcher(out);
        List<int[]> spans = new ArrayList<>(); // [id, start, end]
        while (hm.find()) {
            int id;
            try { id = Integer.parseInt(hm.group(1)); }
            catch (Exception e) { continue; }
            spans.add(new int[]{id, hm.start(), out.length()});
            if (spans.size() > 1) {
                spans.get(spans.size() - 2)[2] = hm.start();
            }
        }
        Pattern sizePat = Pattern.compile("(\\d{3,4})\\s*x\\s*(\\d{3,4})");
        Pattern namePat = Pattern.compile(
                "(?:DisplayInfo|DisplayDeviceInfo)\\s*\\{\\s*\"([^\"]*)\"");
        Pattern statePat = Pattern.compile(
                "(?i)(?:mState|state)\\s*[=:]\\s*(ON|OFF|DOZE|UNKNOWN)");
        for (int[] span : spans) {
            String chunk = out.substring(span[1],
                    Math.min(span[2], span[1] + 4000));
            DisplayInfo info = byId.get(span[0]);
            if (info == null) {
                info = new DisplayInfo();
                info.id = span[0];
                info.source = "dumpsys";
                byId.put(span[0], info);
            }
            Matcher sm = sizePat.matcher(chunk);
            if (sm.find()) {
                try {
                    info.width = Integer.parseInt(sm.group(1));
                    info.height = Integer.parseInt(sm.group(2));
                } catch (Exception ignored) {}
            }
            Matcher nm = namePat.matcher(chunk);
            if (nm.find() && info.name.isEmpty()) info.name = nm.group(1);
            Matcher stm = statePat.matcher(chunk);
            if (stm.find() && info.state.isEmpty()) {
                info.state = stm.group(1).toUpperCase();
            }
        }
        // 見出しが無い形式向け: displayId と解像度が同じ行にある行を拾う
        if (byId.isEmpty()) {
            Pattern linePat = Pattern.compile(
                    "displayId\\s*[=:]?\\s*(\\d+)[^\\n]*?(\\d{3,4})\\s*x\\s*(\\d{3,4})");
            Matcher lm = linePat.matcher(out);
            while (lm.find()) {
                try {
                    int id = Integer.parseInt(lm.group(1));
                    if (byId.containsKey(id)) continue;
                    DisplayInfo info = new DisplayInfo();
                    info.id = id;
                    info.width = Integer.parseInt(lm.group(2));
                    info.height = Integer.parseInt(lm.group(3));
                    info.source = "dumpsys";
                    byId.put(id, info);
                } catch (Exception ignored) {}
            }
        }
        return new ArrayList<>(byId.values());
    }

    /** 候補からカバー画面らしいものを選ぶ（名前一致＞ON＞小さい順）。 */
    private static DisplayInfo pickCover(List<DisplayInfo> list) {
        DisplayInfo best = null;
        int bestScore = -1;
        for (DisplayInfo info : list) {
            if (!info.looksLikeCover()) continue;
            int score = 0;
            String n = info.name.toLowerCase();
            if (n.contains("cover") || info.name.contains("カバー")) score += 4;
            if (n.contains("sub") || n.contains("front")
                    || info.name.contains("サブ")) score += 2;
            if ("ON".equals(info.state)) score += 2;
            if (info.width > 0 && info.width <= 900) score += 1;
            if (score > bestScore) {
                bestScore = score;
                best = info;
            }
        }
        return best;
    }

    private static String summarize(List<DisplayInfo> list) {
        if (list.isEmpty()) return "検出なし";
        StringBuilder sb = new StringBuilder();
        for (DisplayInfo info : list) {
            if (sb.length() > 0) sb.append(" / ");
            sb.append(info.summary());
        }
        return sb.toString();
    }

    private static String trimForDisplay(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) + "…" : t;
    }

    /**
     * カバー画面で起動しているらしいとき、そのdisplayIdを覚える。
     * 閉じた状態で一度検出できれば、開いた状態でも起動を試せる。
     */
    static void rememberCoverDisplayIfCurrent(Context c, boolean coverShape) {
        if (!coverShape) return;
        try {
            Display d = null;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                d = c.getDisplay();
            }
            if (d == null) {
                DisplayManager dm = (DisplayManager)
                        c.getSystemService(Context.DISPLAY_SERVICE);
                if (dm != null) d = dm.getDisplay(Display.DEFAULT_DISPLAY);
            }
            if (d != null && d.getDisplayId() > 0) {
                Prefs.setCoverDisplayId(c, d.getDisplayId());
            }
        } catch (Exception ignored) {}
    }

    /**
     * シェル権限でFlipMusicをカバー画面へ直接起動するテスト。
     * 開いた状態ではDisplayManagerにカバー画面が出ないことがあるため、
     * `dumpsys display`（OFF含む全列挙）でも探し、一度検出できたら
     * displayIdを保存して次回以降もそのIDへ起動を試す。
     */
    static void launchOnCoverDisplay(Context c, Callback cb) {
        List<DisplayInfo> local = localDisplays(c);
        DisplayInfo localCover = pickCover(local);
        if (!isGranted(c)) {
            String diag = "アプリから見える: " + summarize(local);
            Prefs.setDisplayDiag(c, diag);
            cb.onResult("Shizukuが未許可のため実行できません。" + diag);
            return;
        }
        // 固定コマンド。関係しそうな行だけに絞って出力量を抑える
        String dumpCmd = "dumpsys display | grep -E "
                + "'^ *Display [0-9]+:|DisplayInfo|DisplayDeviceInfo"
                + "|displayId|mDisplayId|mState|state=' | head -n 300";
        exec(c, dumpCmd, dumpResult -> {
            List<DisplayInfo> merged = new ArrayList<>(local);
            Map<Integer, DisplayInfo> byId = new LinkedHashMap<>();
            for (DisplayInfo info : merged) byId.put(info.id, info);
            for (DisplayInfo info : parseDumpsysDisplays(dumpResult)) {
                DisplayInfo existing = byId.get(info.id);
                if (existing == null) {
                    merged.add(info);
                    byId.put(info.id, info);
                } else {
                    // dumpsys側の情報で不足分を補う
                    if (existing.name.isEmpty()) existing.name = info.name;
                    if (existing.width <= 0) {
                        existing.width = info.width;
                        existing.height = info.height;
                    }
                    if (existing.state.isEmpty()) existing.state = info.state;
                    existing.source = "アプリ+dumpsys";
                }
            }
            DisplayInfo cover = pickCover(merged);
            int savedId = Prefs.coverDisplayId(c);
            String diag = "検出: " + summarize(merged)
                    + " / 保存済みid=" + (savedId >= 0 ? savedId : "なし");
            int targetId;
            String how;
            if (cover != null) {
                targetId = cover.id;
                how = "検出できたカバー画面";
                Prefs.setCoverDisplayId(c, targetId);
            } else if (localCover != null) {
                targetId = localCover.id;
                how = "検出できたカバー画面";
                Prefs.setCoverDisplayId(c, targetId);
            } else if (savedId > 0) {
                targetId = savedId;
                how = "保存済みのdisplayId";
            } else {
                Prefs.setDisplayDiag(c, diag);
                cb.onResult("カバーディスプレイが見つかりませんでした。"
                        + diag
                        + "。一度閉じた状態でFlipMusicを表示してから、"
                        + "もう一度試してみてください");
                return;
            }
            String cmd = "am start --display " + targetId
                    + " -n jp.flipmusicjp.app/.MainActivity";
            exec(c, cmd, result -> {
                String resultShort = trimForDisplay(result, 300);
                Prefs.setDisplayDiag(c, diag
                        + " / 起動先id=" + targetId + "（" + how + "）"
                        + " / 起動結果: " + resultShort);
                cb.onResult((result.contains("[exit 0]")
                        ? "カバー画面（display " + targetId + "）へ起動を送りました。"
                                + "閉じたときに表示されるか確認してみてください。"
                        : "起動コマンドがエラーを返しました。")
                        + diag + " / 起動結果: " + resultShort);
            });
        });
    }

    /**
     * 自動表示用: displayIdが分かっているときの軽量なカバー画面起動。
     * dumpsysは叩かず、am start --display だけをシェル権限で送る。
     * Good Lockのカバーランチャー登録なしでも、閉じた状態で
     * カバー画面へ出せる場合がある（One UIの制限で効かない場合もある）。
     * 結果は cb に "ok" / "ng" で返す。
     */
    static void launchOnCoverDisplayFast(Context c, int displayId,
                                         boolean aodWake, Callback cb) {
        if (!isGranted(c) || displayId <= 0) {
            cb.onResult("ng");
            return;
        }
        String cmd = "am start --display " + displayId
                + " -n jp.flipmusicjp.app/.MainActivity"
                + " --ez auto_show true"
                + (aodWake ? " --ez aod_wake true" : "");
        exec(c, cmd, result -> cb.onResult(
                result.contains("[exit 0]") ? "ok" : "ng"));
    }

    /**
     * セットアップに必要な権限をシェル権限でまとめて付与する。
     * マイク（実音声ビジュアライザー用）／通知アクセス／他アプリ上表示／
     * バッテリー最適化除外／
     * 不明なアプリのインストール。すべて自パッケージ向け固定コマンド。
     */
    static void grantSetupPermissions(Context c, Callback cb) {
        String pkg = "jp.flipmusicjp.app";
        String cmd = "pm grant " + pkg
                + " android.permission.RECORD_AUDIO; "
                + "appops set " + pkg + " RECORD_AUDIO allow; "
                + "cmd notification allow_listener "
                + pkg + "/.MediaListener; "
                + "appops set " + pkg + " SYSTEM_ALERT_WINDOW allow; "
                + "appops set " + pkg + " REQUEST_INSTALL_PACKAGES allow; "
                + "dumpsys deviceidle whitelist +" + pkg;
        exec(c, cmd, result -> cb.onResult(
                "権限付与を実行しました: " + result));
    }

    /** exec結果の先頭行（[exit N]行を除く）を取り出す。 */
    private static String firstLine(String result) {
        if (result == null) return "";
        for (String line : result.split("\n")) {
            String t = line.trim();
            if (!t.isEmpty() && !t.startsWith("[exit")) return t;
        }
        return "";
    }

    /** icon_blacklistの値として安全なトークン列か（英小文字・数字・_・,のみ）。 */
    private static boolean isSafeIconList(String v) {
        return v != null && v.matches("[a-z0-9_,]*");
    }

    /**
     * ステータスバーのメディアチップ（Now Bar）を隠す／戻す（v5.2.5）。
     *
     * One UIでは `settings put secure icon_blacklist` に
     * `ongoing_activity` を加えると、ステータスバーのメディアチップだけが
     * 消え、ロック画面／AODのNow Barは残ると報告されている
     * （通知シェード内のメディアプレイヤーも消える場合がある）。
     * 既存のリストは保持してマージし、OFFでは変更前の値へ正確に戻す。
     * 反映に端末再起動やSystem UI再起動が必要な場合がある。
     */
    static void setStatusMediaChipHidden(Context c, boolean hide, Callback cb) {
        exec(c, "settings get secure icon_blacklist", getResult -> {
            String current = firstLine(getResult);
            if ("null".equals(current) || "none".equals(current)) {
                current = "";
            }
            if (!isSafeIconList(current)) {
                cb.onResult("現在のicon_blacklistを読み取れませんでした: "
                        + trimForDisplay(getResult, 200));
                return;
            }
            List<String> tokens = new ArrayList<>();
            for (String t : current.split(",")) {
                if (!t.isEmpty()) tokens.add(t);
            }
            String command;
            if (hide) {
                if (Prefs.iconBlacklistPrev(c) == null) {
                    Prefs.setIconBlacklistPrev(c, current);
                }
                if (!tokens.contains("ongoing_activity")) {
                    tokens.add("ongoing_activity");
                }
                command = "settings put secure icon_blacklist "
                        + String.join(",", tokens);
            } else {
                String prev = Prefs.iconBlacklistPrev(c);
                if (prev != null && isSafeIconList(prev)) {
                    command = prev.isEmpty()
                            ? "settings delete secure icon_blacklist"
                            : "settings put secure icon_blacklist " + prev;
                } else {
                    tokens.remove("ongoing_activity");
                    command = tokens.isEmpty()
                            ? "settings delete secure icon_blacklist"
                            : "settings put secure icon_blacklist "
                                    + String.join(",", tokens);
                }
            }
            exec(c, command
                    + "; settings get secure icon_blacklist", result -> {
                String after = firstLine(result);
                boolean ok = hide
                        ? after.contains("ongoing_activity")
                        : !after.contains("ongoing_activity");
                if (!hide && ok) Prefs.setIconBlacklistPrev(c, null);
                cb.onResult((hide
                        ? "ステータスバーのメディア表示を隠しました。"
                                + "反映されない場合は端末を再起動してみてください。"
                                + "通知シェード内のメディアプレイヤーも"
                                + "消える場合があります"
                        : "ステータスバーのメディア表示を元に戻しました。"
                                + "反映されない場合は端末を再起動してみてください")
                        + "（icon_blacklist=" + after + "）"
                        + (ok ? "" : " ※設定値が想定と違います: "
                                + trimForDisplay(result, 200)));
            });
        });
    }

    // 再生中の左側ステータスバー非表示の状態（v5.2.38で強化）
    private static Boolean leftStatusApplied = null; // 検証済み適用状態
    private static boolean leftStatusBusy = false;
    private static boolean leftStatusDesired = false;
    private static Context leftStatusContext = null;
    private static long leftStatusLastVerifyMs = 0L;
    /** 設定画面表示用の診断（現在の値・適用結果）。 */
    static volatile String leftStatusDiag = "未実行";

    private static String nowHms() {
        return new java.text.SimpleDateFormat("HH:mm:ss",
                java.util.Locale.JAPAN).format(new java.util.Date());
    }

    /**
     * 曲がある間（一時停止中も含む）左側ステータスバーを隠す。
     * v5.2.31版が効かなかった可能性への対策（v5.2.38）:
     * - Samsungが未設定時に返す "none" を空として扱う
     *   （従来はトークン "none" ごと書き戻していた）
     * - 状態変化時だけでなく15秒ごとに現在値を読み直し、
     *   トークンが消えていたら再適用する（定期再適用）
     * - 書き込み後に読み戻して検証し、失敗したら次回再試行
     * - 時刻・メディアチップに加え、通知アイコンも
     *   `cmd statusbar send-disable-flag notification-icons` で隠す
     * - 診断文字列に設定・Shizuku権限・現在値・結果を残す
     * 停止・設定OFFでは clock/ongoing_activity を外し
     * （常時メディア非表示設定ON時は ongoing_activity を残す）、
     * 通知アイコンのdisableフラグも解除する。既存リストは保持。
     * なおOne UIでは ongoing_activity の反映に端末再起動や
     * System UI再起動が必要な場合がある（診断に明記）。
     */
    static void setLeftStatusHiddenWhilePlaying(Context c, boolean hide) {
        synchronized (ShizukuHelper.class) {
            leftStatusDesired = hide;
            leftStatusContext = c.getApplicationContext();
            if (leftStatusBusy) return;
            long now = android.os.SystemClock.uptimeMillis();
            boolean settled = leftStatusApplied != null
                    && leftStatusApplied == hide;
            if (settled && now - leftStatusLastVerifyMs < 15000L) return;
            if (!isGranted(c)) {
                leftStatusDiag = "設定=" + (hide ? "消す" : "消さない")
                        + " / Shizuku=" + (isRunning()
                                ? "起動中だが未許可" : "未起動/未連携")
                        + " のため未適用（" + nowHms() + "）";
                leftStatusLastVerifyMs = now;
                return;
            }
            leftStatusBusy = true;
        }
        exec(c, "settings get secure icon_blacklist", getResult -> {
            String current = firstLine(getResult);
            if ("null".equals(current) || "none".equals(current)) {
                current = "";
            }
            if (!isSafeIconList(current)) {
                synchronized (ShizukuHelper.class) {
                    leftStatusBusy = false;
                    leftStatusApplied = null;
                    leftStatusLastVerifyMs =
                            android.os.SystemClock.uptimeMillis();
                    leftStatusDiag = "icon_blacklistを読み取れませんでした: "
                            + trimForDisplay(getResult, 160)
                            + "（" + nowHms() + "）";
                }
                return;
            }
            List<String> tokens = new ArrayList<>();
            for (String t : current.split(",")) {
                if (!t.isEmpty() && !tokens.contains(t)) tokens.add(t);
            }
            boolean hadOurs = tokens.contains("clock")
                    || tokens.contains("ongoing_activity");
            if (hide) {
                if (!tokens.contains("clock")) tokens.add("clock");
                if (!tokens.contains("ongoing_activity")) {
                    tokens.add("ongoing_activity");
                }
            } else {
                tokens.remove("clock");
                if (!Prefs.hideStatusMedia(c)) {
                    tokens.remove("ongoing_activity");
                }
            }
            String put = tokens.isEmpty()
                    ? "settings delete secure icon_blacklist"
                    : "settings put secure icon_blacklist "
                            + String.join(",", tokens);
            // 通知アイコンはicon_blacklistにトークンが無いため
            // disableフラグで隠す。解除は自分が隠した痕跡がある
            // ときだけ行い、他所の設定を勝手に戻さない。
            String flag = hide
                    ? "; cmd statusbar send-disable-flag notification-icons"
                    : (hadOurs
                            ? "; cmd statusbar send-disable-flag none" : "");
            exec(c, put + flag + "; settings get secure icon_blacklist",
                    result -> {
                String after = firstLine(result);
                if ("null".equals(after) || "none".equals(after)) {
                    after = "";
                }
                List<String> afterTokens = new ArrayList<>();
                for (String t : after.split(",")) {
                    if (!t.isEmpty()) afterTokens.add(t);
                }
                boolean ok = hide
                        ? afterTokens.contains("clock")
                                && afterTokens.contains("ongoing_activity")
                        : !afterTokens.contains("clock")
                                && (Prefs.hideStatusMedia(c)
                                        || !afterTokens.contains(
                                                "ongoing_activity"));
                boolean again;
                synchronized (ShizukuHelper.class) {
                    leftStatusBusy = false;
                    leftStatusApplied = ok ? hide : null;
                    leftStatusLastVerifyMs =
                            android.os.SystemClock.uptimeMillis();
                    leftStatusDiag = "設定=" + (hide ? "消す" : "消さない")
                            + " / Shizuku=許可"
                            + " / icon_blacklist="
                            + (after.isEmpty() ? "(空)" : after)
                            + " / 結果=" + (ok ? "適用OK" : "適用NG・再試行します")
                            + "（" + nowHms() + "）"
                            + (hide && ok
                                    ? " ※値が入っても表示が消えない場合は"
                                            + "One UI側の反映待ちの可能性。"
                                            + "端末再起動で反映される場合あり"
                                    : "");
                    again = leftStatusDesired != hide;
                }
                if (again) {
                    Context ctx;
                    boolean want;
                    synchronized (ShizukuHelper.class) {
                        ctx = leftStatusContext;
                        want = leftStatusDesired;
                        leftStatusLastVerifyMs = 0L;
                    }
                    if (ctx != null) {
                        setLeftStatusHiddenWhilePlaying(ctx, want);
                    }
                }
            });
        });
    }

    /**
     * アイランド用ユーザー補助サービスをシェル権限で有効化する（v5.2.5）。
     * 既存の有効化済みサービス一覧は保持してマージする。
     * ユーザー補助は画面内容を読まず、アイランド描画だけに使う。
     */
    static void enableIslandAccessibility(Context c, Callback cb) {
        String component = "jp.flipmusicjp.app/"
                + "jp.flipmusicjp.app.IslandAccessibilityService";
        exec(c, "settings get secure enabled_accessibility_services",
                getResult -> {
            String current = firstLine(getResult);
            if ("null".equals(current)) current = "";
            // コンポーネント名として安全な文字だけ許可（注入防止）
            if (!current.matches("[A-Za-z0-9_./:]*")) {
                cb.onResult("現在のユーザー補助設定を読み取れませんでした。"
                        + "設定 → ユーザー補助から手動で有効化してください");
                return;
            }
            List<String> services = new ArrayList<>();
            for (String s : current.split(":")) {
                if (!s.isEmpty()) services.add(s);
            }
            if (!services.contains(component)) services.add(component);
            String command = "settings put secure "
                    + "enabled_accessibility_services "
                    + String.join(":", services)
                    + "; settings put secure accessibility_enabled 1";
            exec(c, command, result -> cb.onResult(
                    result.contains("[exit 0]")
                            ? "ユーザー補助サービスを有効化しました"
                            : "有効化に失敗しました。設定 → ユーザー補助から"
                                    + "手動で有効化してください: "
                                    + trimForDisplay(result, 200)));
        });
    }

    /**
     * Shizuku常時オン補助の有効化（v5.2.4）。
     * システム側のAOD/ambient表示設定を有効化し、自アプリへ
     * WRITE_SECURE_SETTINGSを付与、電池最適化から除外する。
     * Samsung AODそのものにアプリを表示できるわけではなく、
     * 画面OFF時に減光画面で復帰する導線と組み合わせて近づけるもの。
     * 無効化時はシステムAOD設定を勝手に戻さない（元から使っていた
     * 可能性があるため）。すべて固定コマンド。
     */
    static void applyAodAssist(Context c, Callback cb) {
        String pkg = "jp.flipmusicjp.app";
        String cmd = "pm grant " + pkg
                + " android.permission.WRITE_SECURE_SETTINGS; "
                + "settings put secure doze_always_on 1; "
                + "settings put secure doze_enabled 1; "
                + "settings put system aod_mode 1; "
                + "dumpsys deviceidle whitelist +" + pkg;
        exec(c, cmd, result -> cb.onResult(
                "常時オン補助を有効化しました: " + result));
    }
}
