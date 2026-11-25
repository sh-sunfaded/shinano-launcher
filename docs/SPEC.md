# Shinano Launcher 仕様書(Niagara ライクなホームアプリ)

- 版: v0.3(名称を Shinano Launcher に確定)。未決事項をすべて確定し、ライブラリ版を固定した実装着手可能版。変更点は付録A。
- 要件 ID(F / S / N)とマイルストーン(M0〜M5)は v0.1 から変更しない。

## 0. 本書の使い方(実装者への指図)

- Claude Code での構築に渡す実装仕様書。セッション冒頭で読ませる。
- 読者は実装エージェントと本人。**本書に未決事項はない**。第11節の決定はすべて確定済みで、実装者は質問せずに進める。
- 本書に書かれていない判断で、見た目や操作が変わるものが出たら、実装者が最良と判断してよい。ただし `docs/decisions.md` に1行(何を・なぜ)記録し、検収時に報告する。
- M0〜M5 を1つずつ実装する。各マイルストーンの完了条件(第9節)を満たしたら本人に報告し、検収を得てから次へ進む。
- 各マイルストーンの完了時に `docs/smoke-M{n}.md`(前提、手順、期待結果)を、実装した内容に合わせて書く。本人の検収通過をもって完了とする。

## 1. 概要

- 1本の縦リストを中核に据えた Android 用ホームアプリ(ランチャー)。Niagara Launcher の操作感を参照しつつ、自分の手に合う形に作る。製品としての Niagara の再現は目標としない。
- 核は3つ。
  1. 片手操作: すべての操作が親指の可動範囲で完結する縦リスト
  2. 高速アクセス: 画面端のアルファベット索引からアプリへ直接飛ぶ
  3. 埋め込み通知: アプリを開かずに通知を本文まで読み、その場から返信まで済ませる
- 既定のホームアプリとして欠陥なく動くことを、機能の多さより優先する。
- v0.1 で作らないもの: ウィジェットホスト(AppWidgetHost)、アイコンパック、テーマ/テーマストア、壁紙機能、設定画面、バックアップ/復元、仕事用プロファイル、予測検索・サジェスト、おすすめアプリ、広告・課金、ひらがな索引、暗色テーマ、Sans Serif 以外のフォント設定。

## 2. 技術スタック(固定)

### 2.1 基本方針

| 項目 | 固定値 |
| --- | --- |
| 言語 | Kotlin |
| UI | Jetpack Compose。Single Activity、全画面 Compose、XML レイアウト禁止。**material3 は使わない**(`foundation` + `ui` + 自前 theme) |
| minSdk | 29(Android 10) |
| targetSdk / compileSdk | 36 / 36 |
| 永続化 | Jetpack DataStore(Preferences)。JSON は `kotlinx.serialization` で文字列化して1キーに保存 |
| 並行 | kotlinx.coroutines + Flow |
| DI | フレームワーク不採用。`AppContainer`(object 宣言)でシングルトンを手動組立し、`Application.onCreate` で初期化 |
| ビルド JDK | 17(toolchain 指定) |

- targetSdk 36 の根拠: 2026年8月31日以降、Google Play は新規アプリと更新に API 36 以上を要求する。自分用 APK のみでも、挙動の基準が明確なこの線を採用する。targetSdk 37 への引き上げは v0.2 以降。
- minSdk 29 の根拠: 埋め込み通知に必要な API(NotificationListenerService は API 18、RemoteInput は API 20、Notification.MessagingStyle は API 24)はいずれも 29 より古く、制約にならない。

### 2.2 バージョン(2026-11-25 時点の最新安定版。`gradle/libs.versions.toml` に固定)

| 区分 | 項目 | 版 |
| --- | --- | --- |
| ビルド | Kotlin | 2.4.20 |
| ビルド | Android Gradle Plugin | 9.5.1 |
| ビルド | Gradle | 9.6.0(AGP 9.5 の最低要求) |
| ビルド | Build Tools | 36.0.0 以上 |
| Compose | Compose BOM | 2026.11.01(foundation 1.13.0) |
| Compose | Compose compiler plugin(`org.jetbrains.kotlin.plugin.compose`) | Kotlin と同じ 2.4.20 |
| AndroidX | activity-compose | 1.13.0 |
| AndroidX | lifecycle-viewmodel-compose / lifecycle-runtime-compose | 2.11.1 |
| AndroidX | core-ktx | 1.19.1 |
| AndroidX | datastore-preferences | 1.3.0 |
| Kotlin | kotlinx-coroutines-core / -android / -test | 1.11.0 |
| Kotlin | kotlinx-serialization-json、serialization plugin | 1.12.0、plugin は Kotlin と同じ 2.4.20 |
| テスト | JUnit 4 | 4.13.2 |

- 使う Compose 部品は `ui`、`foundation`、`ui-tooling-preview`(debugImplementation に `ui-tooling`)のみ。入力欄は `BasicTextField`。
- 使わないもの: material3、Navigation、Hilt/Koin 等の DI、Room、画像読み込みライブラリ、サードパーティの並び替えライブラリ。
- バージョン解決の規則:
  - 動的バージョン(`+`、`latest`)は禁止。すべて固定する。
  - M0 で各版が Google Maven / Maven Central に存在し、ビルドが通ることを確認する。存在しない版があれば最も近い安定版に落として `docs/decisions.md` に記録する。
  - AGP 9.5.1 が公式リリースノートで安定版と確認できない場合は、9.3 系の最新パッチ(9.3.3)に落とす。このとき Gradle は AGP の要求最小版に合わせる。
  - AGP 9 は Kotlin 組み込み方式のため、`org.jetbrains.kotlin.android` プラグインは原則使わない。ビルドが要求した場合のみ追加し、`docs/decisions.md` に記録する。
- `androidx.profileinstaller` とベースラインプロファイルは、N1 の実測が未達の場合に限り M5 で導入する(版はそのとき確認して固定)。

## 3. 用語

| 用語 | 意味 |
| --- | --- |
| ホーム | 本アプリが差し替える Home 画面 |
| お気に入り | 本人が Home に並べたアプリの順序付き一覧 |
| ドロワー | 全アプリ表示モード。アルファベット順の縦リスト。Home の上に重なる |
| 埋め込み通知 | お気に入り項目の直下に展開される当該アプリの通知本文 |
| 索引 | ドロワー右端の文字列。タップまたはなぞりで頭出しする |
| インライン返信 | 通知の展開領域から直接入力して送る返信(F9) |

## 4. 機能要件

### 4.1 MUST

| # | 要件 | 内容 |
| --- | --- | --- |
| F1 | ホーム宣言 | Manifest で CATEGORY_HOME を宣言し、システムのホーム候補として選択できる。起動時に一度もクラッシュしない |
| F2 | お気に入り縦リスト | Home に縦1列のリスト。項目はアプリアイコン+ラベル。並び替え・追加・削除の操作は 5.2 に従う。最大件数の設計上限は置かない。お気に入りが0件のときは「右端から全アプリを開き、長押しで追加できます」と表示する |
| F3 | ドロワー | Home から開き(5.1)、全アプリをアルファベット順の縦リストで表示する。頭文字の見出し付き。検索欄(F5)を上部に置く |
| F4 | 索引 | ドロワー右端に `A`〜`Z` と `#` を表示する。タップで頭出し、押しっぱなしのなぞりで連続移動。索引はドロワー内にのみ存在する。頭文字の決め方は 6.5 |
| F5 | 検索 | ドロワー上部の入力欄で、ラベルの部分一致(大文字小文字を無視)による絞り込み。絞り込み中は見出しと索引を隠す。IME アクションは「検索」で、押すと先頭の一致を起動する |
| F6 | タップ起動 | 項目タップでアプリを起動する。起動は `LauncherApps.startMainActivity` を使う。起動に失敗(アンインストール直後など)したら、例外を握りつぶさず何もせず再列挙する。仕事用プロファイルは未対応だが、LauncherApps を使うことで後から対応できる余地を残す |
| F7 | 列挙・起動方式 | アプリ列挙と起動に `LauncherApps` を使い、`PackageManager` の直接走査は使わない。インストール/削除/更新を `LauncherApps.registerCallback` で受けて列挙を最新化する |
| F8 | 埋め込み通知 | `NotificationListenerService` で通知を受ける。お気に入り項目の直下に、同アプリの通知を最大3件まで本文付きで展開する(新しい順)。開閉は項目の開閉ボタンで。本文は展開時に最大3行で省略記号、全文表示はしない。通知本文のタップは、通知の contentIntent を送る(なければ当該アプリを起動)。通知の削除(Dismiss)は v0.1 ではしない。お気に入りでないアプリの通知は表示しない。取り込み規則は 6.4 |
| F9 | インライン返信 | 通知側が RemoteInput つき Action を持つ通知すべてに対し、展開領域内の入力欄から送信ボタンで返す。送信は通知の PendingIntent を介して OS に委ねる。送信後の挙動は 6.3 |
| F10 | 権限への導線 | 通知アクセスが有効でない間、Home 上部に「通知を有効にする」の帯を常時表示し、タップで `ACTION_NOTIFICATION_LISTENER_SETTINGS` を開く。有効になれば帯は消える。Home が前面に戻るたびに有効状態を再評価する |

### 4.2 SHOULD(M5 で実装)

| # | 要件 | 内容 |
| --- | --- | --- |
| S1 | 頭出しガイド | 索引でなぞっている最中、画面中央に現在の頭文字を大きく表示 |
| S2 | 時計 | Home 最上部に固定表示(リストはその下をスクロール)。日付は `M/d`、時刻は 24 時間表記 `HH:mm`。分の境目に合わせて1分ごとに更新する。タップで `AlarmClock.ACTION_SHOW_ALARMS` を投げる(開けなければ何もしない) |
| S3 | 長押しメニュー | 5.2 のメニューに「アプリ情報」「削除」を含める。「アプリ情報」は `LauncherApps.startAppDetailsActivity`、「削除」は `Intent.ACTION_DELETE`(`package:` URI)。削除には `REQUEST_DELETE_PACKAGES` が必要(第7節) |
| S4 | 件数バッジ | お気に入り項目右端に、そのアプリのアクティブ通知数を表示する(定義は 6.4)。99 を超えたら `99+` |

## 5. 画面・操作仕様

```text
┌─────────────────────┐
│ 11/25        09:41  │ ← S2 時計(固定)
│                     │
│ (通知を有効にする帯) │ ← F10、通知アクセスが無効な間だけ
│                     │
│ ▶ Gmail          3  │ ← お気に入り行(▶=開閉ボタン) + 件数 S4
│    09:31 翌日の会…  │ ← 埋め込み通知(展開時のみ)
└─────────────────────┘
```

### 5.1 ドロワーの開閉

- 開く操作は次の2つ。どちらでも開く。
  1. 右端 24dp からの左方向スワイプ。ジェスチャーナビの戻る操作と競合するため、右端 24dp に `systemGestureExclusion` を設定する(除外領域には高さ上限があるので、縦方向は画面中央付近の上限内に収める)。
  2. Home 上の任意位置からの左方向フリック(縦スクロールと方向で区別する)。
- 開くとき背景をフェードで暗くする。
- 閉じる操作は BACK のみ(予測型バック対応、`BackHandler`)。閉じるとき検索文字列と索引状態は破棄する。アプリを起動したときも、ドロワーを閉じて Home に戻る。
- 開いても検索欄には自動フォーカスしない(キーボードを出さない)。

### 5.2 操作一覧

| 操作 | 起点 | 挙動 |
| --- | --- | --- |
| 縦スクロール | Home | お気に入りリストを送る |
| タップ | お気に入り行 / ドロワー行 | そのアプリを起動(F6) |
| 長押し | ドロワー行 | メニュー「お気に入りに追加(追加済みなら『外す』)/ アプリ情報 / 削除」 |
| 長押し | お気に入り行 | メニュー「並べ替え / お気に入りから外す / アプリ情報 / 削除」 |
| 「並べ替え」を選択 | お気に入り行 | 当該行だけがドラッグ可能になる。離した時点で並び順を確定し DataStore に保存する。ドラッグ中に他の操作が来たら中断して元に戻す |
| 開閉ボタン | お気に入り行 | 埋め込み通知を最大3件まで展開/折りたたみ |
| 通知本文タップ | 埋め込み通知 | contentIntent を送る(F8) |
| 索引のタップ/なぞり | ドロワー右端 | 該当頭文字の見出し位置へ LazyColumn をスクロール |
| 入力 | ドロワー上部 | ラベル部分一致で絞り込み(F5) |
| BACK | ドロワー | Home に戻る |
| BACK | Home | 何もしない(標準挙動に任せる。アプリを終了させない) |

- お気に入りに追加した項目は末尾に入る。
- 縦1列レイアウト固定。ウィンドウ幅の変更(折りたたみ、回転)では列幅を引き伸ばす想定で作るが、検収は実機の縦画面のみ(N4)。
- 視覚: 白背景・黒文字・装飾なし。暗色テーマには追従しない。色指定は `theme/` のみに置き、差し替え可能にする。文字サイズは sp(システムのフォントスケールに従う)、タッチターゲットは 48dp 以上。UI 文字列は日本語のみ(`strings.xml` の既定を日本語にする)。

## 6. アーキテクチャ

### 6.1 構成

- 画面は1つ(MainActivity)。ドロワーは別画面ではなく Home の上に重なる Compose の状態とし、Navigation は導入しない。
- 索引・ドロワー・検索の状態遷移は、1つの状態から派生させる(第10節の回帰対策)。

```text
app/
  LauncherApp         (Application: AppContainer の初期化)
  MainActivity
  AppContainer        (object 宣言: 依存の手動組立)
  data/     AppRepository, AppIconCache, FavoritesRepository, NotifBridge
  domain/   AppEntry, NotifSnapshot, ReplyTarget, AppGrouping(純粋関数: 頭文字決定・グループ化・検索)
  ui/       HomeViewModel, HomeUiState, HomeScreen, AppRow, NotifCard,
            DrawerOverlay, IndexBar, SearchBar, theme/
  service/  LauncherNotificationListener
```

- `domain/` は Compose の型(ImageBitmap 等)を含まない。`ReplyTarget` だけは PendingIntent / RemoteInput(Android framework 型)を保持してよい。純粋関数は JVM 単体テストで検証できる形にする。
- ファイルを増やしすぎない。1ファイル1画面部品、データ層は1ファイル1クラス。

### 6.2 主要クラス

- `LauncherApp`: `onCreate` で `AppContainer.init(this)`。通知リスナーはシステムによりプロセスごと先に起動されるため、初期化は必ずここで行う。
- `AppRepository`: `LauncherApps.getActivityList` で列挙。`registerCallback` で追加/削除/更新を Flow に流す。列挙結果は atomic に差し替える(第10節)。
- `AppIconCache`: `LauncherActivityInfo.getBadgedIcon(density)` で得た Drawable を、アダプティブか否かにかかわらずそのまま固定サイズ(48dp×density)の `ImageBitmap` に描いてメモリキャッシュする。上限は表示中の項目分。テーマアイコン(monochrome)は v0.1 では使わない。アイコンは `AppEntry` に持たせない。
- `FavoritesRepository`: DataStore に JSON 文字列で保持。書き込みは並び順が確定するたび(追加・削除を含む)に行い、読み出し側は StateFlow を単一の供給元として組む。メモリを正としない(N3)。
- `NotifBridge`:
  - リスナーのコールバックは binder スレッドから来る。`Channel` で受け、単一のコルーチンで処理して、内部状態(package → 最新一覧の StateFlow、package → アクティブ通知 key の集合)を更新する。
  - 保持するのは最新スナップショットのみ。UI が収集していない間も状態は維持し、UI 側の加工(combine)だけを収集中に限る(`WhileSubscribed`)。
  - `onListenerConnected` で `getActiveNotifications` から初期同期する。`onListenerDisconnected` で状態をクリアし、`listenerEnabled = false` にする。通知アクセスがまだ有効なのに切断された場合は `requestRebind` を呼ぶ。
- `LauncherNotificationListener`(`NotificationListenerService`):

```kotlin
class LauncherNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        AppContainer.notifBridge.post(sbn)   // binder スレッドから来るので Channel 経由で処理
    }
    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        AppContainer.notifBridge.remove(sbn)
    }
    // onListenerConnected / onListenerDisconnected も NotifBridge に橋渡しする
}
```

- `HomeViewModel`: 4つの入力(apps, favorites, notifications, listenerEnabled)を `combine` し、`HomeUiState` を1つの `StateFlow`(`WhileSubscribed`)として UI に供給する。

### 6.3 インライン返信の流れ(F9)

1. 返信に使う Action を選ぶ: `Notification.Action.getSemanticAction() == SEMANTIC_ACTION_REPLY` のものを優先し、なければ自由入力可(`allowFreeFormInput`)の RemoteInput を持つ最初の Action。
2. `RemoteInput.addResultsToIntent(remoteInputs, replyIntent, Bundle)` に入力文字を積む
3. `action.actionIntent.send(context, 0, replyIntent)` で OS に投げる
4. 成功したら入力欄を空にして閉じ、当該カードを「送信済み」の薄い表示にする。通知自体は消さない(OS/アプリ側が取り消したら `onNotificationRemoved` で消える)。システム通知の Dismiss はしない
5. `PendingIntent.CanceledException` などで失敗したら、入力文字を残したまま「送れませんでした」を表示する

### 6.4 通知の取り込み規則(F8 / S4)

- 対象外(`NotifBridge.post` で捨てる):
  - 自アプリの通知
  - `FLAG_GROUP_SUMMARY` が立っている通知(グループ要約)
  - `FLAG_ONGOING_EVENT` が立っている通知(メディア再生、フォアグラウンドサービスなど)
  - タイトルも本文も空の通知
- 本文の取り方:
  - title は `EXTRA_TITLE`(会話通知なら会話名)
  - text は、`EXTRA_BIG_TEXT` があればそれ、なければ `EXTRA_TEXT`。MessagingStyle(`EXTRA_MESSAGES` がある)の場合は最新メッセージを「送信者: 本文」とする
- 同一 `key` の更新は置換する。並びは `postedAt` の降順。
- 保持上限: 本文を持つのは package あたり最新3件、全体で100件。超えたら古いものから捨てる。
- **件数バッジ(S4)** は本文の保持とは別に、フィルタ後のアクティブ通知の key 集合の大きさで数える(上限3件の影響を受けない)。通知が OS 側で消えれば減る。
- Android 15 以降、OTP など OS が「機密」とみなす通知の内容は、信頼されていないリスナーには伏せられる(「内容を非表示」と届く)。自作 APK ではこの制限を解除できないため、そのまま表示する。不具合ではなく仕様として扱う。

### 6.5 索引と並び順の規則(F4)

- 頭文字の決め方: ラベルを Unicode 正規化(NFD)し、結合文字を除いた先頭1文字を大文字化する。`A`〜`Z` ならその文字、それ以外(数字、記号、かな、漢字など)は `#`。
- 並び順: 見出しは `A`〜`Z`、最後に `#`。見出し内は `String.CASE_INSENSITIVE_ORDER` でラベルを比較し、同値なら packageName で比較する。
- 検索は、ラベルの大文字小文字を無視した部分一致。

### 6.6 データ型

| 型 | フィールド | 備考 |
| --- | --- | --- |
| AppEntry | packageName, label, initial | initial は 6.5 の規則で決めた `A`〜`Z` または `#` |
| NotifSnapshot | key(StatusBarNotification の key), packageName, title, text, postedAt, replyTarget?, contentIntent? | 返信可能な Action があれば replyTarget を作る |
| HomeUiState | favorites, sections(GroupedApps), notifByPkg, countByPkg, listenerEnabled | sections は「頭文字→List<AppEntry>」の順序付き Map |

- お気に入りの保存形式: `{"entries":[{"pkg":"com.example.app"},...]}` の1行 JSON。順序自体が保存対象の本体。アンインストール済みの pkg は起動時に除外して保存し直す。実行中のアンインストールはコールバックで表示から除外するだけで、保存データは次の並び確定時に反映する。
- 通知の保持: メモリのみ、永続化しない。
- 要求する権限は次の2つのみ。位置情報系・ネットワーク系は一切要求しない。
  - 通知アクセスの許可(ユーザーが設定画面で付与)
  - `REQUEST_DELETE_PACKAGES`(通常権限。S3「削除」のため。インストール時に自動付与)

## 7. OS 統合

MainActivity と Application の宣言:

```xml
<uses-permission android:name="android.permission.REQUEST_DELETE_PACKAGES" />

<application
    android:name=".LauncherApp"
    android:allowBackup="false"
    android:enableOnBackInvokedCallback="true" ...>

    <activity android:name=".MainActivity"
        android:exported="true"
        android:launchMode="singleTask"
        android:windowSoftInputMode="adjustResize">
        <intent-filter>
            <action android:name="android.intent.action.MAIN" />
            <category android:name="android.intent.category.HOME" />
            <category android:name="android.intent.category.DEFAULT" />
        </intent-filter>
    </activity>
</application>
```

- `singleTask` はホームボタンで同一インスタンスに戻すため。
- 開発中の利便性のため、`src/debug/AndroidManifest.xml` にだけ `CATEGORY_LAUNCHER` も足してアプリ一覧から開けるようにする。release は HOME のみ。
- 通知リスナーの宣言(この形でないと設定画面に現れない):

```xml
<service android:name=".service.LauncherNotificationListener"
    android:label="@string/notif_listener_label"
    android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"
    android:exported="false">
    <intent-filter>
        <action android:name="android.service.notification.NotificationListenerService" />
    </intent-filter>
</service>
```

- バックアップは `android:allowBackup="false"`(どこにもデータを送らない設計のため、バックアップ経路も閉じる)。
- targetSdk 36 の挙動変化への対応:
  - エッジ to エッジ描画が既定。Home のリストは `statusBarsPadding()` と `navigationBarsPadding()`、ドロワーは加えて `imePadding()` を付ける。
  - 予測型バックが既定。ドロワーの閉じ操作に `BackHandler` を使い、押しっぱなしのプレビューでも表示が崩れないこと。
- **「制限付き設定」への対処**(通知アクセスに影響):
  - `adb install` や Android Studio からのインストール(セッション方式)では制限されない。
  - ファイルマネージャーから APK をタップして入れると、通知アクセスがグレーアウトする。その場合は、アプリ情報の右上メニューから「制限付き設定を許可」する。adb なら `adb shell cmd appops set <applicationId> ACCESS_RESTRICTED_SETTINGS allow`。
  - M3 の smoke 手順にこの手順を必ず書く。

## 8. 非機能要件

| # | 項目 | 基準 |
| --- | --- | --- |
| N1 | 起動速度 | ホームボタンから画面が出るまで、体感で既定ランチャーと同等(目安: コールド 1.5秒以内、ウォーム 0.3秒以内)。計測は実機 |
| N2 | 常駐メモリ | 数値の絶対目標は置かない(Compose アプリの常駐としては現実的でないため)。方針は、アプリ一覧・通知の全履歴を保持せず最新スナップショットのみ保つこと。M2 完了時と M5 に `adb shell dumpsys meminfo <applicationId>` の PSS を `docs/perf.md` に記録する。M5 の値が M2 より 20% を超えて増えていたら理由を報告する |
| N3 | 復帰性 | システムに殺されたあとの再生成が設定なしで正しく行われる。お気に入り順は DataStore を正とし、メモリを正としない |
| N4 | 画面回転 | 回転・折りたたみへの対応品質は v0.1 では保証しない(実機縦画面で検収)。`screenOrientation` は固定しない。Android 17(API 37)で向き・リサイズ可の要求が強まる点を踏まえ、設計は無理のない形にする。画面状態は `rememberSaveable` か ViewModel に置く |
| N5 | 予測型バック | 予測型バックでも壊れない。BACK でドロワーが閉じて Home に戻る。Home での BACK はアプリを終了させない |
| N6 | 変更容易性 | Compose は画面単位の部品に分け、第6節の構造を守る。ファイルを増やしすぎない |
| N7 | テスト | 純粋ロジックは JVM 単体テストを書く(JUnit 4 + kotlinx-coroutines-test)。対象: 頭文字決定・グループ化・並び順・検索(`AppGrouping`)、通知の取り込み規則・保持上限・件数、お気に入り JSON の読み書き。Compose の UI テストは書かない |

## 9. マイルストーンと完了条件

完了条件は全て実機で確認し、adb が要るものは adb 手順を明記して、本人の前で通す。

| M | 範囲 | 完了条件 |
| --- | --- | --- |
| M0 | プロジェクト骨格+HOME宣言 | `libs.versions.toml` に第2節の版を固定してビルドが通る(版の差し替えは `docs/decisions.md` に記録)。表示名 `Shinano Launcher`、applicationId `dev.shinano.launcher` で、ホームボタンで候補に出て、選ぶと空の縦画面が出る。`LauncherApp` で `AppContainer` が初期化される |
| M1 | 列挙+起動 | インストール済みの起動可能アプリが全部列挙され、タップで起動する。インストール/削除がコールバックで反映される |
| M2 | 外観完成(お気に入り+ドロワー+索引+検索) | 5.1・5.2 の操作がすべて動く(お気に入りの追加/削除/並べ替え、両方のドロワー開操作、索引、検索、IME 表示時に検索欄とリストがキーボードに隠れない)。`AppGrouping` の単体テストが通る。PSS を `docs/perf.md` に記録 |
| M3 | 埋め込み通知 | 7節の「制限付き設定」手順を経て通知アクセスを有効化し、Gmail 等の実通知が Home の行の下に本文付きで現れる。6.4 の対象外(メディア再生、グループ要約など)が現れない。件数バッジが合う。通知取り込み規則・保持上限の単体テストが通る。通知アクセスを切ると UI が古い通知を残さない |
| M4 | インライン返信 | RemoteInput つき通知に返信が送れ、実アプリ側に届く。失敗時に入力文字が残る |
| M5 | 仕上げ | S1〜S4 の実装。N1 の実機計測(未達なら profileinstaller 導入)と N2 の記録。release ビルド(R8 有効、署名はローカルの `keystore.properties`(Git 管理外)、なければ debug 署名)と debug ビルドの両方で動作確認。`docs/decisions.md` の整理 |

## 10. 横断の検収観点

- 回帰: マイルストーンを進める過程で、実装済みの要件の挙動を壊していないこと。単体テストは毎回全件通す。
- 通知アクセスが無効の状態で起動しても落ちないこと(F10 の帯が出るだけ)。
- 通知アクセスを無効化した直後(サービス停止後)に、UI が古い通知を残したまま固まらないこと(`onListenerDisconnected` で状態クリア、Flow の収集が止まる)。
- アンインストールの最中に通知が来てもクラッシュしないこと。再列挙と通知到着が合流する競合は `Mutex` か列挙差し替えの atomic 化で防ぐ。
- release ビルドでアプリ一覧に自分自身が出ないこと(HOME のみ)。release(R8 有効)で通知リスナーと JSON 保存が動くこと。
- OTP などの機密通知が「内容を非表示」になるのは仕様(6.4)であり、不具合として扱わない。

## 11. 決定事項

v0.2 で「要質問」だった項目はすべて次のとおり確定した。実装者は質問しない。

| # | 項目 | 決定 |
| --- | --- | --- |
| 1 | 命名 | 表示名は `Shinano Launcher`、applicationId は `dev.shinano.launcher`、ルートパッケージも `dev.shinano.launcher`。M0 から確定名で作る(仮名は使わない) |
| 2 | 索引の日本語対応 | なし。A〜Z 以外は `#`(6.5) |
| 3 | 視覚デザイン | 白背景・黒文字・装飾なし。暗色非対応。色は theme のみ(5.2 末尾) |
| 4 | 返信対象 | RemoteInput つき通知すべて(F9) |
| 5 | 配布形態 | 自分用 APK のみ。Play 公開しない |
| 7 | targetSdk 37 | v0.1 では 36 固定。引き上げは v0.2 以降 |
| 8 | 通知本文の折りたたみ | 展開時は最大3行で省略記号。全文表示はしない |
| 9 | お気に入り操作体系 | 長押しメニュー方式(5.2) |
| 10 | ドロワーを開く操作 | 右端スワイプ(`systemGestureExclusion`)と Home 上の左フリックの両対応(5.1) |
| 11 | N2 の数値目標 | 絶対目標は置かず、PSS を記録して劣化を監視(N2) |
| 12 | 件数バッジの定義 | フィルタ後のアクティブ通知数(6.4) |
| 13 | 並び替えの実装 | サードパーティ不使用。`detectDragGesturesAfterLongPress` 等で自前実装 |
| 14 | ラベル非表示オプション | 設定画面を持たないため v0.1 では作らない(F2 から削除) |

### v0.2 以降へ先送り

- ウィジェットホスト(AppWidgetHost)
- ひらがな索引
- お気に入り行のラベル非表示オプション(設定画面とあわせて)
- targetSdk 37 への引き上げ
- 暗色テーマ、テーマアイコン、仕事用プロファイル、通知の Dismiss

## 12. 参考

- [Niagara Launcher 公式](https://niagaralauncher.com/): 参照元製品
- [Qiita: 超シンプルなホームアプリを作る](https://qiita.com/ryo_mm2d/items/00326b0d8f088975fa0e): 日本語の入門連載(続編にウィジェット対応もある)
- [STORES Product Blog: 意外と知らないホームアプリの作り方](https://product.st.inc/entry/2025/06/25/115326): Manifest 宣言の丁寧な解説
- [AOSP Launcher3](https://android.googlesource.com/platform/packages/apps/Launcher3/): 実装の正本
- [NotificationListenerService リファレンス](https://developer.android.com/reference/android/service/notification/NotificationListenerService): 埋め込み通知の一次資料
- [Google Play の target API 要件](https://support.google.com/googleplay/android-developer/answer/11926878): targetSdk 36 の根拠
- [Compose BOM と各ライブラリの対応表](https://developer.android.com/develop/ui/compose/bom/bom-mapping): 第2節のバージョン確認元
- [Android Gradle plugin リリースノート](https://developer.android.com/build/releases/gradle-plugin): AGP / Gradle / JDK の要求

---

## 付録A. v0.2 からの変更点

### 名称

- アプリ名を Shinano Launcher、applicationId を `dev.shinano.launcher` に確定(仮名 `dev.temp.launcher` を廃止)。

### 未決事項の確定

- 第11節の「要質問」#9〜#12 と #1・#3・#7 をすべて決定し、「本書に未決事項はない」状態にした(第0節・第11節)。
- #13(並び替えを自前実装)、#14(ラベル非表示オプションを削除。設定画面がないため)を新規に決定した。

### ライブラリ・バージョン

- 第2節にバージョン表(2026-11-25 時点の最新安定版)と、版の解決規則(存在しない版・AGP が安定版でない場合のフォールバック、動的バージョン禁止)を追加した。
- material3 / Navigation / サードパーティ並び替えライブラリを使わないことを明記した。

### 精査で見つかった問題の反映

- 通知アクセスの「制限付き設定」(自分用 APK で通知アクセスがグレーアウトする場合の対処)を第7節と M3 の完了条件に追加した。
- Android 15 以降の機密通知(OTP)が伏せられる仕様を 6.4 と第10節に明記し、不具合扱いにしないことにした。
- S3「削除」に必要な `REQUEST_DELETE_PACKAGES` を権限として追加し、「通知アクセスのみ」の記述と整合させた。
- 通知の取り込み規則(対象外・本文の取り方・置換・上限・件数)を 6.4 に新設した。
- `Application` クラス(`LauncherApp`)を追加した。
- 通知リスナー切断時の `requestRebind`、返信の Action 選択規則・送信失敗時の挙動を追加した(6.2・6.3)。
- 索引の頭文字決定・並び順の規則を 6.5 に新設した。
- S2 の時刻更新・表記・時計起動 intent、`imePadding()`、アイコンの描画方針、release の署名・R8、単体テスト(N7)を追加した。
- ドロワーの細部(自動フォーカスなし、起動後は閉じる、IME アクション)と、お気に入り0件の空表示を決めた。
