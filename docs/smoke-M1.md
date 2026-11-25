# smoke-M1: 列挙 + 起動

SPEC 第9節 M1 の完了条件を実機で確認する手順。`<adb>` は `~/Android/Sdk/platform-tools/adb`。

## 前提

- M0 の smoke を通過済みで、実機が接続され(`adb devices`)、既定のホームが Shinano Launcher である。
- `export JAVA_HOME=~/.local/share/JetBrains/Toolbox/apps/android-studio/jbr`
- 単体テスト: `./gradlew :app:testDebugUnitTest` が全件成功。
- M1 の Home は検証用に全アプリを 1 本の縦リストで出す(お気に入り・ドロワーは M2)。

## 手順と期待結果

### 1. ビルドと単体テスト

1. `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease` → `BUILD SUCCESSFUL`、テストは全件成功(`app/build/test-results/`)。
2. `<adb> install -r app/build/outputs/apk/debug/app-debug.apk` → `Success`。

### 2. 起動可能アプリが全件列挙される

1. `<adb> logcat -c` → `<adb> shell am force-stop dev.shinano.launcher` → ホームキー。
2. `<adb> logcat -d -s AppRepository` → `enumerated N apps`。
3. OS 側の件数と比べる: `<adb> shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | grep -E '^\s+[A-Za-z0-9_.]+/' | sed 's#/.*##;s/^ *//' | sort -u | wc -l` → **N と一致**。
4. 画面に、アイコン+ラベルの行がアルファベット順(大文字小文字を無視)で縦に並ぶ。下までスクロールでき、日本語など A〜Z 以外のラベルは末尾にまとまる。

### 3. タップで起動する(F6)

1. リストの任意の行(例: Calculator)をタップ。 → そのアプリが起動する。
2. ホームキー。 → 空でないリストの画面(Shinano Launcher)に戻る。
3. 数アプリ(Chrome、Camera など)で繰り返す。
4. `<adb> logcat -d | grep -E "FATAL EXCEPTION|launch failed"` → 何も出ない。

### 4. インストール/削除がコールバックで反映される(F7)

1. Home を前面にしたまま、端末のどこかで任意のアプリをインストールする(Play Store など。Home に戻らず、`<adb> logcat -s AppRepository` を流しておく)。
   → ログに `enumerated N+1 apps` が出る。Home に戻ると新しい行がアルファベット順の位置にある。
2. そのアプリをアンインストールする(`<adb> shell pm uninstall <package>` または 長押し→アンインストール)。
   → `enumerated N apps` が出て、Home の行が消える。Home を再起動していない状態で反映される。
3. クラッシュしない。

### 5. 起動失敗の扱い(F6)

- 自動確認はしない(実機で再現が難しいため、コードで担保: 例外を `Log.w` で記録し、起動せず再列挙する)。`AppRepository.launch` を参照。

### 6. 権限・要件

- `<adb> shell dumpsys package dev.shinano.launcher | grep -A4 "requested permissions"` → `REQUEST_DELETE_PACKAGES` のみ(M0 と同じ)。
- `PackageManager` の直接走査を使っていない: `grep -rn "getInstalledPackages\|getInstalledApplications\|queryIntentActivities" app/src/main` → 何も出ない。

## 実施記録(2026-11-25、motorola edge 40 neo / Android 15)

| 項目 | 結果 |
| --- | --- |
| 1 単体テスト 8 件 / debug・release ビルド | ○ |
| 2 列挙数 95 件 = OS 側 95 件、アイコン+ラベル表示 | ○ |
| 3 タップ起動(Calculator。adb のタップ)・ホームキーで復帰 | ○ |
| 4 インストール: Play Store から追加 → `enumerated 96 apps`(Home 再起動なし、PID 不変)、`#` グループに行が追加 | ○ |
| 4 削除: アンインストール → `enumerated 95 apps`(削除開始の約 13 秒後)、行が消えた。クラッシュなし | ○ |
| 6 権限・PackageManager 非使用 | ○(後者は grep で確認) |

注記: 重複したコールバック(追加時・削除時とも `enumerated` が 2 回出る)は、`onPackageAdded` と `onPackagesAvailable` 等が続けて来るため。再列挙は冪等で、結果に影響しない。削除のコールバックは Play Store の処理完了後に来るため、押してから反映まで十数秒かかることがある。
