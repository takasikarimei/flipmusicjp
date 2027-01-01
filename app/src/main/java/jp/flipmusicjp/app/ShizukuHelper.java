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
    private static IShellService shellService;
    private static ServiceConnection connection;
    private static boolean listenerAdded = false;

    static boolean isInstalled(Context c) {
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
        if (!isInstalled(c) || !isRunning()) return false;
        try {
            return Shizuku.checkSelfPermission()
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return false;
        }
    }

    static String statusText(Context c) {
        if (!isInstalled(c)) {
            return "状態: Shizuku未インストール（連携なしでも使えます）";
        }
        if (!isRunning()) {
            return "状態: Shizukuは入っていますが起動していません。"
                    + "Shizukuアプリで開始してください";
        }
        if (!isGranted(c)) {
            return "状態: Shizuku起動中・未許可";
        }
        return "状態: Shizuku許可済み（カバー画面への直接起動や"
                + "権限付与の簡略化が使えます）";
    }

    static void requestPermission(Context c, Callback cb) {
        if (!isInstalled(c)) {
            cb.onResult("Shizukuが入っていません。Playストア等で"
                    + "「Shizuku」を入れてからもう一度どうぞ");
            return;
        }
        if (!isRunning()) {
            // Shizukuアプリを開いて開始してもらう
            try {
                Intent i = c.getPackageManager()
                        .getLaunchIntentForPackage(SHIZUKU_PKG);
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    c.startActivity(i);
                    cb.onResult("Shizukuアプリを開きました。開始してから"
                            + "戻ってきてください");
                    return;
                }
            } catch (Exception ignored) {}
            cb.onResult("Shizukuが起動していません");
            return;
        }
        if (isGranted(c)) {
            cb.onResult("すでに許可済みです");
            return;
        }
        try {
            if (!listenerAdded) {
                listenerAdded = true;
                Shizuku.addRequestPermissionResultListener(
                        (requestCode, grantResult) -> {
                            // 結果は設定画面の再表示で反映される
                        });
            }
            Shizuku.requestPermission(1001);
            cb.onResult("許可ダイアログを出しました。許可したら"
                    + "設定を開き直してください");
        } catch (Exception e) {
            cb.onResult("許可を要求できませんでした");
        }
    }

    /** シェル権限で固定コマンドを実行する（未許可なら失敗メッセージ）。 */
    private static void exec(Context c, String command, Callback cb) {
        if (!isGranted(c)) {
            cb.onResult("Shizukuが未許可のため実行できません");
            return;
        }
        if (shellService != null) {
            runExec(command, cb);
            return;
        }
        try {
            Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(
                    new ComponentName(c.getPackageName(),
                            ShellUserService.class.getName()))
                    .daemon(false)
                    .processNameSuffix("shell")
                    .debuggable(false)
                    .version(1);
            connection = new ServiceConnection() {
                @Override public void onServiceConnected(
                        ComponentName name, IBinder service) {
                    shellService = IShellService.Stub.asInterface(service);
                    runExec(command, cb);
                }

                @Override public void onServiceDisconnected(ComponentName name) {
                    shellService = null;
                }
            };
            Shizuku.bindUserService(args, connection);
        } catch (Exception e) {
            cb.onResult("Shizukuサービスに接続できませんでした");
        }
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
     * 通知アクセス／他アプリ上表示／バッテリー最適化除外／
     * 不明なアプリのインストール。すべて自パッケージ向け固定コマンド。
     */
    static void grantSetupPermissions(Context c, Callback cb) {
        String pkg = "jp.flipmusicjp.app";
        String cmd = "cmd notification allow_listener "
                + pkg + "/.MediaListener; "
                + "appops set " + pkg + " SYSTEM_ALERT_WINDOW allow; "
                + "appops set " + pkg + " REQUEST_INSTALL_PACKAGES allow; "
                + "dumpsys deviceidle whitelist +" + pkg;
        exec(c, cmd, result -> cb.onResult(
                "権限付与を実行しました: " + result));
    }
}
