# smoke-M13: 設定画面(ST1〜ST6)とアイコン形状

`docs/SPEC-v0.2.md` 第8節 M13 の完了条件を実機で確認する手順と、N8(互換検収)の結果。`<adb>` は `~/Android/Sdk/platform-tools/adb`。

## 前提

- `export JAVA_HOME=~/.local/share/JetBrains/Toolbox/apps/android-studio/jbr`
- `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease` が成功する(単体テスト **200 件**。M13 で `Settings`(既定値・保存形式)と `SuggestedApp`(提案アプリの選び方)を足した)。
- マニフェストに足したのは `SettingsActivity`(`exported=false`)だけ。権限は増えていない。
- 確認で設定を変えたら、確認のあと既定値に戻す(下の備考)。

## 手順と期待結果

### 1. 入り口と構成(ST1・ST5)

1. ホームの行を長押し → シートの `Shinano settings`。 → 設定画面(別の画面)が開く。全アプリ一覧では、索引の `○` に触れ、末尾の `Shinano settings` を押しても開く。
2. トップ: 上の約 200 dp が空き、中央に見出し `Shinano settings` と `Version x.y.z`。下に `Productivity`(副題 `Stay efficient and organized`)/ `Look`(`Give your home screen your personal touch`)/ `Advanced`。
3. BACK で 1 階層ずつ戻り、トップで BACK すると閉じてホーム(または全アプリ一覧)に戻る。
4. 各ページの見出しは中央に大きく出て、スクロールすると小さな角丸の帯になって上に固定される。

### 2. Productivity(ST2)

1. `Home Screen Notifications`(既定 ON): OFF にして戻る。 → ホームの行から通知の表示が**すぐに**消える(行は 56 dp に戻る)。ON に戻すと再び出る。ON にしたとき、通知アクセスが許可されていなければ、許可の設定画面が開く。
2. `Media Player`(既定 OFF): 保存だけ(プレイヤーは M14)。
3. `Hide Apps`: 非表示にしたアプリの一覧(`Unhide`)。押すとそのアプリが全アプリ一覧・索引に戻り、一覧から消える。0 件のときは案内の 1 行。
4. `Suggest Often-Used Apps`(既定 ON): ON のとき、お気に入りの末尾に提案アプリが 1 行(全アプリ一覧から、お気に入りでない・システムでないアプリを起動すると出る)。OFF にすると消える。
5. `Sort App List by Usage`(既定 ON): OFF にすると、全アプリ一覧・検索・`Edit favorites` の並びが辞書順になる。
6. `Smart Search` → シート(3 枚のカード): `Smart Suggestions`(OFF にすると、検索画面の空のときの `Last result` / `Frequently searched` が出ない)/ `Calculator`(スイッチなし)/ `Swipe Up for Smart Search`(OFF にすると、ホームの上スワイプで検索が開かない。ホームボタンでは開く)。シートの外側のタップ、または BACK で閉じる。

### 3. Look(ST3)

- `App icons`: `Default` / `Circle` / `Rounded square` / `Dots`(ラジオ)。選ぶと、ホーム・全アプリ一覧・`Edit` 画面・カードなど、**すべてのアイコン**がすぐに変わる(`Circle` は円、`Rounded square` は角丸の四角、`Dots` はアイコンの代わりに小さな白い点)。

### 4. Advanced(ST4)

1. `Show Battery Percentage`(既定 OFF): ON にすると、ホームの日付の右隣に `92%` のような残量が出る。
2. `Allow Home Screen Rotation`(既定 OFF): ON にすると、端末を回したとき(自動回転が ON のとき)ホームが回る。OFF では縦固定。
3. `Allow Haptic Feedback`(既定 ON。副題 `Follow system`): OFF にすると、長押しの確定・索引の文字の切り替わりの振動が出ない。
4. `Backup & Restore`: 行だけ(M14 まで押しても何も起きない)。`Change default launcher`: システムの既定のホームの設定が開く。`App info`: システムのアプリ情報が開く。

## N8 互換検収(寸法の比較)

同じ端末・同じ壁紙。Niagara は `docs/niagara-notes.md` の H-01・H-02・I-02。Shinano は `observations/shinano/M13-*`。許容差: 位置・寸法 ±2 dp(推は ±4 dp)、文字 ±1 sp、アニメ時間 ±60 ms。

| 項目 | 仕様(ST) | Niagara(実測) | Shinano(実測) | 差 | 判定 |
| --- | --- | --- | --- | --- | --- |
| トップの構成 | `Productivity` / `Look` / `Advanced` | Productivity / Themes / Pro / Help / Community / Advanced | 仕様どおり 3 行(`Themes`・Pro・Help・Community は作らない) | — | ○(仕様の範囲) |
| トップの副題 | 同文 | `Stay efficient and organized` / `Give your home screen your personal touch` | 同文 | 0 | ○ |
| トップの上の余白 | 約 200 dp | 約 200 | 200(実装値。画素の測定はしていない) | — | △ |
| 項目のタイトルの x | 80 dp | 80 | 80(実装値) | — | △(`ui` での実測なし) |
| 文字サイズ(タイトル・副題) | 約 20 sp・約 16 sp(推) | 約 20 sp・16 sp | 20 sp・15 sp | −1 sp | △(許容内) |
| 行の間隔 | 副題あり 約 75 dp、なし 約 55 dp | 75 / 55 | 副題 1 行 約 64 dp、2 行 約 84 dp(実測していない。余白 12 dp + 内容) | — | △ |
| `Productivity` の項目と既定値 | Notifications ON / Media OFF / Suggest ON / Sort ON | 同左(Niagara は端末の現在値) | 同左(画面で確認) | — | ○ |
| `Smart Search` のカード | `Smart Suggestions` / `Calculator` / `Swipe Up` | 5 枚(うち Web・連絡先は作らない) | 3 枚 | — | ○(仕様の範囲) |
| アイコン形状 | `Default` / `Circle` / `Rounded square` / `Dots` | Default + Material / Sticker / Dots / … | 4 種(自前のマスク) | — | ○(仕様の範囲) |
| 設定が即時に反映 | 即時(待) | 未観察 | 即時(通知・バッテリー・円のアイコンを画面で確認) | — | ○ |

## PSS(参考。`docs/perf.md`)

- debug、M6 と同じ手順で **187,855 KB**(M6 の 184,711 KB 比 **+1.7%**)。既定のホームは Niagara のまま。1 回目は 227,594 KB(一時的な上振れ)。

## 実機で確認したもの

- 設定画面が `Shinano settings`(シート)と全アプリ一覧の `○` の `Shinano settings` から開き、BACK で戻る。
- `Home Screen Notifications` OFF → ホームの通知が消える。`Show Battery Percentage` ON → 日付の右に `92%`。`Circle` → ホームのアイコンが円。
- `Allow Haptic Feedback`: OFF のとき長押しで振動が出ず、ON のとき出る(`dumpsys vibrator_manager` の `usage: TOUCH`)。
- `Allow Home Screen Rotation` ON で、`requestedOrientation` が `SCREEN_ORIENTATION_UNSPECIFIED`(OFF では `PORTRAIT`)。
- `Swipe Up for Smart Search` OFF で上スワイプしても検索が開かない。`Smart Suggestions` OFF で検索画面に候補が出ない(入力欄のみ)。
- `Hide Apps` で非表示を戻せる(Maps を隠して `Unhide`。`hidden.preferences_pb` が空に戻る)。
- 提案アプリ: 全アプリ一覧から非お気に入りのアプリを起動すると、ホームの末尾に 1 行出る。
- マニフェストの差分は `SettingsActivity` の 6 行のみ(権限の追加なし)。

## 未確認(実機で確認できていない・条件が足りない)

- **端末を実際に回したときの動作**(`ui` の向きの切り替えだけ確認。端末の自動回転を使っていない)。
- **`Dots`・`Rounded square` の見た目**(`Circle` のみ画面で確認)。`Sort App List by Usage` OFF・`Media Player`(M14)・`Home Screen Notifications` ON のときの通知アクセス導線の実機での確認。
- **スクロールで見出しが小さな帯になる見た目**の画面での確認。
- **設定画面の寸法の実測**(トップの余白 200 dp・タイトルの x=80 dp・行の間隔)。
- `Change default launcher`・`App info` の遷移(押していない)。
- `Backup & Restore` は M14。
- 3 ボタンナビ・他の画面サイズ・文字サイズの変更・Android 16 向けの挙動。

## 確認時の備考

- 確認のため Shinano の設定を変えたが、**すべて既定値に戻した**(`settings.preferences_pb` で確認)。非表示は Maps を隠して戻した(空)。
- アプリを起動して使用頻度を数えたため、`Reply Test`(テスト用アプリ)が**提案アプリとしてホームの末尾に出ている**。テスト用アプリを入れたままなので、不要なら削除の指示をください(使用頻度の記録は 14 日の半減期で薄れる)。
- ホームの Reddit の通知は、端末にもともとあった本物の通知で、触っていない。
- 証跡は `observations/shinano/`(`.gitignore` 済み)。
