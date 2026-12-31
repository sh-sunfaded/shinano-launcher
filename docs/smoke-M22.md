# M22 確認手順(Muse との接続)

> 画面の名前と操作は、UI の作り直し(`docs/smoke-M24.md`)で日本語に変わった。ここに書いた英語の表示は、同書の対応表と `docs/words.md` で読み替える。

## 前提

前提は `docs/smoke-M18.md` と同じ(testnotifier・通知アクセス)。`T mode` も同じ。
`mcp-server/README.md` の手順で、サーバを HTTPS で動かしておく(Cloud Run など)。

## 手順と期待結果

| # | 手順 | 期待結果 |
|---|---|---|
| 1 | 未設定のまま `Muse connection` を開く | `Off.` の説明。通信しない |
| 2 | `See what is sent` | アプリごとの件数だけ。件名・本文・送信者がない |
| 3 | `http://` の URL、または間違ったキーを入れる | 前者は保存されない。後者は `The server rejected the key` |
| 4 | 正しい URL とキーで `Connect` | `Connected. No policy yet` など。Muse の `get_reports` で集計が読める |
| 5 | Muse から `propose_policy`、端末で `Check now` | `Waiting for approval` に差分が出る。まだ通知の扱いは変わらない |
| 6 | `Approve` | 次の通知から効く。履歴の理由は `Approved Muse rule` |
| 7 | `Go back` | 前の版(なければ本人のルールだけ)に戻る。もう提案されない |
| 8 | 機内モードで `Check now` と `T stamina` | `Couldn't reach the server`。通知は通常どおり処理される |
| 9 | `Never record this app` にしたアプリの通知のあと `See what is sent` | そのアプリの名前がない |
| 10 | `Disconnect` | URL とキーが消え、以後は通信しない |
