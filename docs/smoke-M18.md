# M18 確認手順(通知の編集長・確認だけ)

> 画面の名前と操作は、UI の作り直し(`docs/smoke-M24.md`)で日本語に変わった。ここに書いた英語の表示は、同書の対応表と `docs/words.md` で読み替える。

## 前提

- Android 10 以上の端末。`main` 以外のビルドは、このブランチから `./gradlew assembleDebug`。
- Shinano Launcher の通知アクセスを許可する。
- `tools/testnotifier` を入れる(`tools/testnotifier/README.md`)。以下の `T mode` は
  `adb shell am start -n dev.shinano.testnotifier/.MainActivity --es mode <mode>`。

## 手順と期待結果

| # | 手順 | 期待結果 |
|---|---|---|
| 1 | `Shinano settings` → `Productivity` → `Notification Editor` を開く | モードは `Off`。判定は 0 件 |
| 2 | `Off` のまま `T stamina` | 通知はいつもどおり出る。一覧は 0 件のまま |
| 3 | `Watch only` を選び、`T stamina` `T event` `T sale` | 通知はいつもどおり出る。一覧に 3 件。`could be:` は Rewrite / Rewrite / Digest |
| 4 | `T otp` | 通知は出る。一覧は `Code, money or security message` で、件名・本文は `(content not recorded)` |
| 5 | `T progress` を 2 回、`T burst` | 進捗は 1 件だけ。burst は 1 件だけ |
| 6 | `T conv` | `Conversation`。相手の名前だけで、本文は出ない |
| 7 | `T group` | 子の 2 件だけが記録される(要約は記録しない) |
| 8 | 通知欄を見る | 3〜7 の通知が、消えたり変わったりしていない |
| 9 | 一覧の項目をタップ → `Wrong decision` | `marked wrong` が付く。もう一度で外れる |
| 10 | 項目をタップ → `Never record this app` | そのアプリの控えが消え、以後は記録されない。上の一覧をタップすると解除できる |
| 11 | `Delete all records` → `Delete` | 0 件になる |
| 12 | 端末を再起動して `T stamina` | モードは `Watch only` のままで、記録される |

## 1 週間の確認(完了条件)

`Watch only` のまま 1 週間使い、次を見る。判定がおかしいものには `Wrong decision` を付ける。

- 認証コード・金融の通知が、本文つきで残っていないか(残っていたら、そのアプリ名と言い回しを教えてほしい)。
- `could be: Rewrite` と `Digest` の当たり具合。M19 で最初に言い換えるアプリを選ぶ。
