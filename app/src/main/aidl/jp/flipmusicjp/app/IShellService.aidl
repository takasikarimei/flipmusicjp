package jp.flipmusicjp.app;

import jp.flipmusicjp.app.IVizCallback;

// Shizuku UserService（シェル権限プロセス）との通信用。
// 実行できるのはアプリ側で組み立てた固定コマンドのみ。
interface IShellService {
    String exec(String command) = 1;
    // シェル権限プロセス側でVisualizer(0)を動かしFFTを返す（マイク権限不要）。
    String startVisualizer(IVizCallback callback) = 2;
    void stopVisualizer() = 3;
    void destroy() = 16777114;
}
