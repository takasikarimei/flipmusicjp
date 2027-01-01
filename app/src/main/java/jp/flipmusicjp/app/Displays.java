package jp.flipmusicjp.app;

import android.content.Context;
import android.graphics.Point;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.view.Display;

/**
 * カバー画面（サブディスプレイ）が今アクティブかの判定。
 *
 * v5.2.7は「カバー画面ON かつ メイン画面OFF」を条件にしていたが、
 * 実機（Galaxy Z Flip6）では閉じていてもアイランドが出てしまった。
 * メイン画面がON扱いのまま残る／カバー画面が一覧に出ない等の
 * One UI側の事情が考えられるため、v5.2.8では複数の材料を併用し、
 * 「閉じている」と判断できる材料が1つでもあれば隠す側に倒す:
 *
 *  1. ヒンジ角度センサー（TYPE_HINGE_ANGLE）: 50度以下＝閉じている。
 *     80度以上＝開いている（他の材料より優先して表示側）。
 *  2. デフォルト以外でカバー画面らしい小さい画面（保存済み
 *     displayId一致／名前にcover等／ほぼ正方形〜横長で幅900px以下）
 *     がONなら、メイン画面の状態によらずカバー画面アクティブ。
 *  3. デフォルト画面自体が小さいほぼ正方形（カバー画面が
 *     デフォルトとして見えている場合）。
 *  4. FlipMusic自身のウィンドウが前面で小さいほぼ正方形。
 *
 * 判定材料はdiagnostics()で設定の診断表示に出し、効かない場合に
 * スクリーンショットで原因が分かるようにする。
 */
final class Displays {
    private Displays() {}

    /** ヒンジ角度（未取得はNaN）と取得時刻。 */
    private static volatile float hingeAngle = Float.NaN;
    private static volatile long hingeAtMs = 0L;
    private static volatile boolean hingeSensorPresent = false;
    private static volatile boolean hingeListening = false;

    /** FlipMusic自身のウィンドウ寸法（前面時のみ有効）。 */
    private static volatile int ownWindowW = 0;
    private static volatile int ownWindowH = 0;
    private static volatile long ownWindowAtMs = 0L;

    /** 最後の判定理由（診断表示用）。 */
    private static volatile String lastReason = "未判定";

    /** 直近のカバー判定（ヒンジ中間域でのヒステリシス用）。 */
    private static volatile boolean lastCoverVerdict = false;
    /** refreshAllを通知した直近のヒンジ帯（0閉/1中間/2開）と角度・時刻。 */
    private static volatile int lastNotifiedZone = -1;
    private static volatile float lastNotifiedAngle = Float.NaN;
    private static volatile long lastNotifiedAtMs = 0L;

    private static final SensorEventListener HINGE_LISTENER =
            new SensorEventListener() {
                @Override public void onSensorChanged(SensorEvent e) {
                    if (e.values != null && e.values.length > 0) {
                        noteHingeAngle(e.values[0]);
                    }
                }
                @Override public void onAccuracyChanged(
                        Sensor sensor, int accuracy) {}
            };

    /** ヒンジ角度センサーの購読を開始する（何度呼んでもよい）。 */
    static void ensureStarted(Context c) {
        if (hingeListening || Build.VERSION.SDK_INT < 30) return;
        try {
            SensorManager sm = (SensorManager)
                    c.getApplicationContext()
                            .getSystemService(Context.SENSOR_SERVICE);
            if (sm == null) return;
            Sensor hinge = sm.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE);
            hingeSensorPresent = hinge != null;
            if (hinge == null) return;
            hingeListening = sm.registerListener(
                    HINGE_LISTENER, hinge, SensorManager.SENSOR_DELAY_UI);
        } catch (Exception ignored) {}
    }

    /** AutoShowService側で取得したヒンジ角度も共有する。 */
    static void noteHingeAngle(float angle) {
        hingeAngle = angle;
        hingeAtMs = System.currentTimeMillis();
        // センサーイベントのたびに全更新すると、角度ノイズで
        // 表示判定が揺れてアイランドが一瞬消える／ちらつく。
        // 帯（閉/中間/開）が変わったときか、大きく動いたときだけ
        // 通知し、通知間隔にも下限を付ける。
        int zone = angle <= 50f ? 0 : (angle >= 80f ? 2 : 1);
        long now = hingeAtMs;
        boolean zoneChanged = zone != lastNotifiedZone;
        boolean moved = Float.isNaN(lastNotifiedAngle)
                || Math.abs(angle - lastNotifiedAngle) >= 4f;
        if (!zoneChanged && !moved) return;
        if (!zoneChanged && now - lastNotifiedAtMs < 250L) return;
        lastNotifiedZone = zone;
        lastNotifiedAngle = angle;
        lastNotifiedAtMs = now;
        IslandController.refreshAll();
    }

    static float hingeAngle() { return hingeAngle; }

    /** MainActivityが自分のウィンドウ寸法を記録する。 */
    static void noteOwnWindow(int w, int h) {
        if (w <= 0 || h <= 0) return;
        ownWindowW = w;
        ownWindowH = h;
        ownWindowAtMs = System.currentTimeMillis();
    }

    /**
     * 小さいほぼ正方形〜横長＝カバー画面らしい寸法か。
     * しきい値は実験的機能の手動調整（既定は従来の900px・140%）。
     */
    static boolean looksLikeCoverSize(Context c, int w, int h) {
        return w > 0 && w <= Prefs.coverDetectMaxWidthPx(c) && h > 0
                && h <= w * (Prefs.coverDetectRatioPct(c) / 100f);
    }

    static boolean isCoverActive(Context c) {
        ensureStarted(c);
        float angle = hingeAngle;
        if (!Float.isNaN(angle)) {
            if (angle <= Prefs.hingeClosedDeg(c)) {
                lastReason = "ヒンジ角度" + Math.round(angle) + "度（閉じている）";
                lastCoverVerdict = true;
                return true;
            }
            if (angle >= Prefs.hingeOpenDeg(c)) {
                lastReason = "ヒンジ角度" + Math.round(angle) + "度（開いている）";
                lastCoverVerdict = false;
                return false;
            }
            // 中間域（半開き）では直近の判定を維持する。
            // ここで画面状態の材料へ落ちると、カバー画面の
            // ON/OFF揺れで判定が反転しアイランドがちらつく。
            if (hingeSensorPresent || hingeListening) {
                lastReason = "ヒンジ角度" + Math.round(angle)
                        + "度（中間域・直近判定を維持）";
                return lastCoverVerdict;
            }
        }
        try {
            DisplayManager dm = (DisplayManager)
                    c.getSystemService(Context.DISPLAY_SERVICE);
            if (dm != null) {
                Display[] displays = dm.getDisplays();
                int savedId = Prefs.coverDisplayId(c);
                Point size = new Point();
                if (displays != null) {
                    for (Display d : displays) {
                        boolean on;
                        try { on = d.getState() == Display.STATE_ON; }
                        catch (Exception e) { continue; }
                        if (!on) continue;
                        try { d.getRealSize(size); }
                        catch (Exception e) { size.set(0, 0); }
                        if (d.getDisplayId() == Display.DEFAULT_DISPLAY) {
                            // カバー画面がデフォルトとして見えている場合
                            if (looksLikeCoverSize(c, size.x, size.y)) {
                                lastReason = "デフォルト画面が小さい"
                                        + size.x + "x" + size.y;
                                lastCoverVerdict = true;
                                return true;
                            }
                            continue;
                        }
                        if (savedId > 0 && d.getDisplayId() == savedId) {
                            lastReason = "保存済みカバー画面id=" + savedId
                                    + "がON";
                            lastCoverVerdict = true;
                            return true;
                        }
                        String name = "";
                        try { name = d.getName(); } catch (Exception ignored) {}
                        if (name != null) {
                            String n = name.toLowerCase(java.util.Locale.US);
                            if (n.contains("cover") || n.contains("sub")
                                    || n.contains("secondary")) {
                                lastReason = "カバー画面らしい名前「"
                                        + name + "」がON";
                                lastCoverVerdict = true;
                                return true;
                            }
                        }
                        if (looksLikeCoverSize(c, size.x, size.y)) {
                            lastReason = "小さい画面id=" + d.getDisplayId()
                                    + " " + size.x + "x" + size.y + "がON";
                            lastCoverVerdict = true;
                            return true;
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        // 自分が前面で小さい画面に出ている＝カバー画面
        if (MainActivity.isForeground()
                && looksLikeCoverSize(c, ownWindowW, ownWindowH)
                && System.currentTimeMillis() - ownWindowAtMs < 60_000L) {
            lastReason = "自分のウィンドウが小さい"
                    + ownWindowW + "x" + ownWindowH;
            lastCoverVerdict = true;
            return true;
        }
        lastReason = "閉じている材料なし";
        lastCoverVerdict = false;
        return false;
    }

    /** 設定ONかつカバー画面アクティブならアイランドを隠すべき。 */
    static boolean islandHiddenOnCover(Context c) {
        return Prefs.islandHideOnCover(c) && isCoverActive(c);
    }

    /** 設定の診断表示用テキスト（判定材料と最終判定）。 */
    static String diagnostics(Context c) {
        ensureStarted(c);
        boolean verdict = isCoverActive(c);
        StringBuilder sb = new StringBuilder();
        sb.append("カバー画面判定: ")
                .append(verdict ? "カバー画面（アイランド非表示）"
                        : "メイン画面（アイランド表示）")
                .append(" / 理由: ").append(lastReason);
        sb.append("\nヒンジ角度: ");
        if (Build.VERSION.SDK_INT < 30) {
            sb.append("非対応（Android 11未満）");
        } else if (!hingeSensorPresent && !hingeListening) {
            sb.append("センサーなし");
        } else if (Float.isNaN(hingeAngle)) {
            sb.append("未取得");
        } else {
            long ageSec = Math.max(0L,
                    (System.currentTimeMillis() - hingeAtMs) / 1000L);
            sb.append(Math.round(hingeAngle)).append("度（")
                    .append(ageSec).append("秒前）");
        }
        int savedId = Prefs.coverDisplayId(c);
        sb.append(" / 保存済みcoverDisplayId=")
                .append(savedId >= 0 ? String.valueOf(savedId) : "なし");
        sb.append("\n自分のウィンドウ: ");
        if (ownWindowW > 0) {
            sb.append(ownWindowW).append("x").append(ownWindowH)
                    .append(MainActivity.isForeground() ? "（前面）" : "（背面）");
        } else {
            sb.append("未記録");
        }
        try {
            DisplayManager dm = (DisplayManager)
                    c.getSystemService(Context.DISPLAY_SERVICE);
            Display[] displays = dm != null ? dm.getDisplays() : null;
            sb.append("\nディスプレイ一覧:");
            if (displays == null || displays.length == 0) {
                sb.append(" なし");
            } else {
                Point size = new Point();
                for (Display d : displays) {
                    try { d.getRealSize(size); }
                    catch (Exception e) { size.set(0, 0); }
                    String state;
                    try { state = stateName(d.getState()); }
                    catch (Exception e) { state = "?"; }
                    String name = "";
                    try { name = d.getName(); } catch (Exception ignored) {}
                    sb.append("\n  id=").append(d.getDisplayId())
                            .append(d.getDisplayId()
                                    == Display.DEFAULT_DISPLAY
                                    ? "（デフォルト）" : "")
                            .append(" ").append(size.x).append("x")
                            .append(size.y)
                            .append(" state=").append(state);
                    if (name != null && !name.isEmpty()) {
                        sb.append(" 名前=").append(name);
                    }
                }
            }
        } catch (Exception e) {
            sb.append("\nディスプレイ一覧: 取得エラー");
        }
        return sb.toString();
    }

    private static String stateName(int state) {
        switch (state) {
            case Display.STATE_OFF: return "OFF";
            case Display.STATE_ON: return "ON";
            case Display.STATE_DOZE: return "DOZE";
            case Display.STATE_DOZE_SUSPEND: return "DOZE_SUSPEND";
            case Display.STATE_ON_SUSPEND: return "ON_SUSPEND";
            default: return String.valueOf(state);
        }
    }
}
