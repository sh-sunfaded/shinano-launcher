# 性能・メモリ記録(N1 / N2)

`adb shell dumpsys meminfo dev.shinano.launcher` の TOTAL PSS を、M2 完了時と M5 に記録する。
M5 の値が M2 より 20% を超えて増えていたら、理由を報告する(SPEC N2)。

測定条件は M2 と M5 で揃える: 同じ端末、同じ build type、「ドロワーを一度開いて BACK で閉じ、Home に戻って 3 秒後」の状態。

| 時点 | build | TOTAL PSS (KB) | Java Heap | Native Heap | Code | Graphics | 備考 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| M2 完了時 (2026-11-25) | debug | 166,326 | 11,800 | 27,676 | 29,792 | 75,600 | motorola edge 40 neo / Android 15。アプリ 95 件、お気に入り 2 件 |
| M5 | (未計測) | | | | | | |

## 注記

- M2 の値は **debug ビルド**(R8・最適化なし)。M5 で release ビルドと比べる場合は、M2 の release 値も同条件で取り直す。
- 内訳では Graphics(EGL/GL mtrack 計 約 75 MB)が最大。Compose の描画バッファ由来で、アプリ側のデータ保持ではない。
- N1(起動速度)の実機計測は M5。
