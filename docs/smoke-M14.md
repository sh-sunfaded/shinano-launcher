# smoke-M14: メディアプレイヤーとバックアップ(MD1、BK1)

`docs/SPEC-v0.2.md` 第8節 M14 の完了条件を実機で確認する手順と、N8(互換検収)の結果。`<adb>` は `~/Android/Sdk/platform-tools/adb`。

## 前提

- `export JAVA_HOME=~/.local/share/JetBrains/Toolbox/apps/android-studio/jbr`
- `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease` が成功する(単体テスト **211 件**。M14 で `BackupCodec`・`BackupOps`(作成・絞り込み・ウィジェットの扱い)と `MediaRules`(出す条件)を足した)。
- マニフェストは変えていない(権限の追加なし)。メディアは、通知アクセスが許可されているときだけ使える。
- **テスト用アプリ**(再生中のセッションを作る)。`tools/testnotifier/README.md`: `ANDROID_HOME=~/Android/Sdk ./gradlew -p tools/testnotifier :app:assembleDebug` → `<adb> install -r …` のあと、
  - `<adb> shell am start -n dev.shinano.testnotifier/.MainActivity --es mode media`(再生中のセッション。曲名 `Test Song Title`、アーティスト `Test Artist`)
  - `--es mode mediapause`(一時停止)、`--es mode mediaoff`(セッションを解放)
  - ボタンを押した結果は `<adb> logcat -s ReplyTest` に `RECEIVED media play / pause / next / previous` と出る。
- 本物の音楽アプリ(Apple Music など)でも、再生すれば同じように出るはず(**本物のアプリでは確認していない**)。

## 手順と期待結果

### 1. メディアプレイヤー(MD1)

1. 設定 → `Productivity` → `Media Player` を ON。再生中のセッションを作る(上の `mode media`)。 → ホームの**時計ブロックの直下**に、プレイヤーが出る(幅 334 × 高さ 106.4 dp)。左にアルバム画像(なければ暗い半透明の四角)、右に曲名・アーティスト、その下に 3 つのボタン(前へ・一時停止・次へ)。直下にお気に入りの 1 行目。
2. ボタン: **前へ**・**一時停止**(押すと再生の図に変わる。もう一度押すと再生)・**次へ**。 → それぞれ、相手アプリに届く(`logcat` で確認)。
3. 一時停止にして**約 5 分たつ**と、プレイヤーが消える(イベントなしで自動的に)。5 分以内は出たまま。一時停止から再生に戻すとすぐ出る。
4. `mode mediaoff`(セッションの終了)や、`Media Player` を OFF にする。 → すぐ消える。
5. 通知アクセスが許可されていないときは、設定が ON でも出ない(許可すると出る)。

### 2. バックアップ(BK1)

1. 設定 → `Advanced` → `Backup & Restore`。 → シート(説明、`Create backup`、`Restore backup`)。
2. `Create backup`。 → システムのファイル保存の画面(名前 `shinano-backup-<日付>.json`)。`SAVE`。 → シートに `Backup saved`。ファイルは 1 つの JSON(整形つき。`version`・`app`・`favorites`・`hidden`・`popups`・`settings`・`usage`)。ウィジェット ID・壁紙・ショートカットは入らない。
3. 設定を変える(例: `Show Battery Percentage` を ON、アイコン形状を `Dots`)。`Restore backup` → 保存したファイルを選ぶ。 → `Backup restored`。**設定が元に戻る**(お気に入り・非表示・使用頻度も、バックアップの内容に戻る)。**確認なしで置き換わる**ので注意。
4. Shinano のバックアップでないファイル(別の JSON、壊れたファイル)を選ぶ。 → `This is not a Shinano backup`。何も変わらない(単体テスト済み。実機では確認していない)。
5. 置いてあるウィジェットは、復元しても残る(復元できないため)。

## N8 互換検収(寸法の比較)

同じ端末・同じ壁紙。Niagara は `docs/niagara-notes.md` の A-01・F-04(昨日の観察: 11-25)。Shinano は `observations/shinano/M14-*`。許容差: 位置・寸法 ±2 dp(推は ±4 dp)、文字 ±1 sp、アニメ時間 ±60 ms。

| 項目 | 仕様(MD1) | Niagara(実測。A-01) | Shinano(実測) | 差 | 判定 |
| --- | --- | --- | --- | --- | --- |
| プレイヤーの高さ・位置 | 106.4 dp、時計ブロックの直下(y=302) | 106.4、左上 (40, 302) | 次の行が 408.4 から(302.0 + 106.4) | 0 | ○ |
| 曲名の箱 | 行 22.8 dp、x=150 | 22.8、x=150 | x=150.0、高さ 22.8(y 310.0〜332.8) | 0 | ○ |
| アーティストの箱 | 行 19.6 dp | 19.6 | 19.6(y 332.8〜352.4) | 0 | ○ |
| ボタン | 48 × 48 dp、x=150 / 226 / 302 | 同左 | 48.0 × 48.0、x=150.0 / 226.0 / 302.0、y 358.4〜406.4 | 0 | ○ |
| アルバム画像 | 88 × 88 dp、左 46 dp、上 +9.2 dp | 同左 | 実装値(`ui` の座標には出ない。画面で確認) | — | △(座標の実測なし) |
| ボタンの動作 | 前へ・再生/一時停止・次へ | — | 3 つとも相手に届く | — | ○ |
| 出す条件 | 再生中、または一時停止から 5 分以内(待) | 未観察 | 再生中に出る。一時停止から 2.6 分後も出たまま、**約 5.7 分後(13:47:52 の一時停止 → 13:53:33)には消えていた** | — | ○ |

## PSS(参考。`docs/perf.md`)

- debug、M6 と同じ手順(`Media Player` は OFF に戻したあと)で **172,348 KB**(M6 の 184,711 KB 比 **−6.7%**)。既定のホームは Niagara のまま。1 回目は 201,534 KB(一時的な上振れ)。

## 未確認(実機で確認できていない・条件が足りない)

- **本物の音楽アプリ**での再生・ボタン・アルバム画像(テスト用アプリのセッションには画像がない)。複数のセッションが同時にあるとき。
- **端末の再起動・Shinano の強制終了後**に、再生中のセッションを拾い直すこと(起動時に `getActiveSessions` で拾う作りだが、確認していない)。
- **バックアップ**: 別の端末への復元、Shinano のものでないファイルを選んだときの実機での表示、復元でお気に入り・非表示が戻ること(設定だけ実機で確認。お気に入り・非表示・使用頻度は単体テストの範囲)。
- ボタンの押下の見た目・曲名の長いときの省略(1 行で省略記号)の画面での確認。
- 3 ボタンナビ・他の画面サイズ・回転・文字サイズの変更・Android 16 向けの挙動。

## 確認時の備考

- バックアップの確認で、端末の `Download` に **`shinano-backup-2026-11-26.json`(約 1.3 KB)を作った**。私は消していない(必要ならあなたが消してください。中身は、お気に入り・設定・使用頻度で、個人の通知・画面は含まない)。
- 確認のため `Media Player` を ON にしたが、**確認のあと OFF に戻した**(`settings.preferences_pb` で確認)。テスト用のセッションも解放した(`mode mediaoff`)。
- テスト用アプリ `Reply Test`(`dev.shinano.testnotifier`)は、M11 から端末に入れたまま。
- 証跡は `observations/shinano/`(`.gitignore` 済み)。
