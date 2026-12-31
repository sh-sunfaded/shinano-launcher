# M20 確認手順(集約)

> 画面の名前と操作は、UI の作り直し(`docs/smoke-M24.md`)で日本語に変わった。ここに書いた英語の表示は、同書の対応表と `docs/words.md` で読み替える。

## 前提

前提は `docs/smoke-M18.md` と同じ(testnotifier・通知アクセス)。`T mode` も同じ。

## 手順と期待結果

| # | 手順 | 期待結果 |
|---|---|---|
| 1 | `Rewrite and bundle` を選び、Reply Test のルールを `Digest` にして `T sale` | 通知が消え、ホームにも出ない。履歴に `waiting for digest` |
| 2 | `Digest times` を数分後にして `Save times` | その時刻の前後(数分のずれあり)に、音なしでまとめの通知が 1 件出る。履歴は `delivered` |
| 3 | まとめの通知を押す | 履歴が開く |
| 4 | `T sale` で待ちを作ってから `Off` にし、時刻を待つ | 待っていた分が配信される |
| 5 | ルールを `Silence` にして `T event` | 通知が消え、履歴の `Log only` で見つかる。検索でも見つかる |
| 6 | 履歴の項目 → `Open the app` | 元のアプリが開く |
| 7 | `Quiet from, until` を今を含む時刻にし、`Always rewrite` で `T stamina` | ペルソナの通知は出るが鳴らない |
| 8 | 時刻の範囲を外し、おやすみモードにして `T stamina` | 鳴らない |
| 9 | 待ちがある状態で電源を切り、配信時刻のあとに入れる | 起動後にまとめが届く |
