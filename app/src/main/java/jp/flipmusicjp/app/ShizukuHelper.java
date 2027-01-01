package jp.flipmusicjp.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.hardware.display.DisplayManager;
import android.os.IBinder;
import android.view.Display;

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

    /** カバーディスプレイらしいdisplayIdを探す（無ければ-1）。 */
    static int findCoverDisplayId(Context c) {
        try {
            DisplayManager dm = (DisplayManager)
                    c.getSystemService(Context.DISPLAY_SERVICE);
            if (dm == null) return -1;
            for (Display d : dm.getDisplays()) {
                if (d.getDisplayId() == Display.DEFAULT_DISPLAY) continue;
                android.graphics.Point size = new android.graphics.Point();
                d.getRealSize(size);
                // カバー画面はほぼ正方形の小さい画面
                if (size.x > 0 && size.y > 0 && size.x <= 900) {
                    return d.getDisplayId();
                }
            }
        } catch (Exception ignored) {}
        return -1;
    }

    /** シェル権限でFlipMusicをカバー画面へ直接起動するテスト。 */
    static void launchOnCoverDisplay(Context c, Callback cb) {
        int displayId = findCoverDisplayId(c);
        if (displayId < 0) {
            cb.onResult("カバーディスプレイが見つかりませんでした"
                    + "（閉じた状態で試してみてください）");
            return;
        }
        String cmd = "am start --display " + displayId
                + " -n jp.flipmusicjp.app/.MainActivity";
        exec(c, cmd, result -> cb.onResult(
                result.contains("[exit 0]")
                        ? "カバー画面（display " + displayId + "）へ起動を送りました。"
                                + "表示されたか確認してみてください"
                        : "起動に失敗しました: " + result));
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
}
