# Shinano Launcher

Android 用ホームアプリ(ランチャー)。仕様の正本は `docs/SPEC.md`(v0.3)・`docs/SPEC-v0.2.md`(食い違えば v0.2 が優先)・`docs/SPEC-M16.md`(M16 の追加分。食い違えば M16 が優先)・`docs/SPEC-M18.md`(M18〜M23 の通知の編集長。食い違えば M18 が優先)・`docs/SPEC-M26.md`(M26 のメモ。食い違えば M26 が優先)・`docs/SPEC-M27.md`(M27 のキャラクターの表情と一言。食い違えば M27 が優先)・`docs/SPEC-mini-saki.md`(ミニ咲季統合 ENG-12〜ENG-17)。作業の前に必ず全文を読むこと。

## 進め方

- マイルストーン M0〜M23・M26・M27 を **1つずつ** 実装する。完了条件(SPEC 第9節(M6〜M15 は SPEC-v0.2 第8節、M16 は SPEC-M16 第6節、M18〜M21 は SPEC-M18 第5節、M22・M23 は第9節、M26 は SPEC-M26 第5節、M27 は SPEC-M27 第4節))を満たしたら、下の報告形式で本人に報告し、検収を得てから次へ進む。検収前に次のマイルストーンへ進まない。
- SPEC に未決事項はない。第11節の決定は確定済みなので質問しない。
- SPEC に書かれていない判断で、見た目や操作が変わるものは、最良と判断して進めてよい。`docs/decisions.md` に1行(何を・なぜ)追記し、報告に含める。
- SPEC と食い違う実装をしたくなったら、実装せずに報告して指示を待つ。
- 各マイルストーン完了時に `docs/smoke-M{n}.md`(前提・手順・期待結果)を書く。M2 と M5 では `docs/perf.md` に PSS を記録する。

## 技術の固定事項(詳細は SPEC 第2節)

- Kotlin + Jetpack Compose のみ。XML レイアウト禁止、material3 禁止、Navigation 禁止、DI フレームワーク禁止。
- バージョンは `gradle/libs.versions.toml` に固定。動的バージョン禁止。SPEC 第2節にない依存を足すときは、足す前に報告する。
- アプリ列挙・起動は `LauncherApps` のみ。`PackageManager` の直接走査は使わない。
- 要求する権限は通知アクセスと `REQUEST_DELETE_PACKAGES` のみ。M19 からは `POST_NOTIFICATIONS`、M22 からは `INTERNET` も(SPEC-M18 第6節・第9節。通信先は本人が設定した API サーバだけ)。位置情報系は追加しない。
- applicationId は `dev.shinano.launcher`、表示名は `Shinano Launcher`。
- 純粋ロジックは JVM 単体テストを書く(SPEC N7)。全件通してから報告する。

## 作業ルール

- 破壊的操作(`rm`、上書き、`git reset --hard`、`git clean` など)は、他のコマンドと同じブロックに混ぜない。単独で実行し、実行前に何を消すかを示して本人の承認を得る。
- コミットは、検収を通過したあとに本人が指示したときだけ行う。
- 返答と `docs/` の文書は日本語。コードの識別子とコミットメッセージは英語。

## 報告形式(マイルストーン完了時)

1. 実装した内容(要件 ID で列挙)
2. 完了条件の確認結果(条件ごとに ○/×。実機で確認したもの・できていないものを分ける)
3. `docs/decisions.md` に追記した判断
4. 検収で本人にやってほしい操作(`docs/smoke-M{n}.md` の参照でよい)
