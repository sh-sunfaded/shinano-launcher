# Shinano Launcher

縦 1 列の、壁紙を主役にした Android 用ホームアプリ(ランチャー)です。Kotlin と Jetpack Compose だけで書いています(XML レイアウト・material3・Navigation・DI フレームワークは使いません)。

あるランチャーの挙動を、実機で**黒箱として観察**し、その観察を根拠に互換の仕様を作って実装しました。観察は「見る・測る」だけで、APK の取り出し・逆コンパイル・素材の複製・名称やロゴの使用はしていません。アイコン・文字・色・形は、すべて自前です。

- アプリケーション ID: `dev.shinano.launcher` / 表示名: `Shinano Launcher`
- 対応: Android 10 以上(`minSdk 29`)、`targetSdk 36`。基準の端末は motorola edge 40 neo(Android 15、432 × 960 dp)で、**縦画面だけ**を検収しています。
- ライセンス: [MPL-2.0](LICENSE)

## 機能

**ホーム**
- 壁紙を全面に見せ、時計・日付(任意でバッテリー残量)と、お気に入りの行が 1 本の縦リストに並びます。お気に入りの末尾に、よく使うアプリの提案が 1 件出ます。
- 右端の**索引**に触れると、触れた文字のアプリだけが即座に開き、離すと連続した一覧になります。
- **検索画面**: 上スワイプかホームボタン。語頭一致、かな名のローマ字読み、電卓、空のときの候補に対応します。
- **行のスワイプ**: 右でポップアップカード、左で起動。ホームの下スワイプで通知シェードが開きます。
- **長押しシート**: お気に入りの編集・アプリ情報・アンインストール(システムアプリは非表示)・非表示。

**通知とポップアップ**
- 通知のある行が伸び、最新 1 件を 3 段で表示します。
- ポップアップカードに、通知(左右スワイプで消去、「すべて消去」、インライン返信)・ショートカット・足したアプリ・ウィジェットが入ります。`Edit <App> pop-up` で、内容を選べます。
- ウィジェットは `AppWidgetHost` で置きます(追加時はシステムの確認ダイアログを経由し、特別な権限は不要です)。

**通知の編集長**(任意。`Shinano settings` → `Productivity` → `Notification Editor`。既定はオフ)
- 選んだアプリの通知を、ペルソナの言葉に言い換える・まとめて決まった時刻に届ける・履歴にだけ残す。認証コード・金融・電話・アラーム・予定は必ず素通しします。
- 元の通知は、代わりの通知が出たことを確認してから消します。消したものは履歴で探せます。
- 自分の API サーバ([mcp-server](mcp-server/README.md))を設定すると、Muse が書いたルールと文を、差分を見て承認してから使えます。送るのは件数だけです。

**設定**(別の画面。反映は即時)
- 通知・メディアプレイヤー・提案・並び順・検索の候補・上スワイプの切り替え。
- アイコンの形(そのまま / 円 / 角丸の四角 / 点)、バッテリー残量、画面の回転、触覚。
- 非表示アプリを戻す一覧、バックアップと復元(1 つの JSON。保存先はシステムのファイル選択)。
- **メディアプレイヤー**(任意): 再生中のセッションの曲名・アーティスト・前へ/再生/次へ。

## ビルド

JDK 17 以上と Android SDK(`compileSdk 37.1`)が必要です。Android Studio 付属の JBR が使えます。

```sh
export JAVA_HOME=~/.local/share/JetBrains/Toolbox/apps/android-studio/jbr
./gradlew :app:testDebugUnitTest          # 単体テスト(JVM)
./gradlew :app:assembleDebug              # app/build/outputs/apk/debug/
./gradlew :app:assembleRelease            # R8 有効。署名は下記
adb install -r app/build/outputs/apk/release/app-release.apk
```

NixOS など Nix を使う環境では、`flake.nix` で JDK・Android SDK・`adb` がそろいます(x86_64 Linux。使うと Android SDK の利用規約に同意したことになります)。

```sh
nix develop
./gradlew :app:assembleRelease
```

- release の署名: ルートに `keystore.properties`(Git 管理外。`storeFile` / `storePassword` / `keyAlias` / `keyPassword`)があればそれで署名し、なければ debug 署名になります。
- ホームとして使うには、端末の設定で既定のホームアプリに選びます(`adb shell cmd role add-role-holder android.app.role.HOME dev.shinano.launcher` でも切り替えられます)。
- 通知の表示・メディアプレイヤーには、設定の「通知アクセス」の許可が必要です(画面の案内から開けます)。
- 依存のバージョンは `gradle/libs.versions.toml` に固定しています(動的バージョンなし)。

## 権限

| 権限 | 用途 |
| --- | --- |
| `REQUEST_DELETE_PACKAGES` | 長押しシートの `Uninstall` |
| `EXPAND_STATUS_BAR` | ホームの下スワイプで通知シェードを開く(通常権限。自動付与) |
| `POST_NOTIFICATIONS` | ペルソナの通知を出す(Android 13 以上では、言い換えを選んだときに許可を求める) |
| `INTERNET` | 自分で設定した API サーバとの通信だけ。設定するまで通信しない |
| 通知アクセス(`NotificationListenerService`) | 埋め込み通知・メディアプレイヤー。ユーザーが設定画面で許可する |

位置情報の権限はありません。アプリの列挙・起動・ショートカットは `LauncherApps` だけを使います(ショートカットは、**既定のホームのときだけ**取得できます)。

## 構成

```
app/src/main/java/dev/shinano/launcher/
  domain/    純粋なロジック(かな→ローマ字、検索、電卓、索引、遷移、通知の規則、設定、バックアップ …)。JVM 単体テストあり
  data/      DataStore のリポジトリ、LauncherApps・通知・ウィジェット・メディアの入口
  ui/        Compose の画面と部品(ホーム、全アプリ一覧、検索、シート、ポップアップ、編集画面)
  settings/  設定画面(別の Activity)
  service/   通知リスナー
```

画面の重なり(全アプリ一覧・検索・編集画面・シート・ポップアップ)と BACK・ホームボタンの動作は、`domain/NavState.kt` の 1 つの状態機械に集めています。

## ドキュメント

| ファイル | 内容 |
| --- | --- |
| [`docs/SPEC-v0.2.md`](docs/SPEC-v0.2.md) | 仕様(v0.2。互換の定義・要件・寸法・マイルストーン M6〜M15)。食い違えばこちらが優先 |
| [`docs/SPEC.md`](docs/SPEC.md) | 仕様(v0.3。技術の固定事項・マイルストーン M0〜M5) |
| [`docs/decisions.md`](docs/decisions.md) | 実装上の判断の記録(何を・なぜ)と、観察待ちの項目の現状 |
| [`docs/smoke-M0.md`](docs/smoke-M0.md) 〜 [`smoke-M15.md`](docs/smoke-M15.md) | マイルストーンごとの、実機での確認手順と結果(互換検収の表を含む) |
| [`docs/perf.md`](docs/perf.md) | 起動時間とメモリ(PSS)の記録 |
| [`docs/OBSERVATION.md`](docs/OBSERVATION.md)、[`docs/niagara-diff.md`](docs/niagara-diff.md)、[`docs/report.md`](docs/report.md) | 観察の計画・差分表・報告 |
| [`CLAUDE.md`](CLAUDE.md) | 開発の進め方のルール |

観察の生の記録(`docs/niagara-notes.md`)と証跡(`observations/`)には個人の画面(壁紙・通知)が写るため、**リポジトリには含めていません**(`.gitignore`)。

## テストと確認

- 純粋ロジックは JUnit 4 の単体テスト(211 件)。Compose の UI テストは書いていません。
- 実機の確認は、`tools/capture.sh`(スクリーンショット・UI 階層・録画・起動時間の採取。読み取り専用)と、`tools/testnotifier/`(通知・返信・メディアのテスト用アプリ。本体のビルドには含まれません)を使います。
- 計測(基準端末、release): HOT 起動 51〜66 ms、コールド 129〜156 ms、PSS 127,225 KB。

## 現状

マイルストーン M0〜M15 をすべて実装し、実機で確認済みです。未確認の項目(端末の再起動後の復元、本物の会話アプリでの返信、3 ボタンナビ・他の画面サイズ・回転など)は、各 `smoke-M*.md` の「未確認」と `docs/decisions.md` の第 10 節にあります。
