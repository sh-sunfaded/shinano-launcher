import { createHash, timingSafeEqual } from "node:crypto";
import { createServer, type IncomingMessage, type Server, type ServerResponse } from "node:http";
import { StreamableHTTPServerTransport } from "@modelcontextprotocol/sdk/server/streamableHttp.js";
import { createMcpServer } from "./mcp.ts";
import { capturesSchema, describeInputIssues, reportSchema } from "./schema.ts";
import type { Store } from "./store.ts";

export interface Tokens {
  launcher: string;
  muse: string;
}

const MAX_BODY = 512 * 1024;

class HttpError extends Error {
  readonly status: number;
  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

const digest = (s: string) => createHash("sha256").update(s).digest();

function authorized(req: IncomingMessage, token: string): boolean {
  const given = /^Bearer +(\S+)$/i.exec(req.headers.authorization ?? "")?.[1];
  return given !== undefined && timingSafeEqual(digest(given), digest(token));
}

function send(res: ServerResponse, status: number, body?: unknown, headers: Record<string, string> = {}): void {
  const text = body === undefined ? undefined : JSON.stringify(body);
  res.writeHead(status, { "cache-control": "no-store", ...(text ? { "content-type": "application/json" } : {}), ...headers });
  res.end(text);
}

async function readJson(req: IncomingMessage): Promise<unknown> {
  const chunks: Buffer[] = [];
  let size = 0;
  for await (const chunk of req as AsyncIterable<Buffer>) {
    size += chunk.length;
    if (size > MAX_BODY) throw new HttpError(413, "too large");
    chunks.push(chunk);
  }
  try {
    return JSON.parse(Buffer.concat(chunks).toString("utf8"));
  } catch {
    throw new HttpError(400, "not JSON");
  }
}

/** ランチャー用の `/v1/*` と、Muse 用の `/mcp`。それぞれ別のキーで守る。 */
export function createApp(store: Store, tokens: Tokens): Server {
  async function handle(req: IncomingMessage, res: ServerResponse): Promise<void> {
    const path = new URL(req.url ?? "/", "http://localhost").pathname;
    const route = `${req.method} ${path}`;
    if (route === "GET /health") return send(res, 200, { ok: true });

    const token = path === "/mcp" ? tokens.muse : path.startsWith("/v1/") ? tokens.launcher : null;
    if (token === null) throw new HttpError(404, "not found");
    if (!authorized(req, token)) return send(res, 401, { error: "unauthorized" }, { "www-authenticate": "Bearer" });

    if (path === "/mcp") {
      // 状態を持たない形なので、POST だけを受ける。
      if (req.method !== "POST") return send(res, 405, { error: "method not allowed" }, { allow: "POST" });
      const body = await readJson(req);
      const mcp = createMcpServer(store);
      const transport = new StreamableHTTPServerTransport({ sessionIdGenerator: undefined, enableJsonResponse: true });
      res.on("close", () => void mcp.close());
      await mcp.connect(transport as Parameters<typeof mcp.connect>[0]);
      return transport.handleRequest(req, res, body);
    }
    if (route === "GET /v1/policy") {
      const policy = await store.policy();
      if (!policy) return send(res, 204);
      const etag = `"${policy.version}-${policy.content_hash.slice(0, 16)}"`;
      return req.headers["if-none-match"] === etag ? send(res, 304, undefined, { etag }) : send(res, 200, policy, { etag });
    }
    if (route === "POST /v1/reports") {
      const report = reportSchema.safeParse(await readJson(req));
      if (!report.success) return send(res, 422, { error: "invalid report", issues: describeInputIssues(report.error) });
      await store.addReport(report.data);
      return send(res, 204);
    }
    if (route === "POST /v1/captures") {
      // ランチャー用のキーでできるのは、メモを入れることだけ。読むのは Muse だけ。
      const body = capturesSchema.safeParse(await readJson(req));
      if (!body.success) return send(res, 422, { error: "invalid captures", issues: describeInputIssues(body.error) });
      return send(res, 200, { accepted: await store.addCaptures(body.data.captures) });
    }
    throw new HttpError(404, "not found");
  }

  return createServer((req, res) => {
    handle(req, res).catch((e: unknown) => {
      const status = e instanceof HttpError ? e.status : 500;
      // 中身(本文・キー)はログに出さない。
      if (status === 500) console.error("request failed:", e instanceof Error ? `${e.name}: ${e.message}` : "unknown error");
      if (res.headersSent) return void res.end();
      send(res, status, { error: e instanceof HttpError ? e.message : "internal error" }, status === 413 ? { connection: "close" } : {});
    });
  });
}
