import { createHash, timingSafeEqual } from "node:crypto";
import { createServer, type IncomingMessage, type Server, type ServerResponse } from "node:http";
import { StreamableHTTPServerTransport } from "@modelcontextprotocol/sdk/server/streamableHttp.js";
import { createMcpServer } from "./mcp.ts";
import {
  PACK_IMAGE_KEYS,
  approvalDecisionsBatchSchema,
  capturesSchema,
  describeInputIssues,
  measurementsBatchSchema,
  personaEventsSchema,
  reportSchema,
  type PackImageKey,
} from "./schema.ts";
import { InvalidImageError, type Store } from "./store.ts";

export interface Tokens {
  launcher: string;
  muse: string;
}

const MAX_BODY = 512 * 1024;
const MAX_CAPTURE_BODY = 768 * 1024;
const MAX_MCP_BODY = 16 * 1024 * 1024;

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

async function readJson(req: IncomingMessage, maxBytes = MAX_BODY): Promise<unknown> {
  const chunks: Buffer[] = [];
  let size = 0;
  for await (const chunk of req as AsyncIterable<Buffer>) {
    size += chunk.length;
    if (size > maxBytes) throw new HttpError(413, "too large");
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
    const parsedUrl = new URL(req.url ?? "/", "http://localhost");
    const path = parsedUrl.pathname;
    const route = `${req.method} ${path}`;
    if (route === "GET /health") return send(res, 200, { ok: true });

    const token = path === "/mcp" ? tokens.muse : path.startsWith("/v1/") ? tokens.launcher : null;
    if (token === null) throw new HttpError(404, "not found");
    if (!authorized(req, token)) return send(res, 401, { error: "unauthorized" }, { "www-authenticate": "Bearer" });

    if (path === "/mcp") {
      // 状態を持たない形なので、POST だけを受ける。表情 PNG 同梱の propose_pack に備え上限を分ける。
      if (req.method !== "POST") return send(res, 405, { error: "method not allowed" }, { allow: "POST" });
      const body = await readJson(req, MAX_MCP_BODY);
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
      // ランチャー用のキーでできるのは、メモ・共有アイテムを入れることだけ。読むのは Muse だけ。
      const body = capturesSchema.safeParse(await readJson(req, MAX_CAPTURE_BODY));
      if (!body.success) return send(res, 422, { error: "invalid captures", issues: describeInputIssues(body.error) });
      try {
        return send(res, 200, { accepted: await store.addCaptures(body.data.captures) });
      } catch (e) {
        if (e instanceof InvalidImageError) return send(res, 422, { error: "invalid image", issues: ["image_b64: invalid"] });
        throw e;
      }
    }
    if (route === "GET /v1/approvals") {
      const { items, content_hash } = await store.pendingApprovals();
      const etag = `"apr-${content_hash.slice(0, 16)}"`;
      return req.headers["if-none-match"] === etag ? send(res, 304, undefined, { etag }) : send(res, 200, { approvals: items }, { etag });
    }
    if (route === "POST /v1/approvals/decisions") {
      const body = approvalDecisionsBatchSchema.safeParse(await readJson(req));
      if (!body.success) return send(res, 422, { error: "invalid approval decisions", issues: describeInputIssues(body.error) });
      return send(res, 200, { accepted: await store.applyApprovalDecisions(body.data.decisions) });
    }
    if (route === "GET /v1/pack") {
      const stored = await store.pack();
      if (!stored) return send(res, 204);
      const etag = `"pack-${stored.pack.version}-${stored.manifest.pack_sha256.slice(0, 16)}"`;
      return req.headers["if-none-match"] === etag ? send(res, 304, undefined, { etag }) : send(res, 200, stored, { etag });
    }
    if (req.method === "GET" && path.startsWith("/v1/pack/expressions/")) {
      const rawName = path.slice("/v1/pack/expressions/".length).replace(/\.png$/, "");
      if (!(PACK_IMAGE_KEYS as readonly string[]).includes(rawName)) throw new HttpError(404, "not found");
      const versionParam = parsedUrl.searchParams.get("version");
      const version = versionParam && /^\d+$/.test(versionParam) ? Number(versionParam) : undefined;
      const expr = await store.packExpression(rawName as PackImageKey, version);
      if (!expr) throw new HttpError(404, "not found");
      res.writeHead(200, {
        "cache-control": "no-store",
        "content-type": "image/png",
        "x-content-sha256": expr.sha256,
      });
      res.end(expr.bytes);
      return;
    }
    if (route === "POST /v1/persona-events") {
      const events = personaEventsSchema.safeParse(await readJson(req));
      if (!events.success) return send(res, 422, { error: "invalid persona events", issues: describeInputIssues(events.error) });
      await store.addPersonaEvents(events.data);
      return send(res, 204);
    }
    if (route === "GET /v1/briefing") {
      const briefing = await store.briefing();
      if (!briefing) return send(res, 204);
      const etag = `"briefing-${briefing.version}-${briefing.content_hash.slice(0, 16)}"`;
      return req.headers["if-none-match"] === etag ? send(res, 304, undefined, { etag }) : send(res, 200, briefing, { etag });
    }
    if (route === "GET /v1/playbook") {
      const stored = await store.playbook();
      if (!stored) return send(res, 204);
      const etag = `"playbook-${stored.playbook.version}-${stored.manifest.playbook_sha256.slice(0, 16)}"`;
      return req.headers["if-none-match"] === etag ? send(res, 304, undefined, { etag }) : send(res, 200, stored, { etag });
    }
    if (route === "POST /v1/measurements") {
      const body = measurementsBatchSchema.safeParse(await readJson(req, 64 * 1024));
      if (!body.success) return send(res, 422, { error: "invalid measurements", issues: describeInputIssues(body.error) });
      return send(res, 200, { accepted: await store.addMeasurements(body.data.measurements) });
    }
    if (route === "GET /v1/measurement-policy") {
      const pol = await store.measurementPolicy();
      if (!pol) return send(res, 204);
      const etag = `"mpol-${pol.version}-${pol.content_hash.slice(0, 16)}"`;
      return req.headers["if-none-match"] === etag ? send(res, 304, undefined, { etag }) : send(res, 200, pol, { etag });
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
