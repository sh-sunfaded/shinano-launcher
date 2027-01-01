# Shinano Launcher 仕様書 追加分: ミニ咲季統合 (ENG-12〜ENG-17)

Linear の寄稿(ENG-12 設計書 v0.1、ENG-13 M1、ENG-14 M2、ENG-15 M3、ENG-16 M4、ENG-17 台詞パック v1＋表情素材)を実装に落とした正本。

## 1. 方針と隔離

- **反射は端末・判断は本体・承認はプロデューサー**: 端末内のミニ咲季は決定的なスクリプト・状態機械で即時に動き、LLM 起動やネットワークを待たない。
- **縛らない設計**: 強制・遮断・凍結・ロック系は採用せず、提案・催促・先回り・記録のみを行う。
- **独立モジュール隔離(`dev.shinano.launcher.minisaki`)**:
  - ホーム初回描画後に遅延起動(`startAfterFirstFrame`)。
  - 連続 3 回の起動失敗で自動無効化(`SafeModeGuard`)。設定画面から手動解除できる。
  - 専用 `CoroutineScope`(`SupervisorJob` + `CoroutineExceptionHandler` + `limitedParallelism(2)`)で隔離し、UI へは不変の `StateFlow<MiniSakiUiState>` のみ公開する。
  - キルスイッチ(`MiniSakiConfig.enabled`、既定オフ)で即時停止・再開できる。
  - 既存の `LauncherNotificationListener` に相乗りし、新規 Foreground Service は立てない。

## 2. M1 基盤 & ENG-17 台詞パック v1＋表情素材 (ENG-13 / ENG-17)

- 状態機械(`MiniSakiStateMachine`): 時刻帯(7 種)・充電・画面・自宅/外出(二値)・活動フェーズ(5 種)・未配信通知件数・クールダウン表を純粋関数で遷移する。
- 台詞パック(`mini_saki_pack_v1`): 必須 13 スロット(`wake_up`, `morning`, `noon`, `afternoon`, `evening`, `sleep`, `charging`, `notif_pile`, `focus`, `praise`, `gentle_scold`, `depart`, `homecoming`)× 各 8 本以上(内蔵フォールバック 104 本)、重み付きランダム＋クールダウン選択。
- 表情素材 8 種(`normal`, `victory`, `competitive`, `sleepy`, `shy`, `smug`, `frustrated`, `scold`): 同期 PNG を優先表示し、未同期時はユーザー画像または 8 表情の自前ベクターアバターへフォールバック。
- 厳格検証(`DialoguePackValidator`): 承認時とロード時の両方で JSON スキーマ・スロット下限・文字数・URL 禁止・`manifest.json` の SHA-256 を検証し、異常時は内蔵フォールバックへ切り戻す。

## 3. M2 感知と入力 (ENG-14)

- **起床/就寝**: 二条件 AND(`充電解除 + 30分以内アンロック`、`夜間充電 + 15分以上画面OFF継続`)＋クールダウン。誤検知には「直前の検知が違う」(wrong 印)で学習材料化できる。
- **帰宅/外出**: Wi-Fi SSID・背景位置情報を使わず、`ConnectivityManager` の Wi-Fi 変化時にユーザーが指定した自宅ネットワーク上の疎通先(TCP/HTTP)へ単発確認して二値判定する。
- **通話終了キャプチャ**: `LauncherNotificationListener` で通話通知の出現→消去(5 秒以上)を検知し、通話メモ用のクイックキャプチャ通知を出す。
- **スクショ仕分けバブル**: オプトイン(`READ_MEDIA_IMAGES`)で新規スクショを検知し、ホーム上に「メモ保存 / あとで見る / スルー」バブルを出す。
- **共有ターゲット「咲季に送る」**: `ACTION_SEND`(`text/plain`)を受け取る `ShareCaptureActivity` からワンタップで `CaptureStore` → Muse へ送信する。

## 4. M3 同期と見張り (ENG-15 / ENG-17)

- **MCP サーバ拡張(`mcp-server`)**:
  - `GET /v1/pack`・`GET /v1/pack/expressions/:name` / MCP `propose_pack`・`get_pack`・`list_pack_versions`
  - `POST /v1/persona-events` / MCP `get_persona_events`(件数・種別・wrong 印・ストリークのみ。生データ拒否)
  - `GET /v1/briefing` / MCP `set_briefing`・`get_briefing`(今日の勝負どころ最大 3 件・週の勝負・復習カード)
- **差分承認**: 受信したパックは `pending/` へ隔離し、設定画面でスロットごとの差分を確認して「適用 / 適用しない / 戻す」を選べる。
- **バッテリー保証アラート**: 低残量・就寝前/出発前の充電忘れを非強制リマインド。
- **VIP 返信漏れ追跡**: 登録 VIP からの会話通知を追跡し、指定分数未確認ならリマインド(アプリ起動・通知操作で自動解除)。
- **夜間 DND + VIP 貫通**: おやすみ時間・DND 中でも登録 VIP の会話通知は `URGENT` チャンネルで貫通させる。

## 5. M4 先回りと密着 (ENG-16)

- **予定 5 分前プレフライト**: オプトイン(`READ_CALENDAR`)で直近予定を読み、オンライン/外出に応じた準備チェックリストをホームと通知へ出す。
- **出発デッドライン催促(単発測位)**: 外出予定の直前のみ `ACCESS_COARSE_LOCATION` で単発測位し、座標はメモリ上で移動時間見積もりに使い切って即破棄(常時追跡・ジオフェンス・背景位置情報なし)。
- **NFC フェーズ切替**: `shinano://phase/<phase>` の NDEF タグまたは登録済み UID でフェーズ切替(Suica 等の無関係なタグを邪魔しない)。
- **週の勝負・ストリーク**: 早起き・早寝・勝負どころ達成の連続日数を端末内で数え、カードに反映する。
- **復習カード**: 間隔反復(もう一度/できた/余裕)で復習できるシートをホームから開ける。
- **端末酷使スコア休憩提案**: 連続点灯・アンロック頻度・深夜時間帯・任意 UsageStats から 0〜100 スコアを算出し、しきい値超過で休憩を提案する(ロックなし)。
- **休眠アプリ監査**: `LauncherApps` と使用履歴から指定日数以上未使用のアプリを列挙し、非表示・アンインストール・残すを選べる。

## 6. M5〜M11 ミニ咲季自律化 (ENG-18〜ENG-24)

- **M5 行動パック基盤 (ENG-18)**:
  - `mini_saki_playbook_v1` 形式（トリガー × 条件 × 行動列 × 予算上限 × 失敗時代替 × 報告）。
  - 自律段階を **A0〜A3** とし、端末側の許可リスト（`AllowedActions`）を正本とする。未知行動・ポーリング許可・予算超過・**A3 行動（送信/削除/購入/契約）**は検証で必ず拒否する。
  - 承認時・ロード時の二重検証＋SHA-256 マニフェスト照合。検証失敗時は前版または内蔵最小パック（7 ルーチン・25 ステップ）へ切り戻す。
- **M6 ルーチン実行 (ENG-19)**:
  - 介入予算（表に出る介入 1 日最大 5 回、A2 承認 1 日最大 3 回まで束ねる、期待利益 − 割り込みコスト、再提示クールダウン、静かな時間）。
  - 単一実行キュー＋優先度・冪等キー・ステップ状態の SQLite 永続化とクラッシュ後再開・失敗時の再試行→代替行動→切り戻し・provenance 付き行動ログと「なんでそうしたの？」理由 1 行・結果 1 行 UI。
- **M7 仕分けと準備 (ENG-20)**:
  - キャプチャ/スクショ仕分け下書き（A0）と 1 タップ A2 承認（`memoId` による二重作成防止、本文はデータ隔離）。
  - VIP 返信下書き（A0 準備・コピー/アプリ起動のみ、送信は A3 禁止）。
  - 夜の棚卸し下書き（今日の達成数・継続日数・明日の勝負どころ候補最大 3 件）。
- **M8 学習と例外処理 (ENG-21)**:
  - ルーチン別の成功/回復/失敗/承認/却下/あとで/wrong 履歴を蓄積し、ルーチンごとに信頼を昇降格（A0/A1 開始、最大 A2、A3 禁止）。
  - 却下したパック版・ハッシュ・提案キー・オフにした計測カテゴリを記憶し再提案しない。Golden Replay で候補パックの予算回帰を確認できる。
- **M9 実測回収基盤 (ENG-22)**:
  - `mini_saki_measurement_v1` 固定スキーマ（D0 運用実測・D1 生活集計・D2 端末実測は初回ポリシーから既定有効、**D3 生データは収集禁止・端末/サーバ双方で拒否**）。
  - 初回確認バナーで D0〜D2 を明示し、カテゴリ別 OFF（再提案しない）・送信前プレビュー・1 タップ全削除に対応。冪等キー（日付×カテゴリ×版）で二重計上を防止。
- **M10 実測分析ループ (ENG-23)**:
  - `mcp-server` に決定的週次集計エンジン（`analytics.ts` / `npm run analyze` / MCP `get_weekly_report`）を実装。L2 私的情報としてローカルで週次レポート・異常検知・前後比較・較正ヒントを出力する。
- **M11 バッテリー効率 (ENG-24)**:
  - ポーリングループを廃止し、イベント駆動（画面 ON / ホーム復帰 / 充電 / 電池変化 / 通知）＋デバウンスに統一。
  - 低電池縮退: 20% 以下で間隔 3 倍＋自動送信停止、10% 以下で緊急以外停止。送信バッチは 1 日最大 4 回・充電中＋Wi-Fi 優先、通知リスナーにハッシュ重複排除を導入し、消費増分 1%/日未満を D0 で自己実測する。

## 咲季に投げる箱拡張 (ENG-25〜ENG-27 / M27a〜M27c)

- **M27a 共有シート入口＋意図チップ (ENG-25)**
  - 他アプリから `ACTION_SEND`(`text/plain`)で「咲季に投げる」へテキスト・URL を投入できる(新規権限なし)。
  - 任意の意図チップ(`やって` / `覚えて` / `返信考えて` / `あとで`)を付けられる(押さなくてもよい)。
  - キャプチャ封筒は `id`(冪等キー)・`kind`(`text` / `url` / `image`)・`text`/`body`・`intent_hint`(任意)・`created_at`(epoch millis)。`source` は既定で送らない。
  - 端末 SQLite へ即保存し、送信は後追い。サーバ受領確認(`accepted`)後に端末控えを消す既存順序を維持する(オフライン対応)。
- **M27b 承認キュー (ENG-26)**
  - 状態遷移: `inbox` → `triaged` → `awaiting_approval` → `approved` / `rejected` → `executed` → `acked`。
  - MCP `propose_triage` / `get_approval_queue` / `mark_approval_executed` とランチャー API `GET /v1/approvals`・`POST /v1/approvals/decisions` を追加。
  - スマホの承認カードでミニ咲季の表情と一言つきで **承認 / 修正 / 破棄** を 1 タップ決定。Linear 作成・予定変更・返信下書き等の A3 相当は毎回確認必須。
  - 既定では介入予算(表出 5 回/日・承認 3 回/日)内で夜の棚卸しに束ね、急ぎ(`urgent=true`)だけ即時表出。
  - 承認したものだけ `mark_approval_executed` で実行確定でき、二重実行および却下案の再提案をサーバ側・端末側双方で拒否する。承認率と `wrong` は D0 実測へ自動集計する。
- **M27c 画像共有 (ENG-27)**
  - `ACTION_SEND`(`image/*`)経由の明示共有のみ(新規権限なし・スクショ自動監視なし)。
  - 端末側で長辺 1280px 以下・上限 300KB の JPEG へ再圧縮し **EXIF(GPS 等の D3 情報)を完全除去**。
  - 保持期限: 未処理画像は最大 **3 日(72 時間)**、仕分け後(`ack_captures`)は画像バイナリを **即時削除**。
  - 画像内テキストの読み取りは第三者 OCR へ送らず、プロデューサー管理下の `shinano-mcp` 経由で本体の花海咲季が `get_capture_image` で直接読み取る。
- **共有シート専用アイコン（ENG-29）**
  - Muse 連携の台詞パック同期（`propose_pack` の任意 `expressions.share_icon`、または既存の `expressions.normal`）で端末へ承認適用された顔 PNG を、Android Sharing Shortcuts（Direct Share: `res/xml/shortcuts.xml` + `ShareShortcutPublisher`）へ自動公開し、Firefox 等の共有シート最上段に「咲季に投げる」として表示する（再ビルド不要・新規権限なし・公開リポジトリへの公式画像混入なし）。
  - 優先順位: `pack.share_icon` → `pack.normal` → ユーザー設定の `normal` 表情 → ペルソナ画像 → `@mipmap/ic_share_saki` フォールバック（ビルド時のローカル素材上書きにも対応）。
