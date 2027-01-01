package jp.flipmusicjp.app;

// Shizuku UserService（シェル権限プロセス）との通信用。
// 実行できるのはアプリ側で組み立てた固定コマンドのみ。
interface IShellService {
    String exec(String command) = 1;
    void destroy() = 16777114;
}
