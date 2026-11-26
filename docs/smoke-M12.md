# smoke-M12: ポップアップ編集とウィジェットホスト(PU3〜PU6)

`docs/SPEC-v0.2.md` 第8節 M12 の完了条件を実機で確認する手順と、N8(互換検収)の結果。`<adb>` は `~/Android/Sdk/platform-tools/adb`。

## 前提

- `export JAVA_HOME=~/.local/share/JetBrains/Toolbox/apps/android-studio/jbr`
- `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease` が成功する(単体テスト **193 件**。M12 で `PopupConfigs`(保存形式・編集・組み立て・掃除)と `NavState`(`Edit <App> pop-up`・`Select a widget` の遷移)を足した)。
- **マニフェストは変えていない**。`<adb> shell dumpsys package dev.shinano.launcher` の権限は `EXPAND_STATUS_BAR` と `REQUEST_DELETE_PACKAGES` のまま(ウィジェットのための権限はない)。
- ショートカットの出す/出さない(手順 1 の 3)の見た目の確認は、Shinano を既定のホームにしたときだけできる(M10 の手順)。

## 手順と期待結果

### 1. `Edit <App> pop-up`(PU3)

1. ホームの行(例: Maps)を長押し → `Advanced` → `Edit Maps pop-up`。 → 全画面の専用画面: 大きな見出し `Edit Maps pop-up`(2 行)、**Widgets**(`+ Add widget`)、**Selected**(`Maps shortcuts` と、副題にショートカットの名前〔既定のホームのとき〕)、**Suggestions**(ほかのアプリ。使用頻度順で `Often used` / `Rarely used`)、右下に `Done`、右端に索引。
2. Suggestions のアプリ(例: Chrome)のチェック(行のタップも同じ)。 → `Selected` に移る。もう一度押す。 → `Suggestions` に戻る。
3. `Maps shortcuts` のチェックを外す。 → ポップアップカードに、ショートカットが出なくなる。
4. `Done` で閉じて、Maps の行を右スワイプ(または `>`)。 → カードに、**足したアプリ**(`Chrome`。ショートカットと同じ寸法の行。タップでそのアプリが起動する)が出る。

### 2. ウィジェットの追加(PU4)

1. `Edit Maps pop-up` の `+ Add widget`。 → `Select a widget`: 見出し、説明(`Get useful info at your fingertips without having to open apps.`)、`Suggestions` の下に**ウィジェットを持つアプリの一覧**(アイコン、アプリ名、`N Widgets`)。右端の索引は、ウィジェットのあるアプリの頭文字だけ。
2. アプリ(例: Clock)を押す。 → その下に、ウィジェットのプレビュー(画像・名前・大きさ)が開く。もう一度押すと閉じる。
3. プレビュー(例: Digital)を押す。 → **システムの確認ダイアログ**(`Create widget and allow access?` / `Application: Shinano Launcher`)が出る。**`Create`** を押す(`Always allow …` は押さない)。
4. 設定画面があるウィジェットは、続けて**ウィジェットの設定画面**(Clock の Digital は `Choose clock style`)が出る。選ぶ。 → `Edit Maps pop-up` に戻り、`Widgets` の下に `Digital` の行が増える。
5. `Cancel`(ダイアログ)や、設定画面の BACK。 → 何も追加されず、`Edit Maps pop-up` に戻る(ID は返却される)。
6. `Done` → Maps の行を右スワイプ。 → カードに**ウィジェットが表示される**(時計が動く)。

### 3. 復元・削除・掃除(PU5)

1. アプリを強制終了(`<adb> shell am force-stop dev.shinano.launcher`)→ 起動 → カードを開く。 → **ウィジェットが復元されている**。
2. `Edit Maps pop-up` の `Widgets` の行の右端の **×**。 → 行が消え、カードからもウィジェットが消える。`<adb> shell dumpsys appwidget | grep -c dev.shinano.launcher` が減る(ID が返却された)。
3. ポップアップに足したアプリ・ウィジェットの提供元をアンインストールしたあと(または、ホストのアプリをアンインストールしたあと)、Shinano を起動し直す。 → 設定が捨てられる(`<adb> shell run-as dev.shinano.launcher cat files/datastore/popup.preferences_pb`)。**実機では確認していない**(アンインストールは行っていない。単体テスト済み)。

### 4. 戻る・閉じる

- `Select a widget` で BACK → `Edit <App> pop-up` に戻る。もう一度 BACK(または `Done`)→ ホーム。ホームボタンは、どちらの画面でもホームに戻る。
- 画面の外側へ出ない・索引はこの 2 画面とも自前で、ホームの索引は出ない。

## N8 互換検収(寸法の比較)

同じ端末・同じ壁紙。Niagara は `docs/niagara-notes.md` の F-01・F-03。Shinano は `observations/shinano/M12-*`(`ui` の座標と静止画)。許容差: 位置・寸法 ±2 dp(推は ±4 dp)、文字 ±1 sp、アニメ時間 ±60 ms。

| 項目 | 仕様(PU) | Niagara(実測) | Shinano(実測) | 差 | 判定 |
| --- | --- | --- | --- | --- | --- |
| `Edit <App> pop-up` の構成 | Widgets / Selected / Suggestions / Done / 索引 | 同左 | 同左(`Widgets` の下に `Add widget`、`Selected` に `Maps shortcuts`) | — | ○ |
| 見出し | 2 行、x=48 | x=48、2 行 | `Edit Maps pop-up` が 2 行(52 sp。M9 と同じ規則) | 0 | ○ |
| 行ピッチ・ラベルの x | 56 dp、150 dp | 56、150 | 56 dp(実装値)、ラベル x=150 | 0 | ○(画素での測定はしていない) |
| `Select a widget` の見出し・説明 | 同文 | 同文 | 同文(`Select a widget`、`Get useful info at your fingertips without having to open apps.`) | — | ○ |
| アプリの行 | アイコン 38 dp(x=41)、名前 x=92、`N Widgets` | 同左、ピッチ 約 56 | 38 dp(x=41)、名前 x=92 に相当(`ui` で確認していない)、ピッチ 56 | — | △(座標の実測なし) |
| 一覧の件数(Clock) | 5 Widgets | 5 Widgets | 5 Widgets(Analog / Digital / Stacked / Stopwatch ほか) | 0 | ○ |
| プレビューの開き方 | アプリを押すと下に開く | 同左 | 同左(Clock の Analog・Digital などが並ぶ) | — | ○ |
| 追加の経路 | `bindAppWidgetIdIfAllowed` → 不可なら `ACTION_APPWIDGET_BIND` → 設定画面 | (内部) | 確認ダイアログ → `DigitalAppWidgetConfigActivity` → 保存(ID 5) | — | ○ |
| ウィジェットのカード内表示 | ポップアップカード内 | 同左 | カード内(Chrome の行の下)、時計が表示 | — | ○ |
| 復元 | 強制終了後も出る | — | 出る(`AppWidgetHostView` を `ui` で確認) | — | ○ |
| マニフェスト | 特別な権限なし | — | 変更なし | 0 | ○ |

## PSS(参考。`docs/perf.md`)

- debug、M6 と同じ手順で **187,743 KB**(M6 の 184,711 KB 比 **+1.6%**)。既定のホームは Niagara のまま。1 回目は 207,620 KB(一時的な上振れ)。**ポップアップにウィジェットを置いた状態では測っていない**(ウィジェットのぶんは増える)。

## 未確認(実機で確認できていない・条件が足りない)

- **再起動後の復元**(端末の再起動は行っていない。強制終了後の復元のみ確認)。
- **アンインストールされたアプリ・提供元の掃除**(PU5。単体テストのみ)。
- **ショートカットの出す/出さないの見た目**(既定のホームでない間はショートカットが空のため)。`<App> shortcuts` の副題(`Search, Popular, Inbox +1`)も、既定のホームのときだけ。
- **`Select a widget` の行の座標の実測**、プレビューの見た目の細部、アプリの並び順(暫定: アプリ名順)。
- **ウィジェットの大きさの合わせ方**(高さは提供元の最小の高さを 80〜280 dp に収める暫定。複数のウィジェット・大きいウィジェット・スクロールするウィジェットは確認していない)。
- **ウィジェットをタップしたときの動作**(ウィジェット側の処理に任せる。確認していない)。
- **ウィジェットの設定画面のキャンセル・ダイアログのキャンセル**の実機での確認(コードの経路のみ)。
- **ウィジェットを外す操作(×)の観察**(Niagara の外し方は未観察。自前設計)。
- 3 ボタンナビ・他の画面サイズ・回転・文字サイズの変更・Android 16 向けの挙動。

## 確認時の備考

- 確認のため、Maps のポップアップに Chrome とウィジェット(Clock の Digital)を一時的に足し、**確認後にすべて外した**(`popup.preferences_pb` は `{"version":1,"popups":{}}` に戻った)。ウィジェットの ID は返却済み。
- システムの確認ダイアログの「Always allow Shinano Launcher to create widgets …」は押していない(設定は変えていない)。
- テスト用アプリ `Reply Test`(`dev.shinano.testnotifier`)は、M11 の確認のために入れたまま、端末に残っている。
- 実装中に、`Bundle.EMPTY` を渡して `AppWidgetHostView.updateAppWidgetSize` が落ちる不具合が出て、直した(決定事項を参照)。
- 証跡は `observations/shinano/`(`.gitignore` 済み)。
