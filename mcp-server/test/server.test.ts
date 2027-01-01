import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { mkdtemp, readFile, readdir, rm, stat, writeFile } from "node:fs/promises";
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
  assert.equal((await fetch(`${base}/health`)).status, 200);
  assert.equal((await fetch(`${base}/other`)).status, 404);
});

test("a proposal reaches the launcher, with an ETag, and survives a restart", async () => {
  assert.equal((await launcher("/v1/policy")).status, 204);
  await muse(async (call, client) => {
    assert.deepEqual(
      (await client.listTools()).tools.map((t) => t.name).sort(),
      [
        "ack_captures",
        "get_briefing",
        "get_captures",
        "get_pack",
        "get_persona_events",
        "get_policy",
        "get_reports",
        "list_pack_versions",
        "list_policy_versions",
        "propose_pack",
        "propose_policy",
        "set_briefing",
      ],
    );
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

const memo = (text: string, id: string = randomUUID()) => ({ id, text, created_at: 1_798_700_000_000 });
const postMemos = (captures: unknown, token = tokens.launcher) => launcher("/v1/captures", { method: "POST", body: JSON.stringify({ captures }) }, token);
const accepted = async (res: Response) => ((await res.json()) as { accepted: string[] }).accepted;

test("memos: resending is harmless, and sorting takes them off the list", async () => {
  const [a, b] = [memo("牛乳を買う"), memo("1 行目\n2 行目")];
  assert.deepEqual(await accepted(await postMemos([a])), [a.id]);
  // もう届いているものも accepted に入る(端末は、入っているものだけを消すため)。同じ id が 1 回の中で重なってもよい。
  assert.deepEqual(await accepted(await postMemos([a, b, b])), [a.id, b.id]);
  await muse(async (call) => {
    const list = JSON.parse((await call("get_captures")).text);
    assert.equal(list.waiting, 2);
    assert.deepEqual(list.captures.map((c: { text: string }) => c.text), [a.text, b.text]);
    assert.equal(list.captures[0].created_at, new Date(a.created_at).toISOString());
    assert.equal(JSON.parse((await call("get_captures", { limit: 1 })).text).captures.length, 1);
    const other = randomUUID();
    const ack = { items: [{ id: a.id, disposition: "task" }, { id: other, disposition: "note" }] };
    assert.deepEqual(JSON.parse((await call("ack_captures", ack)).text), { acked: [a.id], unknown: [other] });
    assert.deepEqual(JSON.parse((await call("ack_captures", ack)).text).acked, [a.id]);
    assert.ok((await call("ack_captures", { items: [{ id: b.id, disposition: "delete" }] })).error);
    assert.deepEqual(await accepted(await postMemos([a])), [a.id]);
    assert.deepEqual(JSON.parse((await call("get_captures")).text).captures.map((c: { id: string }) => c.id), [b.id]);
  });
});

test("memos: the launcher can only add, and Muse can only read and sort", async () => {
  assert.equal((await fetch(`${base}/v1/captures`, { method: "POST", body: "{}" })).status, 401);
  assert.equal((await postMemos([memo("x")], tokens.muse)).status, 401);
  assert.equal((await launcher("/v1/captures")).status, 404);
});

test("memos: bad input is refused without repeating it", async () => {
  const secret = "ひみつの本文";
  for (const bad of [
    [{ ...memo("x"), [secret]: 1 }],
    [memo(secret, "not-a-uuid")],
    [memo(secret + "あ".repeat(2000))],
    [memo(" \n")],
    [memo("")],
    [{ ...memo(secret), created_at: "2026-12-31T00:00:00Z" }],
    [{ ...memo(secret), created_at: 1.5 }],
    Array.from({ length: 31 }, () => memo(secret)),
    [],
  ]) {
    const res = await postMemos(bad);
    assert.equal(res.status, 422);
    assert.ok(!(await res.text()).includes(secret));
  }
  assert.equal((await postMemos([memo("あ".repeat(2000))])).status, 200);
});

test("memos: a broken file is not quoted in the log", async (t) => {
  const log = t.mock.method(console, "error", () => {});
  await writeFile(join(dir, "captures.json"), "ひみつの本文");
  assert.equal((await postMemos([memo("x")])).status, 500);
  assert.equal(log.mock.callCount(), 1);
  assert.ok(!JSON.stringify(log.mock.calls[0]?.arguments).includes("ひみつ"));
});

test("memos: simultaneous writes keep everything, in a private file", async () => {
  const memos = Array.from({ length: 40 }, (_, i) => memo(`${i}`));
  await Promise.all(memos.map((m) => postMemos([m])));
  const file = join(dir, "captures.json");
  const saved = JSON.parse(await readFile(file, "utf8")) as { items: { id: string }[] };
  assert.deepEqual(saved.items.map((c) => c.id).sort(), memos.map((m) => m.id).sort());
  assert.equal((await stat(file)).mode & 0o777, 0o600);
  assert.ok(!(await readdir(dir)).some((n) => n.endsWith(".tmp")));
});

test("memos: expiry, and a late resend does not bring one back", async () => {
  const day = 24 * 60 * 60 * 1000;
  let now = 1_798_700_000_000;
  const store = await Store.open(dir, () => now);
  const raw = () => readFile(join(dir, "captures.json"), "utf8");
  const [done, left] = [memo("処理したメモ"), memo("残したメモ")];
  await store.addCaptures([done, left]);
  await store.ackCaptures([{ id: done.id, disposition: "note" }]);

  now += 7 * day - 1;
  await store.waitingCaptures(1);
  assert.ok((await raw()).includes(done.text));
  now += 1;
  // 集計が届くだけでも、期限の切れた本文は消える。
  await store.addReport({ ...report, schema_version: 1, rejected: [] });
  assert.ok(!(await raw()).includes(done.text));
  assert.deepEqual(await store.addCaptures([done]), [done.id]);
  assert.ok(!(await raw()).includes(done.text));

  now += 23 * day - 1;
  assert.equal((await store.waitingCaptures(9)).waiting, 1);
  now += 1;
  assert.equal((await store.waitingCaptures(9)).waiting, 0);
  assert.ok(!(await raw()).includes(left.text));
  assert.deepEqual((await store.ackCaptures([{ id: left.id, disposition: "note" }])).unknown, [left.id]);

  // id だけの記録は、消してから 30 日で消える。
  assert.ok((await raw()).includes(done.id));
  now += 7 * day;
  await store.waitingCaptures(1);
  assert.ok(!(await raw()).includes(done.id) && (await raw()).includes(left.id));
});

// ---- ミニ咲季 台詞パック(ENG-15 / ENG-17)・イベント集計・ブリーフィング ----

const SLOTS = [
  "wake_up", "morning", "noon", "afternoon", "evening", "sleep", "charging",
  "notif_pile", "focus", "praise", "gentle_scold", "depart", "homecoming",
] as const;

function validSlots() {
  return Object.fromEntries(
    SLOTS.map((slot) => [
      slot,
      Array.from({ length: 8 }, (_, i) => ({
        id: `${slot}_${i + 1}`,
        text: `${slot} の台詞 ${i + 1} よ！`,
        expression: "normal",
        weight: 10,
        cooldown_minutes: 60,
      })),
    ]),
  );
}

// 最小の有効 PNG ヘッダ付きダミーバイト列
const TINY_PNG_B64 = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00, 0x00, 0x00, 0x0d, 0x49, 0x48, 0x44, 0x52]).toString("base64");

test("mini-saki pack: proposal with expressions reaches launcher with ETag and sha256", async () => {
  assert.equal((await launcher("/v1/pack")).status, 204);
  await muse(async (call) => {
    const res = await call("propose_pack", {
      base_version: 0,
      note: "台詞パック v1 提案",
      slots: validSlots(),
      expressions: { normal: TINY_PNG_B64, victory: TINY_PNG_B64 },
    });
    assert.ok(!res.error, res.text);
    const parsed = JSON.parse(res.text);
    assert.equal(parsed.version, 1);
    assert.deepEqual(parsed.expressions.sort(), ["normal", "victory"]);
    assert.deepEqual(JSON.parse((await call("list_pack_versions")).text), [1]);
  });

  const res = await launcher("/v1/pack");
  assert.equal(res.status, 200);
  const body = (await res.json()) as { pack: { schema: string; version: number }; manifest: { pack_sha256: string; expressions: Record<string, string> } };
  assert.equal(body.pack.schema, "mini_saki_pack_v1");
  assert.equal(body.pack.version, 1);
  assert.ok(body.manifest.expressions.normal);
  assert.equal((await launcher("/v1/pack", { headers: { "if-none-match": res.headers.get("etag")! } })).status, 304);

  const pngRes = await launcher("/v1/pack/expressions/normal?version=1");
  assert.equal(pngRes.status, 200);
  assert.equal(pngRes.headers.get("content-type"), "image/png");
  assert.equal(pngRes.headers.get("x-content-sha256"), body.manifest.expressions.normal);
  assert.equal((await launcher("/v1/pack/expressions/unknown")).status, 404);
});

test("mini-saki pack: rejects fewer than 8 lines, URLs, invalid PNG, and stale base_version", async () => {
  await muse(async (call) => {
    const badSlots = validSlots();
    badSlots.wake_up = badSlots.wake_up!.slice(0, 7);
    assert.ok((await call("propose_pack", { base_version: 0, note: "不足", slots: badSlots })).error);

    const urlSlots = validSlots();
    urlSlots.morning![0]!.text = "見て https://example.com";
    assert.ok((await call("propose_pack", { base_version: 0, note: "URL", slots: urlSlots })).error);

    const notPng = Buffer.from("not a png file at all").toString("base64");
    assert.ok((await call("propose_pack", { base_version: 0, note: "bad png", slots: validSlots(), expressions: { normal: notPng } })).error);

    assert.ok(!(await call("propose_pack", { base_version: 0, note: "ok", slots: validSlots() })).error);
    assert.ok((await call("propose_pack", { base_version: 0, note: "stale", slots: validSlots() })).error);
  });
});

test("mini-saki persona events accept counts only and reject PII without echoing", async () => {
  const validEvents = {
    schema_version: 1,
    generated_at: "2027-01-01T00:00:00Z",
    period_days: 7,
    applied_pack_version: 1,
    rejected_packs: [],
    counts: { WAKE_UP: 5, HOMECOMING: 4 },
    wrong_counts: { HOMECOMING: 1 },
    streaks: { early_wake: 3 },
    focus_completed: 6,
  };
  assert.equal((await launcher("/v1/persona-events", { method: "POST", body: JSON.stringify(validEvents) })).status, 204);

  const secret = "緯度35.6812 秘密メッセージ";
  const bad = await launcher("/v1/persona-events", { method: "POST", body: JSON.stringify({ ...validEvents, location: secret }) });
  assert.equal(bad.status, 422);
  assert.ok(!(await bad.text()).includes("35.6812"));

  await muse(async (call) => {
    const list = JSON.parse((await call("get_persona_events")).text);
    assert.equal(list.length, 1);
    assert.equal(list[0].counts.WAKE_UP, 5);
    assert.equal(list[0].streaks.early_wake, 3);
  });
});

test("mini-saki briefing syncs focus goals and review cards with ETag", async () => {
  assert.equal((await launcher("/v1/briefing")).status, 204);
  await muse(async (call) => {
    const res = await call("set_briefing", {
      focus_goals: [{ id: "g1", title: "設計レビューを終わらせる" }],
      weekly_challenge: "7時前起床を5日達成",
      review_cards: [{ id: "r1", front: "HTTP 304 の意味", back: "Not Modified" }],
    });
    assert.ok(!res.error, res.text);
  });
  const res = await launcher("/v1/briefing");
  assert.equal(res.status, 200);
  const b = (await res.json()) as { focus_goals: { title: string }[]; review_cards: { id: string }[] };
  assert.equal(b.focus_goals[0]?.title, "設計レビューを終わらせる");
  assert.equal(b.review_cards[0]?.id, "r1");
  assert.equal((await launcher("/v1/briefing", { headers: { "if-none-match": res.headers.get("etag")! } })).status, 304);
});
