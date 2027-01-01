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
