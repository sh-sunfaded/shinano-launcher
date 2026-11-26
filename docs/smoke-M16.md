# smoke-M16: 壁紙に応じた文字色の自動切り替え(TX1〜TX5、TN1〜TN10)

`docs/SPEC-M16.md` 第 6 節 M16 の完了条件を実機で確認する手順と、確認表。`<adb>` は `~/Android/Sdk/platform-tools/adb`。

> **現状(この文書を書いた時点)**: 実装・単体テスト・ビルドは完了。**実機が ADB に接続されていなかったため、実機での確認は 1 つも行っていない**(下の「結果」欄はすべて「未確認」)。実機を接続したあと、この手順で確認し、結果を書き込む。壁紙は、私(Claude Code)は変更しない。完了条件 4 は、本人が壁紙を変える手順。

## 前提

- `export JAVA_HOME=~/.local/share/JetBrains/Toolbox/apps/android-studio/jbr`
- `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease` が成功する。**単体テスト 227 件、全件通過**(M15 の 211 件 + `TextTone` 11 件 + `Settings` 3 件 + `Backup` 2 件)。
- 実機に debug ビルドを入れる(`<adb> install -r app/build/outputs/apk/debug/app-debug.apk`。署名が同じなので、データは残る。debug は `run-as` で保存ファイルを読める)。**既定のホームにする**(`<adb> shell cmd role add-role-holder android.app.role.HOME dev.shinano.launcher`。確認後に Niagara に戻す)。
- 通知・メディアの行を確認するには、通知アクセスの許可(設定画面の帯)と、通知が出るアプリ・再生中の音楽が要る。
- 色調の判定ログ: `<adb> logcat -s WallpaperTone`(`tone=Dark setting=Auto hint=true luminance=null` のように、色調が変わったときだけ出る)。
- 測定ツール: `tools/capture.sh shot <ID>`・`ui <ID>`、`tools/contrast.py`(静止画から文字と背景のコントラスト比を測る)。

## この文書の時点で確認できたこと(実機なし)

| 項目 | 結果 |
| --- | --- |
| 完了条件 1: `TextTone.decide` の単体テスト | ○ 通過(Light/Dark 固定は入力に関係なく固定、Auto でヒント true → Dark / false → Light、ヒントなしで輝度 0.7 → Dark・0.3 → Light、ヒステリシス〔前が Light で 0.5 → Light、0.6 → Dark / 前が Dark で 0.5 → Dark、0.4 → Light〕、すべて null → Light、ヒント優先、式の値) |
| 完了条件 6 の一部: 保存形式・旧バックアップ | ○ 単体テスト(`textTone` の小文字の文字列での保存、壊れた値・キーなしは Auto、旧バックアップ〔キーなし。版 1〕を Auto で復元、バックアップに `textTone` が入る) |
| 完了条件 7 の一部: 新しい権限・依存・マニフェストの追加なし | ○ `git diff` で `AndroidManifest.xml`・`gradle/libs.versions.toml`・`app/build.gradle.kts` の差分なし |
| 完了条件 8: 置き換えの一覧と、残した理由 | ○ `docs/decisions.md` 第 11 節に記載。`ui/` に残る `Color.White` は `PopupCard.kt` の名前つきの 2 定数だけ(コードの確認) |
| 測定ツール | ○ `tools/contrast.py` を、M14 の Light の静止画(白文字)で動作確認(`Calendar` 17.99:1、`Thu, Nov 26` 12.36:1 など) |

## 手順と確認表(実機)

### 1. Auto の判定(完了条件 2 の後半・4)

1. 設定 > `Look` > `Text color` を `Auto` にする(既定)。ホームに戻る。
2. **この端末の現在の壁紙(暗い)で、`Light`(白い文字)になる**。`<adb> logcat -d -s WallpaperTone` は、起動直後に色調が変わっていなければ出ない(最初から Light)。`Dark` 固定にしてから `Auto` に戻したときは `tone=Light setting=Auto hint=false` が出る。

| 項目 | 期待 | 結果 |
| --- | --- | --- |
| Auto + 現在の壁紙(暗い) | Light(白い文字。v0.2 と同じ) | 未確認 |

### 2. 後退なし: `Light` 固定での N8 比較(完了条件 2)

1. `Text color` を `Light` にする。
2. ホーム・全アプリ一覧・検索・通知の行・メディアを、`tools/capture.sh shot M16-light-<画面>` と `ui` で採る(通知の行は、通知が出ているお気に入り。メディアは `Media Player` を ON にして再生)。
3. 寸法が `docs/smoke-M15.md` の N8 の表(ホーム: 行 56 dp・ラベル x=110・通知の行 80.4 dp・`>` x=320〜368、全アプリ一覧: ラベル x=110、検索: 入力欄 308×48・行 56.8 dp、メディア: x=150 / 226 / 302・高さ 106.4 dp など)と同じ(**差 0**)であること。
4. ラベルが白のままであること: `python3 tools/contrast.py <shot.png> <ui.xml> "#FFFFFF" --only <ラベル>` の「文字(px)」が 0 より十分大きい(白い画素がある)こと。

| 画面 | 寸法(M15 と同じ) | ラベルが白 | 結果 |
| --- | --- | --- | --- |
| ホーム(時計・日付・行) | | | 未確認 |
| 全アプリ一覧 | | | 未確認 |
| 検索(結果・電卓) | | | 未確認 |
| 通知の行 | | | 未確認 |
| メディア | | | 未確認 |

### 3. `Dark` 固定: 画面ごとの静止画の確認(完了条件 3)

`Text color` を `Dark` にして、各画面を `tools/capture.sh shot M16-dark-<画面>` で撮り、**壁紙の上に白い文字が残っていない**ことを目で確認する(この端末の壁紙は暗いので、濃い文字は読みにくくなる。確認するのは「白が残っていないか」と「面が変わっていないか」)。ステータスバーとナビゲーションバーのアイコンが**暗い色**になること(`isAppearanceLight*`)。

| 画面 | 期待(Dark) | 結果 |
| --- | --- | --- |
| ホーム: 時計・日付・バッテリー残量 | `#14181F`、影なし | 未確認 |
| ホーム: 行のラベル・通知の行・`>` | 濃い文字 | 未確認 |
| ホーム: 上端のグラデーション(0〜105 dp) | 白のグラデーション(現行の 0.6 倍の濃さ) | 未確認 |
| ホーム: お気に入り 0 件の案内文 | 濃い文字 | 未確認 |
| ホーム: 押下ハイライト・波紋 | 黒、薄い(0.12) | 未確認 |
| ホーム: メディアの曲名・アーティスト・ボタン | 濃い(アルバム画像の下地は変わらない) | 未確認 |
| 索引(ホーム・触れた状態) | 文字・`☆`・`○` が濃い。頭出しガイドの円は変わらない | 未確認 |
| 全アプリ一覧: 見出し・ラベル・`Shinano settings` | 濃い文字 | 未確認 |
| 全アプリ一覧: 背景の幕 | 白(0.28) | 未確認 |
| 検索: 結果の行・電卓の数字・`Last result` の副題 | 濃い文字 | 未確認 |
| 検索: 背景の幕 | 白(0.27) | 未確認 |
| 検索: 入力帯(文字・⋮)・キーボードを出すボタン | **変わらない**(白い文字、濃紺の帯) | 未確認 |
| アイコン形状 `Dots` | 点が濃い(主な文字と同じ色) | 未確認 |
| ステータスバー・ナビバーのアイコン | 暗い色 | 未確認 |
| 長押しシート | **変わらない**。背後の幕も変わらない(黒 0.68) | 未確認 |
| ポップアップカード | **変わらない**(白い文字、濃紺の面)。背後のホームの行は濃い文字 | 未確認 |
| `Edit favorites` / `Edit <App> pop-up` / `Select a widget` | **変わらない**(壁紙を黒で暗くした面) | 未確認 |
| `通知を有効にする` の帯 | **変わらない**(暗い半透明の地に白い文字) | 未確認 |
| 設定(別の画面) | **変わらない** | 未確認 |
| 色調の切り替え(`Light` ⇄ `Dark`) | 色が約 300 ms でなめらかに変わる。画面が組み直される(ちらつく・スクロール位置が戻る)ことがない | 未確認 |

**TN9 の注意(確認項目)**: `Edit favorites` などの全画面の編集画面・長押しシートの間も、バーのアイコンは暗いまま(仕様どおり)。明るい壁紙でも、黒の幕で暗くなった面の上で暗いアイコンが読みにくくならないかを見る。気になる場合は報告(`docs/decisions.md` 第 11 節)。

### 4. Auto の実機確認(完了条件 4。**本人が壁紙を変える**)

私は壁紙を変更しない。次の手順を、本人の前で行う。

1. 現在の壁紙のまま、Shinano のホームを出す(`Text color` = `Auto`)。文字が**白**であること(上の 1)。`<adb> logcat -c` をしておく。
2. ホームボタンで Niagara など別のホームに出る(または別のアプリを前面に)。**本人が壁紙を明るいもの(単色の白に近いものでよい)に変える**(端末の設定 > 壁紙。ホーム画面の壁紙に設定する。ロック画面だけでは判定に使われない: `FLAG_SYSTEM` だけを見る)。
3. Shinano のホームに戻る(ホームボタン)。**戻ってから 1 秒以内に、文字が濃い色に切り替わる**(300 ms で補間)。`<adb> logcat -d -s WallpaperTone` に `tone=Dark setting=Auto hint=true ...` が出る。録画で測るなら `tools/capture.sh rec M16-auto 8`(ホームに戻る瞬間から)。
4. 壁紙を**元に戻す**。Shinano のホームに戻ると、文字が白(Light)に戻る(`tone=Light ... hint=false`)。

| 項目 | 期待 | 結果 |
| --- | --- | --- |
| 明るい壁紙に変えて戻る | 1 秒以内に Dark | 未確認 |
| 元の壁紙に戻して戻る | Light に戻る | 未確認 |
| Shinano がすでに前面にあるとき(分割画面など)に壁紙が変わる | `OnColorsChangedListener` で切り替わる | 未確認(実機で試せる状況なら) |
| ライブ壁紙(`getWallpaperColors` が null になる場合) | Light | 未確認(ライブ壁紙が端末にあれば) |

### 5. コントラスト比(完了条件 5)

**明るい壁紙**(上の 4 の壁紙を使えるとき)で、`Dark`(または Auto の Dark)の静止画から、時計・ラベル・見出しの数か所を測る。**この端末の現在の壁紙(暗い)に `Dark` 固定**で撮った画像は、濃い文字が暗い背景に重なるので低くなるはず(参考として記録する)。

```sh
tools/capture.sh shot M16-contrast && tools/capture.sh ui M16-contrast
python3 tools/contrast.py observations/shinano/M16-contrast/shot-*.png observations/shinano/M16-contrast/ui-*.xml "#14181F" --only <時計の時刻> Thu <ラベル>
```

目安は 4.5:1 以上。**達成できない箇所は、その壁紙と数値を記録して報告する。基準を満たすための追加の調整はしない**(SPEC-M16 完了条件 5)。

| 壁紙 | 色調 | 箇所(時計・日付・ラベル・見出し) | 比 | 判定 |
| --- | --- | --- | --- | --- |
| (明るい壁紙) | Dark | | 未確認 | |
| (現在の壁紙。暗い) | Dark 固定 | | 未確認 | |
| (現在の壁紙。暗い) | Light(参考。M14 の画像では `Calendar` 17.99:1、日付 12.36:1) | | 未確認 | |

### 6. 保持・バックアップ・旧バックアップ(完了条件 6)

1. `Text color` を `Dark` にして、`<adb> shell am force-stop dev.shinano.launcher` → 起動。`Text color` が `Dark` のまま(設定 > `Look`)。保存の確認: `<adb> shell run-as dev.shinano.launcher cat files/datastore/settings.preferences_pb | strings | tail -1` に `"textTone":"dark"`(debug のみ)。
2. 設定 > `Advanced` > `Backup & Restore` > `Create backup`。`textTone` を `Light` に変えて、`Restore backup`。`Text color` が `Dark` に戻る。
3. **旧バックアップ**(`textTone` のないもの)の復元: 次の内容のファイルを、端末の `Download` に置いて(`<adb> push old-backup.json /sdcard/Download/`)、`Restore backup` で選ぶ。エラーなく `Backup restored` になり、`Text color` は `Auto` になる。

```json
{"version":1,"app":"shinano-launcher","favorites":[],"hidden":[],"popups":{},"settings":{"showBattery":true,"iconShape":"CIRCLE"},"usage":{}}
```

(置いたファイルは、確認後に削除する。端末のファイルの削除は、承認を取ってから単独で行う。)

| 項目 | 結果 |
| --- | --- |
| 設定を変える → 強制終了 → 再起動で保持 | 未確認 |
| バックアップ → 復元で戻る | 未確認 |
| 旧バックアップ(キーなし)を復元 → Auto | 未確認(単体テストは ○) |

### 7. PSS・起動時間(完了条件 7)

release をビルド・インストールして、M15 と同じ手順で測る(`docs/perf.md`)。

- PSS: 「索引に触れて BACK、3.5 秒後」の 2 回目。**M15(release、127,225 KB)比 +5% 以内 = 133,586 KB 以内**。
- N1: HOT(別アプリを前面にして `am start -W`)は Niagara の 2 倍以内(M15: 51〜66 ms)、コールド(`force-stop` のあと `am start -W`。M15: 129〜156 ms)が悪化していないこと。**`Auto` のまま、壁紙の変更のたびに判定が走る状態**で測る(`WallpaperTone` は、`onStart` の 1 回と変更のときだけ動く)。

| 項目 | 目標 | 結果 |
| --- | --- | --- |
| PSS(release) | ≤ 133,586 KB | 未測定 |
| HOT 起動(release、6 回) | 51〜66 ms 程度(Niagara の 2 倍以内) | 未測定 |
| コールド起動(release、6 回) | 129〜156 ms 程度 | 未測定 |

## 未確認(この文書の時点)

実機での確認はすべて未確認(上の表)。特に、**TN9(編集画面・シートの間のバーのアイコン)**、**色調の切り替えのなめらかさ(300 ms)と再コンポーズ**、**Auto の 1 秒以内の切り替え**(本人の壁紙変更が要る)、**明るい壁紙でのコントラスト比**。
