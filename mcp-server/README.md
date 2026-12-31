# Shinano MCP サーバ

Shinano Launcher の「通知の管理」とメモを、Muse とつなぐ小さなサーバ。仕様は `docs/SPEC-M18.md` の第9節と `docs/SPEC-M26.md`。
ランチャーは、「ホームの設定」→「通知の管理」→「Muse 連携」 に、このサーバの URL と `LAUNCHER_TOKEN` を入れるとつながる。

| 口 | 使う側 | キー |
|---|---|---|
| `/mcp`(MCP Streamable HTTP) | Muse | `MUSE_TOKEN` |
| `GET /v1/policy`・`POST /v1/reports`・`POST /v1/captures` | ランチャー | `LAUNCHER_TOKEN` |
| `GET /health` | 死活の確認 | なし |

MCP の道具: `get_reports`(集計)、`get_policy`・`list_policy_versions`(方針)、`propose_policy`(改訂案の登録)、`get_captures`・`ack_captures`(メモの読み取りと、仕分けの記録)。
方針は、登録しただけでは何も変わらない。適用は、ランチャーの画面で本人が承認してから。

## 手元で動かす

Node.js 22.18 以上が必要。

```
cd mcp-server
npm ci
cp .env.example .env    # キーを 2 つ入れる(openssl rand -hex 32 を 2 回)
node --env-file=.env src/main.ts
```

確認: `npm test`(試験)、`npm run typecheck`(型)。

## 公開する(Google Cloud Run)

1. [Cloud Shell](https://shell.cloud.google.com/) を開く(ログイン済みで、必要な道具も入っている)。プロジェクトの課金が有効で、自分がオーナーであること。
2. このリポジトリを取得し、次を実行する。作るものを表示してから確認を求める。

```
cd mcp-server
./deploy-gcp.sh <プロジェクトID>
```

3. 最後に、Muse に設定する URL と、キーを表示するコマンドが出る。

- 更新するときも同じコマンド。キーとデータはそのまま残る。
- メモは、仕分けてから 7 日、仕分けないまま 30 日で消える。写しが残らないよう、バケットの「削除(復元可能)」はオフにする(方針と集計も、消すと戻せない)。
- 使わない間は 0 台になる。最初の 1 回の応答は少し遅い。
- `allUsers` を禁止する組織のポリシーがあると、公開の段階で失敗する。
- やめるとき: `gcloud run services delete shinano-mcp --region=asia-northeast1`。データを消すには、バケット `<プロジェクトID>-shinano-mcp` も消す。

ほかの場所に置く場合: HTTPS を受け持つものの後ろに置き、`DATA_DIR`(Docker では `/data`)を消えないディスクにして、1 台で動かす。

## Muse につなぐ

カスタムコネクタに次を設定する。

- URL: `https://<サーバ>/mcp`
- 認証: `Authorization: Bearer <MUSE_TOKEN>`

キーを替えるとき(GCP): 新しい版を足して、もう一度公開する。古いキーは、入れ替わった時点で使えなくなる。

```
openssl rand -hex 32 | tr -d '\n' | gcloud secrets versions add shinano-muse-token --data-file=-
./deploy-gcp.sh <プロジェクトID>
```

Muse に役割と方針の書き方を伝える書類は [docs/muse-guide.md](../docs/muse-guide.md)。
