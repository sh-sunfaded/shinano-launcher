# testnotifier(M4 の確認用・アプリ本体とは独立)

Shinano Launcher のインライン返信(M4)を、**実在の会話に何も送らずに**確認するためのテスト用アプリ。
返信付きの通知を出し、返信を受け取ってログに出す。アプリ本体のビルド(`settings.gradle.kts`)には含まれない。

- applicationId: `dev.shinano.testnotifier`、表示名: `Reply Test`
- ビルド(リポジトリのルートで。ANDROID_HOME か `tools/testnotifier/local.properties` に SDK の場所が必要):
  `./gradlew -p tools/testnotifier :app:assembleDebug`
- インストールと通知権限: `adb install -r tools/testnotifier/app/build/outputs/apk/debug/app-debug.apk` と
  `adb shell pm grant dev.shinano.testnotifier android.permission.POST_NOTIFICATIONS`
- 通知を出す(`am start` の extra `mode`):
  - `ok`: 返信が `ReplyReceiver` に届く通知。`adb logcat -s ReplyTest` に `RECEIVED mode=ok text=[...]` が出る。
  - `fail`: PendingIntent を取り消し済みにした通知。返信は `CanceledException` で送れない(失敗時の確認)。
  - `long`: 長い本文の通知(3 行の省略記号の確認)。
  - M11 用: `multi`(返信なしの通知 3 件・ボタン 2 つ)、`conv`(会話形式 2 件。`Reply` と `Mute chat`)、`conv1`(会話形式 1 件)、`group`(子 2 件+要約)、`clear`(このアプリの通知をすべて取り消す)。
  - M18 用: `stamina` `event` `sale`(ゲーム・セール風)、`otp`(認証コード風)、`progress`(進捗)、`burst`(同じ内容を 10 回更新)。
  - 例: `adb shell am start -n dev.shinano.testnotifier/.MainActivity --es mode ok`
- 確認が終わったらアンインストールする: `adb uninstall dev.shinano.testnotifier`
