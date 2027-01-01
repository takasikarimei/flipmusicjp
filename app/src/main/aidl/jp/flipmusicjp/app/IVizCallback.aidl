package jp.flipmusicjp.app;

// Shizuku UserService（シェル権限プロセス）からFFTデータを受け取る。
// 録音・保存はせず、表示用の周波数データだけを渡す。
interface IVizCallback {
    void onFft(in byte[] fft);
    void onError(String message);
}
