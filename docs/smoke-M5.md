# smoke-M5: 仕上げ(S1〜S4・N1・N2・release)

SPEC 第9節 M5 の完了条件を実機で確認する手順。`<adb>` は `~/Android/Sdk/platform-tools/adb`。

## 前提

- M4 までの smoke を通過済みで、実機が接続され、既定のホームが Shinano Launcher、通知アクセスが有効である。
- `export JAVA_HOME=~/.local/share/JetBrains/Toolbox/apps/android-studio/jbr`
- `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease` が成功する。
- **ビルドの種類を切り替えて上書きインストールしたら、既定のホームが外れていないか確認する。** 外れて「ホームアプリの選択」が出たら、Shinano Launcher →「常時」を選び直す。
  - 測定中は、`cmd role add-role-holder` や HOME インテントの `am start` で既定のホームを触らない(状態が乱れる)。

## 手順と期待結果

### 1. 時計(S2)

1. ホームボタン。 → Home の最上部に、左に日付 `M/d`(例 `11/25`)、右に 24 時間表記の時刻 `HH:mm`(例 `19:13`)が出る。通知アクセスの帯があるときは、時計がその上。
2. リストをスクロールする。 → 時計は動かず、リストがその下をスクロールする。
3. 分の境目をまたいで待つ。 → 画面の時刻が、端末の時刻に合わせて 1 分ごとに変わる(`<adb> shell 'date +%H:%M:%S'` と比べる)。
4. 時計をタップ。 → 時計アプリのアラーム画面が開く。ホームボタンで戻れる。

### 2. 頭出しガイド(S1)

1. ドロワーを開き、右端の索引を押しっぱなしにする(または上下になぞる)。
2. → 画面中央に、飛び先の頭文字が大きく出る(薄灰色の四角に黒い太字)。なぞるあいだ追従する。該当アプリのない頭文字を押したときは、飛び先の見出しの文字になる。
3. 指を離す。 → ガイドが消える。

### 3. 長押しメニュー(S3)

1. Home のお気に入り行を長押し。 → 「並べ替え / お気に入りから外す / アプリ情報 / 削除」。
2. ドロワーの行を長押し。 → 「お気に入りに追加(追加済みなら『外す』)/ アプリ情報 / 削除」。
3. 「アプリ情報」。 → そのアプリの設定画面(アプリ情報)が開く。BACK で戻る(ドロワーから開いたときは、ドロワーが開いたまま)。
4. 「削除」。 → システムの確認ダイアログが出る。**確認(OK)を押すと実際に削除される**ので、試すときは、削除してよいアプリで行うか、「キャンセル」を押す。
5. 削除した場合は、LauncherApps のコールバックで、一覧(ドロワー・お気に入り)から消える。

### 4. 件数バッジ(S4)

- M3 の手順 3 のとおり。99 を超えたら `99+`(単体テスト `NotifRulesTest.badge_capsAt99Plus`)。

### 5. 起動速度(N1)

コールドとウォームを、次のとおり測る。目安は、コールド 1.5 秒以内、ウォーム 0.3 秒以内。結果は `docs/perf.md`。

- **コールド**: `<adb> logcat -c`、`<adb> shell am force-stop dev.shinano.launcher`、5 秒待つ。システムが既定のホームとして自動で再起動する。
  `<adb> logcat -d | grep "Displayed dev.shinano.launcher/.MainActivity"` → `+XXXms`。6 回繰り返す。
- **ウォーム**: 別アプリ(例 電卓 `com.google.android.calculator/com.android.calculator2.Calculator`)を前面にして、
  `<adb> shell am start -W -n dev.shinano.launcher/.MainActivity` → `LaunchState: HOT`、`TotalTime`。
- HOME インテントの `am start`(`-a MAIN -c HOME`)は、測定値が 0 になる上に、既定のホームが外れることがあるので使わない。
- 未達なら `androidx.profileinstaller` とベースラインプロファイルを導入する(版はそのとき確認して固定する)。

### 6. メモリ(N2)

1. `<adb> shell am force-stop dev.shinano.launcher`、5 秒待つ。
2. ドロワーを開き(右端スワイプ)、BACK で閉じる。Home に戻って 3 秒待つ。
3. `<adb> shell dumpsys meminfo dev.shinano.launcher` の `TOTAL PSS` を、`docs/perf.md` に記録する。
4. M2 の値(166,326 KB、debug)から 20% を超えて増えていたら、理由を報告する(上限 199,591 KB)。

### 7. release ビルド(R8 有効)での動作確認(第10節)

署名: ルートの `keystore.properties`(Git 管理外)があればそれで署名し、なければ debug 署名になる。
`keystore.properties` の形式: `storeFile=<パス>` / `storePassword=...` / `keyAlias=...` / `keyPassword=...`。

1. `./gradlew :app:assembleRelease` → `app/build/outputs/apk/release/app-release.apk`。
2. `<adb> install -r app/build/outputs/apk/release/app-release.apk`。必要なら既定のホームを選び直す。
3. **コールド起動がクラッシュしない**: `<adb> shell am force-stop dev.shinano.launcher` のあと、`<adb> logcat -d | grep "FATAL EXCEPTION"` に何も出ない。ホームボタンで Home が出る。
4. **自分自身が一覧に出ない**: ドロワーの `S` の見出しに Shinano Launcher がない(release は HOME のみ。`<adb> shell dumpsys package dev.shinano.launcher` ではなく、APK の Manifest で Activity の intent-filter が HOME / DEFAULT のみであることでも確認できる)。
5. **お気に入りの保存(JSON)が R8 下で動く**: ドロワーから 1 件追加し、`am force-stop` で殺したあと、Home に復元されている。
6. **通知リスナーが R8 下で動く**: 通知アクセスが有効なら、通知が展開され、件数バッジが出る(`<adb> logcat -d -s NotifBridge | tail -1` に `enabled=true`)。
7. **返信が R8 下で動く**: `tools/testnotifier` で、M4 の手順 1・2 を行う(相手アプリに届く・失敗時に入力文字が残る)。
8. 時計・頭出しガイド・アプリ情報も、release で同じように動く。
9. 署名の経路: 作業用コピーに使い捨ての鍵と `keystore.properties` を置いて `assembleRelease` し、
   `bash ~/Android/Sdk/build-tools/36.0.0/apksigner verify --print-certs <apk>` の署名者が、その鍵の CN になる(なければ `Android Debug`)。(NixOS では `apksigner` が `/bin/bash` を探すので、`bash` 経由で実行する。)

### 8. debug ビルドでの動作確認

- debug でも、1〜6 が動く(debug は LAUNCHER を持つので、アプリ一覧からも開ける)。

### 9. 単体テスト

- `./gradlew :app:testDebugUnitTest` → 57 件が全件成功(`AppGroupingTest` 8、`FavoritesOpsTest` 8、`NotifRulesTest` 25、`ReplyTargetTest` 9、`ClockFormatTest` 7)。

## 実施記録(2026-11-25、motorola edge 40 neo / Android 15)

| 項目 | 結果 |
| --- | --- |
| 1 時計: 最上部に `11/25` と `18:48`、分の境目で更新(`18:48` → `18:49`)、タップで時計アプリが開く | ○(debug) |
| 1-2 リストをスクロールしても時計が動かない | 未(固定の配置は、時計がリストの外にあることで担保) |
| 2 頭出しガイド: 押している間は `K` が中央に出て、離すと消える | ○(debug・release) |
| 3 メニュー: お気に入り行 4 項目、ドロワー行 3 項目 | ○(debug)。release はドロワー行を確認 |
| 3 アプリ情報: 設定のアプリ詳細が開く・BACK で戻る | ○(debug・release) |
| 3 削除: システムの確認ダイアログが出る(Maps で確認し、**キャンセル**。削除はしていない) | ○(debug) |
| 3 削除を確認して、実際に一覧から消える | 未(削除してよいアプリで、本人が確認) |
| 4 件数バッジ | ○(M3 のとおり。`99+` は単体テスト) |
| 5 N1: debug コールド 338〜386ms、ウォーム 32〜47ms | ○(目安を大きく下回る) |
| 5 N1: release コールド 142〜182ms、ウォーム 29〜47ms | ○(目安を大きく下回る。profileinstaller は不要) |
| 6 N2: debug 197,380 KB(M2 比 +18.7%)、release 168,700 KB | ○(20% 以内) |
| 7-3 release のコールド起動 | ○(修正後)。**修正前は `IllegalAccessError` でクラッシュしていた**(`packageScope` を外して解消) |
| 7-4 release で自分自身が一覧に出ない | ○(`S` の見出しになし。Manifest の Activity は HOME / DEFAULT のみ) |
| 7-5 release でお気に入りの保存が動く(Camera を追加 → `force-stop` → 復元) | ○ |
| 7-6 release で通知リスナーが動く(`enabled=true`、本文 20 件を取り込み) | ○ |
| 7-7 release で返信が届き、失敗時に入力文字が残る(`tools/testnotifier`) | ○ |
| 7-9 署名の経路(`keystore.properties` あり: `CN=signtest`、なし: `Android Debug`) | ○ |
| 8 debug の動作 | ○ |
| 9 単体テスト 57 件 | ○ 全件成功 |
| 実機での指による操作(右端スワイプ・予測型バックの押しっぱなしなど、M2 から持ち越し) | 未(本人の確認) |
