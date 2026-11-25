# smoke-M0: プロジェクト骨格 + HOME 宣言

SPEC 第9節 M0 の完了条件を実機で確認する手順。`<adb>` は `~/Android/Sdk/platform-tools/adb`。

## 前提

- 実機(Android 10 以上)が USB デバッグで接続され、`adb devices` に表示される。
- JDK は Android Studio 同梱 JBR を使う: `export JAVA_HOME=~/.local/share/JetBrains/Toolbox/apps/android-studio/jbr`
- ビルドが通っていること(`./gradlew :app:assembleDebug`)。2026-11-25 に compileSdk 37.1 で通過確認済み。
- 通知アクセスや他アプリは M0 では使わない。

## 手順と期待結果

### 1. ビルドとインストール

1. `./gradlew :app:assembleDebug` を実行する。 → `BUILD SUCCESSFUL`。
2. `<adb> install -r app/build/outputs/apk/debug/app-debug.apk` → `Success`。
3. `libs.versions.toml` を目視し、SPEC 第2.2節の版と一致している(`+`・`latest` がない)。

### 2. 識別子

1. `<adb> shell pm list packages dev.shinano.launcher` → `package:dev.shinano.launcher`
2. `<adb> shell dumpsys package dev.shinano.launcher | grep -E "targetSdk|minSdk|versionName"` → `minSdk=29` `targetSdk=36`。
3. アプリ一覧(debug のみ LAUNCHER を持つ)に **Shinano Launcher** が表示される。

### 3. HOME として選べる(F1)

1. `<adb> shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME` を実行する。 → 候補に `dev.shinano.launcher/.MainActivity` が含まれる。
2. 既定のホームがすでにある端末では、ホームボタンを押しても選択画面は出ない。次で切り替える: `<adb> shell am start -a android.settings.HOME_SETTINGS`(または 設定 →「アプリ」→「標準のアプリ」→「ホームアプリ」)で **Shinano Launcher** を選ぶ。(既定が未設定の端末では、ホームボタンで「ホームアプリの選択」に Shinano Launcher が出る。)
3. `<adb> shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1` → `dev.shinano.launcher/.MainActivity`。ホームボタンを押すと **白一色の空の縦画面**が出る。クラッシュしない。
4. 別アプリを開いてホームボタンを押す。 → 同じ空の画面に戻る(`singleTask`)。
5. 空の画面で BACK を押す。 → アプリが終了せずホームに留まる。

### 4. LauncherApp で AppContainer が初期化される

1. `<adb> logcat -c`
2. `<adb> shell am force-stop dev.shinano.launcher`
3. ホームボタンを押して起動する(または `<adb> shell am start -n dev.shinano.launcher/.MainActivity`)。
4. `<adb> logcat -d -s AppContainer` → `I AppContainer: initialized` が **1 回だけ**出る。
5. `<adb> logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime"` → 何も出ない。

### 5. 権限

- `<adb> shell dumpsys package dev.shinano.launcher | grep -A12 "requested permissions"` → `REQUEST_DELETE_PACKAGES` のみ。位置情報・ネットワーク系がない。

### 6. 後始末(任意)

- 既定ホームを戻す: 端末の設定 →「アプリ」→「標準のアプリ」→「ホームアプリ」で元のランチャーを選ぶ。

## 確認状況

| 項目 | 状況 |
| --- | --- |
| 1. ビルド | ○ `assembleDebug` 成功(compileSdk 37.1 / targetSdk 36) |
| 2〜5 | 下記「実施記録」 |

## 実施記録(2026-11-25、motorola edge 40 neo / Android 15)

| 項目 | 結果 |
| --- | --- |
| 1 ビルド・インストール | ○ |
| 2 識別子(minSdk 29 / targetSdk 36) | ○ |
| 3 HOME 候補に出る・選ぶと白画面(本人が設定で選択し、白画面を確認) | ○ |
| 3-4 別アプリ(設定)からホームキーで戻る(adb の KEYCODE_HOME) | ○ |
| 3-5 BACK でアプリが終了しない(adb の KEYCODE_BACK) | ○ |
| 4 `AppContainer: initialized` | ○ 起動直後に 1 回確認。クラッシュなし |
| 5 権限が `REQUEST_DELETE_PACKAGES` のみ | ○ |
