# 実装上の判断記録

SPEC に書かれていない判断、および版の差し替えを 1 行ずつ記録する(何を・なぜ)。

## M0

- 版の確認: SPEC 第2.2節の全版(AGP 9.5.1(のち 9.5.2 に変更。下記)、Kotlin 2.4.20、Compose BOM 2026.11.01、activity-compose 1.13.0、lifecycle 2.11.1、core-ktx 1.19.1、datastore 1.3.0、coroutines 1.11.0、serialization 1.12.0、JUnit 4.13.2)が Google Maven / Maven Central に存在することを 2026-11-25 に確認した。AGP 9.5.1 は安定版として公開されているため、9.3.3 へのフォールバックはしない。差し替えなし。
- `org.jetbrains.kotlin.android` プラグインは追加していない(AGP 9 の Kotlin 組み込み方式。M0 のビルド要求はなし)。
- 依存は SPEC 第2.2節のものを M0 で全て宣言した。M1 以降で解決エラーが出ないよう、版の存在と解決を M0 で確認するため。
- ウィンドウテーマは `android:Theme.Material.Light.NoActionBar`(フレームワーク標準)にした。material 系のテーマ依存を持たず、白背景を起動直後から出すため。UI の色は `ui/theme/` の Compose 側に置く。
- `gradle/gradle-daemon-jvm.properties`(toolchainVersion=25)は Android Studio 生成のまま据え置いた。Gradle デーモン用で、SPEC の「ビルド JDK 17」(`kotlin { jvmToolchain(17) }`)とは別物のため。
- ランチャーアイコンは Android Studio 生成のものを仮置きのまま使う。SPEC に指定がないため。
- compileSdk を 36 → 37.1 に変更(targetSdk 36 は維持): SPEC 第2.2節の Compose 1.13.0 が 37.1、core-ktx 1.19.1・lifecycle 2.11.1 が 37 以上の compileSdk を要求し、36 ではビルドできないため。本人の指示(案A)による。実行時挙動は targetSdk で決まり変わらない。
- debug の推移依存に material3 1.5.0 が入る(`ui-tooling` 経由)。直接依存でもコード使用でもなく、release には含まれないため許容した。
- AGP を SPEC の 9.5.1 → 9.5.2 に変更: 本人の指示による。9.5.2 は Google Maven に存在する安定版(9.5.x のパッチ)で、`assembleDebug`・`assembleRelease`・実機の smoke-M0 が 9.5.2 で通ることを確認済み。Gradle 9.6.0 は据え置き。

## M1

- Manifest に `<queries>`(MAIN + LAUNCHER の intent)を追加: Android 11+ のパッケージ可視性により、宣言がないと `LauncherApps.getActivityList` が 3 件(Play Store・Settings・自分)しか返さなかったため(実機で確認)。権限ではなく、`QUERY_ALL_PACKAGES` は SPEC の権限制限に反するので使わない。
- 同一パッケージに起動口が複数あるアプリは 1 件にまとめた(`distinctBy packageName`、起動は先頭の口): `AppEntry` が packageName 単位で、6.5 の並び順の同値比較も packageName のため。
- M1 の Home は検証用に「全アプリの縦リスト(見出しなし、アルファベット順)」にした。M2 でお気に入りリスト+ドロワーに置き換える。
- `AppGrouping`(頭文字決定・並び順・グループ化・検索)と単体テストは M2 の対象だが、M1 の並び順に必要なため前倒しで実装した。
- アイコンキャッシュは LRU 64 件にした: SPEC は「表示中の項目分」としか定めておらず、画面に出る行数(約 17 行)に余裕を持たせるため。
- アプリ更新時のアイコン差し替えは M1 では扱わない(キャッシュは起動中保持。プロセス再起動で更新される)。
