package jp.flipmusicjp.app;

import android.content.Context;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * Shizuku UserService 本体。シェル権限のプロセスで動く。
 * コマンドは呼び出し側（ShizukuHelper）が固定文字列で組み立てる。
 */
public class ShellUserService extends IShellService.Stub {
    public ShellUserService() {}

    public ShellUserService(Context context) {}

    @Override public String exec(String command) {
        StringBuilder out = new StringBuilder();
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"sh", "-c", command});
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = r.readLine()) != null) out.append(line).append('\n');
            }
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(p.getErrorStream()))) {
                String line;
                while ((line = r.readLine()) != null) out.append(line).append('\n');
            }
            int code = p.waitFor();
            out.append("[exit ").append(code).append(']');
        } catch (Exception e) {
            out.append("error: ").append(e.getMessage());
        }
        return out.toString().trim();
    }

    @Override public void destroy() {
        System.exit(0);
    }
}
