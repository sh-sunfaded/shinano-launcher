# smoke-M4: インライン返信

SPEC 第9節 M4 の完了条件(RemoteInput つき通知に返信が送れ、実アプリ側に届く。失敗時に入力文字が残る)を実機で確認する手順。
`<adb>` は `~/Android/Sdk/platform-tools/adb`。

## 前提

- M3 までの smoke を通過済みで、実機が接続され、既定のホームが Shinano Launcher、通知アクセスが有効である。
- `./gradlew :app:testDebugUnitTest :app:assembleDebug` が成功し、debug APK をインストール済み。
- **テスト用アプリ**(実在の会話に送らずに確認するため)を使う。詳細は `tools/testnotifier/README.md`:
  1. `./gradlew -p tools/testnotifier :app:assembleDebug`
  2. `<adb> install -r tools/testnotifier/app/build/outputs/apk/debug/app-debug.apk`
  3. `<adb> shell pm grant dev.shinano.testnotifier android.permission.POST_NOTIFICATIONS`
- 通知の本文が画面に出るので、人目のある場所では行わない(テスト用の通知は固定文言)。

## 手順と期待結果

### 1. 返信が送れて、相手アプリに届く(F9・6.3)

1. `<adb> logcat -c`、`<adb> shell am start -n dev.shinano.testnotifier/.MainActivity --es mode ok`。 → テスト通知が出る。
2. ホームボタンで Home に戻り、ドロワーの長押し →「お気に入りに追加」で「Reply Test」を追加する。
3. 「Reply Test」の行の ▶ をタップ。 → 通知が展開され、その直下に**入力欄(「返信」)と「送信」ボタン**が出る。入力が空のあいだ「送信」は薄い。
4. 入力欄をタップして文字(例 `hello`)を入れる。 → キーボードが出るが、**入力欄はキーボードに隠れない**。「送信」が濃くなる。キーボードの Enter は「送信」アイコン。
5. 「送信」をタップ。
   - → 入力欄が閉じ、カードが**薄く**なり、「送信済み」と出る。キーボードは閉じる。通知自体は消えない(行の件数も変わらない)。
   - → `<adb> logcat -d -s ReplyTest` に `RECEIVED mode=ok text=[hello] source=0` が出る(**相手アプリに届いた**)。

### 2. 失敗したときに入力文字が残る(6.3 の 5)

1. `<adb> shell am start -n dev.shinano.testnotifier/.MainActivity --es mode fail`。 → 取り消し済みの PendingIntent を持つ通知が出る。
2. 新しい通知(`Hello (fail)`)の入力欄に `keepme` と入れて「送信」。
   - → 入力欄に **`keepme` が残る**。「**送れませんでした**」が出る。
   - → `<adb> logcat -d -s NotifBridge | grep "reply failed"` に `pending intent canceled` が出る。`ReplyTest` には何も出ない。
3. 入力欄に 1 文字足す。 → 「送れませんでした」が消える(文字は残る)。
4. キーボードの Enter(送信)でも送れる。失敗すれば 2 と同じ表示に戻り、文字は残る。
5. 先に送った `ok` のカードは「送信済み」のまま。

### 3. 長い本文(F8。M3 の持ち越し)

1. `<adb> shell am start -n dev.shinano.testnotifier/.MainActivity --es mode long`。
2. → カードの本文が**最大 3 行**で、3 行目の末尾が省略記号になる(全文は出ない)。

### 4. 後始末

- お気に入りから「Reply Test」を外し(長押し →「お気に入りから外す」)、`<adb> uninstall dev.shinano.testnotifier`。

### 5. 実アプリでの確認(任意・本人)

- メッセージ系アプリ(LINE、Discord、SMS など)で、**自分宛て・テスト用の会話**に通知が来たとき、その通知をお気に入り行から展開して返信し、相手アプリ側の会話に返信が載ることを確認する。実在の相手に送らないよう注意する。

### 6. 単体テスト

- `./gradlew :app:testDebugUnitTest` → 50 件が全件成功。M4 の追加分 `ReplyTargetTest`(9 件)は、返信 Action の選択(REPLY 優先、自由入力なしは除外、なければ null)と、送信済み状態が通知の更新で解除されることを検証する。

## 実施記録(2026-11-25、motorola edge 40 neo / Android 15)

テスト用アプリ(`dev.shinano.testnotifier`)で確認した。実在の会話には何も送っていない。

| 項目 | 結果 |
| --- | --- |
| 1-3 入力欄と送信ボタンが展開直下に出る(空のあいだ送信は薄い) | ○ |
| 1-4 入力欄がキーボードに隠れない・Enter が送信アクション | ○ |
| 1-5 送信できて、相手アプリに届く(`RECEIVED mode=ok text=[hello] source=0`) | ○ |
| 1-5 送信後: 入力欄が閉じる・カードが薄く「送信済み」・通知は消えない・キーボードが閉じる | ○ |
| 2 失敗: 入力文字が残る・「送れませんでした」・`reply failed: pending intent canceled` | ○ |
| 2-3 編集すると失敗表示が消える | ○ |
| 2-4 Enter(送信)でも送れる(失敗時は同じ表示) | ○ |
| 3 長い本文が 3 行で省略記号 | ○ |
| Home で BACK: キーボードだけ閉じ、Home は終了しない | ○ |
| 5 実アプリ(メッセージ系)での返信が相手アプリ側の会話に載る | 未(本人の確認) |
| 並べ替え中に送信をタップして中断 | 未 |
| 6 単体テスト 50 件 | ○ 全件成功。debug・release ビルドも成功 |
