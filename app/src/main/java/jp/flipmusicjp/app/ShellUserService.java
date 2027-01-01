package jp.flipmusicjp.app;

import android.content.Context;
import android.media.audiofx.Visualizer;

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

    private Visualizer visualizer;

    /**
     * シェルuid（com.android.shellはRECORD_AUDIO／CAPTURE_AUDIO_OUTPUT／
     * RECORD_BACKGROUND_AUDIOを保持）のプロセスで全体出力ミックスの
     * Visualizerを動かす。アプリ自体にマイク権限は要らない。
     * 録音・保存はせず、FFTバイト列だけをコールバックで返す。
     */
    @Override public synchronized String startVisualizer(
            final IVizCallback callback) {
        stopVisualizerLocked();
        Visualizer v = null;
        try {
            int[] range = Visualizer.getCaptureSizeRange();
            int size = Math.min(1024, range[1]);
            v = new Visualizer(0);
            if (v.setCaptureSize(size) != Visualizer.SUCCESS) {
                throw new IllegalStateException("capture size");
            }
            v.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED);
            int rate = Math.min(Visualizer.getMaxCaptureRate(), 20000);
            int rc = v.setDataCaptureListener(
                    new Visualizer.OnDataCaptureListener() {
                @Override public void onWaveFormDataCapture(Visualizer vis,
                        byte[] waveform, int samplingRate) {}
                @Override public void onFftDataCapture(Visualizer vis,
                        byte[] fft, int samplingRate) {
                    if (fft == null) return;
                    try {
                        callback.onFft(fft.clone());
                    } catch (Exception ignored) {}
                }
            }, rate, false, true);
            if (rc != Visualizer.SUCCESS
                    || v.setEnabled(true) != Visualizer.SUCCESS) {
                throw new IllegalStateException("enable");
            }
            visualizer = v;
            return "ok";
        } catch (Exception e) {
            if (v != null) {
                try { v.release(); } catch (Exception ignored) {}
            }
            String msg = e.getClass().getSimpleName()
                    + (e.getMessage() != null ? ": " + e.getMessage() : "");
            try { callback.onError(msg); } catch (Exception ignored) {}
            return "error: " + msg;
        }
    }

    @Override public synchronized void stopVisualizer() {
        stopVisualizerLocked();
    }

    private void stopVisualizerLocked() {
        if (visualizer != null) {
            try { visualizer.setEnabled(false); } catch (Exception ignored) {}
            try { visualizer.release(); } catch (Exception ignored) {}
            visualizer = null;
        }
    }

    @Override public void destroy() {
        stopVisualizer();
        System.exit(0);
    }
}
