# Shinano MCP サーバ

Shinano Launcher の「通知の編集長」と Muse をつなぐ小さなサーバ。仕様は `docs/SPEC-M18.md` の第9節。
**ランチャー側の接続(M22)はまだない。** 今つながるのは Muse だけで、集計は届かない。

| 口 | 使う側 | キー |
|---|---|---|
| `/mcp`(MCP Streamable HTTP) | Muse | `MUSE_TOKEN` |
| `GET /v1/policy`・`POST /v1/reports` | ランチャー | `LAUNCHER_TOKEN` |
| `GET /healthz` | 死活の確認 | なし |

MCP の道具: `get_reports`(集計)、`get_policy`・`list_policy_versions`(方針)、`propose_policy`(改訂案の登録)。
登録しただけでは何も変わらない。適用は、ランチャーの画面で本人が承認してから。

## 手元で動かす

Node.js 22.18 以上が必要。

```
cd mcp-server
npm ci
cp .env.example .env    # キーを 2 つ入れる(openssl rand -hex 32 を 2 回)
node --env-file=.env src/main.ts
```

確認: `npm test`(試験)、`npm run typecheck`(型)。

## 公開する

- **HTTPS が必須**。サーバ自身は HTTP なので、HTTPS を受け持つサービスかリバースプロキシの後ろに置く。
- 保存先(`DATA_DIR`。Docker では `/data`)は**消えないディスク**にする。台数は 1 台。関数型のサービス(呼び出しごとに消えるもの)では動かない。
- `docker build -t shinano-mcp mcp-server`。キーは環境変数で渡し、リポジトリに入れない。

## Muse につなぐ

カスタムコネクタに次を設定する。

- URL: `https://<サーバ>/mcp`
- 認証: `Authorization: Bearer <MUSE_TOKEN>`

キーを替えるときは、環境変数を変えて再起動する。
