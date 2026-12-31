import assert from "node:assert/strict";
import { mkdtemp, rm } from "node:fs/promises";
import type { AddressInfo } from "node:net";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { after, beforeEach, test } from "node:test";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { StreamableHTTPClientTransport } from "@modelcontextprotocol/sdk/client/streamableHttp.js";
import { createApp } from "../src/app.ts";
import { Store } from "../src/store.ts";

const tokens = { launcher: "l".repeat(32), muse: "m".repeat(32) };
let dir: string;
let base: string;
let server: ReturnType<typeof createApp>;

async function start() {
  server = createApp(await Store.open(dir), tokens);
  await new Promise<void>((r) => server.listen(0, "127.0.0.1", r));
  base = `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
}
async function stop() {
  server.closeAllConnections();
  await new Promise((r) => server.close(r));
}
beforeEach(async () => {
  if (server?.listening) await stop();
  if (dir) await rm(dir, { recursive: true });
  dir = await mkdtemp(join(tmpdir(), "shinano-mcp-"));
  await start();
});
after(async () => {
  await stop();
  await rm(dir, { recursive: true });
});

const launcher = (path: string, init: RequestInit = {}, token = tokens.launcher) =>
  fetch(base + path, { ...init, headers: { authorization: `Bearer ${token}`, ...init.headers } });

async function muse<T>(use: (call: (name: string, args?: object) => Promise<{ error: boolean; text: string }>, client: Client) => Promise<T>) {
  const client = new Client({ name: "test", version: "1" });
  await client.connect(
    new StreamableHTTPClientTransport(new URL(`${base}/mcp`), { requestInit: { headers: { authorization: `Bearer ${tokens.muse}` } } }) as Parameters<Client["connect"]>[0],
  );
  try {
    return await use(async (name, args = {}) => {
      const r = await client.callTool({ name, arguments: args as Record<string, unknown> });
      return { error: r.isError === true, text: (r.content as { text: string }[])[0]?.text ?? "" };
    }, client);
  } finally {
    await client.close();
  }
}

const rule = { id: "stamina", package: "com.example.game", textContains: "スタミナ", lane: "REPLACE", templateId: "stamina", reason: "毎日届くため" };
const proposal = {
  base_version: 0,
  note: "スタミナ回復を言い換える",
  rules: [rule],
  templates: [{ id: "stamina", variants: ["{app}からよ。{text}"] }],
};
const report = {
  schema_version: 1,
  generated_at: "2026-12-31T00:00:00Z",
  period_days: 7,
  applied_version: null,
  apps: [{ package: "com.example.game", total: 5, wrong: 1, reasons: { GAME: 5 }, candidates: { REPLACE: 5 } }],
};
const postReport = (body: unknown) => launcher("/v1/reports", { method: "POST", body: JSON.stringify(body) });

test("keys are required and not interchangeable", async () => {
  assert.equal((await fetch(`${base}/v1/policy`)).status, 401);
  assert.equal((await launcher("/v1/policy", {}, tokens.muse)).status, 401);
  assert.equal((await launcher("/mcp", { method: "POST", body: "{}" })).status, 401);
  assert.equal((await launcher("/v1/policy", {}, "")).status, 401);
  assert.equal((await fetch(`${base}/healthz`)).status, 200);
  assert.equal((await fetch(`${base}/other`)).status, 404);
});

test("a proposal reaches the launcher, with an ETag, and survives a restart", async () => {
  assert.equal((await launcher("/v1/policy")).status, 204);
  await muse(async (call, client) => {
    assert.deepEqual((await client.listTools()).tools.map((t) => t.name).sort(), ["get_policy", "get_reports", "list_policy_versions", "propose_policy"]);
    assert.equal(JSON.parse((await call("get_policy")).text).version, 0);
    assert.equal(JSON.parse((await call("propose_policy", proposal)).text).version, 1);
  });
  await stop();
  await start();
  const res = await launcher("/v1/policy");
  const policy = (await res.json()) as { version: number; content: { rules: { priority: number }[] } };
  assert.equal(policy.version, 1);
  assert.equal(policy.content.rules[0]?.priority, 100);
  assert.equal((await launcher("/v1/policy", { headers: { "if-none-match": res.headers.get("etag")! } })).status, 304);
});

test("an outdated base_version is refused and old versions stay readable", async () => {
  await muse(async (call) => {
    await call("propose_policy", proposal);
    const stale = await call("propose_policy", proposal);
    assert.ok(stale.error && stale.text.includes("latest version is 1"), stale.text);
    await call("propose_policy", { ...proposal, base_version: 1, rules: [], templates: [] });
    assert.deepEqual(JSON.parse((await call("list_policy_versions")).text), [2, 1]);
    assert.equal(JSON.parse((await call("get_policy", { version: 1 })).text).content.rules.length, 1);
    assert.ok((await call("get_policy", { version: 9 })).error);
  });
});

test("simultaneous proposals cannot overwrite each other", async () => {
  await muse(async (call) => {
    const results = await Promise.all([1, 2, 3].map(() => call("propose_policy", proposal)));
    assert.equal(results.filter((r) => !r.error).length, 1);
  });
});

test("invalid policies are refused", async () => {
  const bad: [string, object][] = [
    ["unknown lane", { rules: [{ ...rule, lane: "DELETE" }] }],
    ["unknown field", { rules: [{ ...rule, overrideHardRule: true }] }],
    ["missing template", { templates: [] }],
    ["REPLACE without template", { rules: [{ ...rule, templateId: undefined }] }],
    ["duplicate rule", { rules: [rule, rule] }],
    ["not a package", { rules: [{ ...rule, package: "*" }] }],
    ["unknown slot", { templates: [{ id: "stamina", variants: ["{sender}"] }] }],
    ["invented number", { templates: [{ id: "stamina", variants: ["あと5分よ"] }] }],
    ["URL", { templates: [{ id: "stamina", variants: ["https://example.com"] }] }],
  ];
  await muse(async (call) => {
    for (const [name, change] of bad) assert.ok((await call("propose_policy", { ...proposal, ...change })).error, name);
    assert.deepEqual(JSON.parse((await call("list_policy_versions")).text), []);
  });
});

test("reports reach Muse, newest first", async () => {
  assert.equal((await postReport(report)).status, 204);
  assert.equal((await postReport({ ...report, period_days: 1 })).status, 204);
  await muse(async (call) => {
    const all = JSON.parse((await call("get_reports")).text);
    assert.deepEqual(all.map((r: { period_days: number }) => r.period_days), [1, 7]);
    assert.equal(JSON.parse((await call("get_reports", { limit: 1 })).text).length, 1);
  });
});

test("reports cannot carry notification text, and errors do not echo it", async () => {
  const app = report.apps[0]!;
  const secret = "認証コードは 123456";
  for (const body of [
    { ...report, title: secret },
    { ...report, apps: [{ ...app, text: secret }] },
    { ...report, apps: [{ ...app, package: secret }] },
    { ...report, apps: [{ ...app, reasons: { [secret]: 1 } }] },
    { ...report, rejected: [{ version: 1, code: secret }] },
  ]) {
    const res = await postReport(body);
    assert.equal(res.status, 422);
    assert.ok(!(await res.text()).includes("123456"));
  }
});

test("broken and oversized bodies are refused", async () => {
  assert.equal((await launcher("/v1/reports", { method: "POST", body: "{" })).status, 400);
  assert.equal((await launcher("/v1/reports", { method: "POST", body: "x".repeat(600 * 1024) })).status, 413);
});
