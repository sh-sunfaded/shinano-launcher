# M19 確認手順(言い換え)

> 画面の名前と操作は、UI の作り直し(`docs/smoke-M24.md`)で日本語に変わった。ここに書いた英語の表示は、同書の対応表と `docs/words.md` で読み替える。

## 前提

前提は `docs/smoke-M18.md` と同じ(testnotifier・通知アクセス)。`T mode` も同じ。

## 手順と期待結果

| # | 手順 | 期待結果 |
|---|---|---|
| 1 | `Notification Editor` で `Rewrite` を選ぶ | Android 13 以上では通知の許可を聞かれる。許可する |
| 2 | ルールなしで `T stamina` | 元の通知のまま |
| 3 | `Rules` → `Add an app` → Reply Test → `Always rewrite`、`T stamina` | 元の通知が消え、Shinano の通知が出る(副題に `Reply Test`、展開すると原文) |
| 4 | Reply Test をお気に入りに入れてホームを見る | Reply Test の行にペルソナの文が出る。右スワイプのカードには原文も出る |
| 5 | 通知を押す(通知欄と、ホームのカードの両方で) | Reply Test が開き、通知が消える |
| 6 | `T multi` で出た通知のボタンを押す | 元アプリのボタンと同じに動く |
| 7 | `T conv1` の相手に、履歴の長押しで `Always rewrite` → `This sender`。もう一度 `T conv1` を出し、ホームのカードから返信 | `adb logcat -s ReplyTest` に `RECEIVED` が出る |
| 8 | `T otp`、`T progress` | 元の通知のまま(ルールがあっても変わらない) |
| 9 | Shinano の通知を端末の設定で切り、`T stamina` | 元の通知が残る。`Persona: normal` のチャンネルだけを切っても同じ(どちらも後で戻す) |
| 10 | `T stamina` のあと、Shinano を強制終了してホームに戻る | ペルソナの通知が残っている |
| 11 | `T stamina` のあと、端末を再起動 | ペルソナの通知が音なしで出直す。押すと Reply Test が開く |
| 12 | `adb logcat -s NotifEditor` を見ながら `T stamina` | `mirror: shown=true elapsed=` が 300ms 以下 |
| 13 | `Persona` で画像・名前・一言を変えて `T stamina` | 新しい内容で出る |
| 14 | 履歴の項目 → `Original notification settings` で元のチャンネルを無音にして `T stamina` | 鳴るのはペルソナの通知だけ |
