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
        "get_approval_queue",
        "get_briefing",
        "get_capture_image",
        "get_captures",
        "get_measurement_policy",
        "get_measurements",
        "get_pack",
        "get_persona_events",
        "get_playbook",
        "get_policy",
        "get_reports",
        "get_weekly_report",
        "list_pack_versions",
        "list_playbook_versions",
        "list_policy_versions",
        "mark_approval_executed",
        "propose_measurement_policy",
        "propose_pack",
        "propose_playbook",
        "propose_policy",
        "propose_triage",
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

test("mini-saki pack: proposal with expressions and share_icon reaches launcher with ETag and sha256", async () => {
  assert.equal((await launcher("/v1/pack")).status, 204);
  await muse(async (call) => {
    const res = await call("propose_pack", {
      base_version: 0,
      note: "台詞パック v1 提案",
      slots: validSlots(),
      expressions: { normal: TINY_PNG_B64, victory: TINY_PNG_B64, share_icon: TINY_PNG_B64 },
    });
    assert.ok(!res.error, res.text);
    const parsed = JSON.parse(res.text);
    assert.equal(parsed.version, 1);
    assert.deepEqual(parsed.expressions.sort(), ["normal", "share_icon", "victory"]);
    assert.deepEqual(JSON.parse((await call("list_pack_versions")).text), [1]);
  });

  const res = await launcher("/v1/pack");
  assert.equal(res.status, 200);
  const body = (await res.json()) as { pack: { schema: string; version: number }; manifest: { pack_sha256: string; expressions: Record<string, string> } };
  assert.equal(body.pack.schema, "mini_saki_pack_v1");
  assert.equal(body.pack.version, 1);
  assert.ok(body.manifest.expressions.normal);
  assert.ok(body.manifest.expressions.share_icon);
  assert.equal((await launcher("/v1/pack", { headers: { "if-none-match": res.headers.get("etag")! } })).status, 304);

  const pngRes = await launcher("/v1/pack/expressions/normal?version=1");
  assert.equal(pngRes.status, 200);
  assert.equal(pngRes.headers.get("content-type"), "image/png");
  assert.equal(pngRes.headers.get("x-content-sha256"), body.manifest.expressions.normal);

  const shareIconRes = await launcher("/v1/pack/expressions/share_icon?version=1");
  assert.equal(shareIconRes.status, 200);
  assert.equal(shareIconRes.headers.get("content-type"), "image/png");
  assert.equal(shareIconRes.headers.get("x-content-sha256"), body.manifest.expressions.share_icon);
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

// ---- M5 行動パック(ENG-18)・M9 実測回収(ENG-22)・M10 週次分析(ENG-23) ----

const validPlaybookProposal = {
  base_version: 0,
  note: "朝・就寝ルーチンを含む行動パック v1",
  budget: {
    max_interventions_per_day: 5,
    max_a2_approvals_per_day: 3,
    max_sync_batches_per_day: 4,
    battery_target_pct_per_day: 1.0,
    polling_allowed: false as const,
    reprompt_cooldown_minutes: 30,
  },
  routines: [
    {
      id: "morning_routine",
      name: "朝の立ち上げ",
      trigger: "wake_up",
      max_level: "A1",
      steps: [
        { id: "m1", action: "set_phase", level: "A1", params: { phase: "normal" } },
        { id: "m2", action: "pick_dialogue", level: "A1", params: { slot: "wake_up" } },
      ],
      report_template: "朝の準備を整えたわ！",
    },
  ],
};

test("M5 playbook: valid proposal reaches launcher with ETag and sha256; A3 and polling are rejected", async () => {
  assert.equal((await launcher("/v1/playbook")).status, 204);
  await muse(async (call) => {
    // A3 行動混入は拒否
    const a3Bad = await call("propose_playbook", {
      ...validPlaybookProposal,
      routines: [
        {
          id: "evil",
          name: "自動送信",
          trigger: "manual",
          max_level: "A1",
          steps: [{ id: "e1", action: "send_message", level: "A1" }],
        },
      ],
    });
    assert.ok(a3Bad.error, "send_message must be rejected");

    // ポーリング許可は拒否
    const pollBad = await call("propose_playbook", {
      ...validPlaybookProposal,
      budget: { ...validPlaybookProposal.budget, polling_allowed: true },
    });
    assert.ok(pollBad.error, "polling_allowed=true must be rejected");

    // 介入上限超過は拒否
    const budgetBad = await call("propose_playbook", {
      ...validPlaybookProposal,
      budget: { ...validPlaybookProposal.budget, max_interventions_per_day: 6 },
    });
    assert.ok(budgetBad.error, "max_interventions_per_day=6 must be rejected");

    const okRes = await call("propose_playbook", validPlaybookProposal);
    assert.ok(!okRes.error, okRes.text);
    assert.equal(JSON.parse(okRes.text).version, 1);
    assert.deepEqual(JSON.parse((await call("list_playbook_versions")).text), [1]);
  });

  const res = await launcher("/v1/playbook");
  assert.equal(res.status, 200);
  const body = (await res.json()) as { playbook: { schema: string; version: number }; manifest: { playbook_sha256: string } };
  assert.equal(body.playbook.schema, "mini_saki_playbook_v1");
  assert.equal(body.playbook.version, 1);
  assert.equal(body.manifest.playbook_sha256.length, 64);
  assert.equal((await launcher("/v1/playbook", { headers: { "if-none-match": res.headers.get("etag")! } })).status, 304);
});

test("M9 measurements: idempotent upload without double counting, rejects D3 without echoing", async () => {
  const d0 = {
    schema: "mini_saki_measurement_v1",
    idempotency_key: "2027-01-01:D0:1",
    date: "2027-01-01",
    category: "D0",
    policy_version: 1,
    generated_at: "2027-01-01T10:00:00Z",
    d0: {
      routine_success: 6,
      routine_recovered: 1,
      routine_failed: 0,
      interventions: 3,
      a2_approved: 2,
      a2_rejected: 0,
      wrong_marks: 0,
      crashes: 0,
      sync_batches: 3,
      sync_bytes_kb: 40,
      wakeup_count: 15,
    },
  };
  const d1 = {
    schema: "mini_saki_measurement_v1",
    idempotency_key: "2027-01-01:D1:1",
    date: "2027-01-01",
    category: "D1",
    policy_version: 1,
    generated_at: "2027-01-01T10:00:00Z",
    d1: { wake_band: "morning", sleep_band: "night", capture_count: 2, streak_best: 5, charging_sessions: 1 },
  };

  assert.equal((await launcher("/v1/measurements", { method: "POST", body: JSON.stringify({ measurements: [d0, d1] }) })).status, 200);
  // 同じ冪等キーで再送しても二重計上されない
  assert.equal((await launcher("/v1/measurements", { method: "POST", body: JSON.stringify({ measurements: [d0] }) })).status, 200);

  // D3 混入は 422 拒否かつ本文をエコーしない
  const secret = "ひみつの通知本文12345";
  const d3Res = await launcher("/v1/measurements", {
    method: "POST",
    body: JSON.stringify({ measurements: [{ ...d0, notification_body: secret }] }),
  });
  assert.equal(d3Res.status, 422);
  assert.ok(!(await d3Res.text()).includes("12345"));

  await muse(async (call) => {
    const list = JSON.parse((await call("get_measurements")).text);
    assert.equal(list.length, 2);

    const pol = await call("propose_measurement_policy", { base_version: 0, note: "D0-D2 確認", d0_enabled: true, d1_enabled: true, d2_enabled: true });
    assert.ok(!pol.error, pol.text);
  });
  assert.equal((await launcher("/v1/measurement-policy")).status, 200);
});

test("M10 weekly report: deterministic aggregation, anomaly detection, and window comparison", async () => {
  const mkD0 = (date: string, overrides: object) => ({
    schema: "mini_saki_measurement_v1",
    idempotency_key: `${date}:D0:1`,
    date,
    category: "D0",
    policy_version: 1,
    generated_at: `${date}T23:00:00Z`,
    d0: {
      routine_success: 4,
      routine_recovered: 0,
      routine_failed: 0,
      interventions: 3,
      a2_approved: 2,
      a2_rejected: 0,
      wrong_marks: 0,
      crashes: 0,
      sync_batches: 2,
      sync_bytes_kb: 20,
      wakeup_count: 10,
      ...overrides,
    },
  });

  // 正常ベースライン(先週) + 異常発生(今週: 電池予算超過・高wrong率・クラッシュ)
  await launcher("/v1/measurements", {
    method: "POST",
    body: JSON.stringify({
      measurements: [
        mkD0("2026-12-20", {}),
        mkD0("2027-01-01", { wrong_marks: 2, crashes: 1, wakeup_count: 140, sync_batches: 10 }),
      ],
    }),
  });

  await muse(async (call) => {
    const rep = JSON.parse((await call("get_weekly_report", { window_days: 1, compare_previous: true })).text);
    assert.equal(rep.schema, "mini_saki_weekly_report_v1");
    assert.equal(rep.privacy_tier, "L2_PRIVATE");
    const codes = rep.anomalies.map((a: { code: string }) => a.code);
    assert.ok(codes.includes("CRASH_DETECTED"), JSON.stringify(codes));
    assert.ok(codes.includes("BATTERY_OVER_BUDGET"), JSON.stringify(codes));
    assert.ok(codes.includes("HIGH_WRONG_RATE"), JSON.stringify(codes));
    assert.ok(rep.comparison && rep.comparison.delta_wrong_rate > 0);
  });
});

// ---- 咲季に投げる箱 M27a / M27b / M27c (ENG-25〜ENG-27) ----

test("M27a shared inbox: accepts kind=url and intent_hint, rejects source, preserves idempotency", async () => {
  const urlItem = {
    id: randomUUID(),
    kind: "url",
    text: "https://example.com/reading",
    intent_hint: "remember",
    created_at: 1_798_700_000_000,
  };
  assert.deepEqual(await accepted(await postMemos([urlItem])), [urlItem.id]);
  // 二重送信しても増えない
  assert.deepEqual(await accepted(await postMemos([urlItem])), [urlItem.id]);
  // source は既定で拒否
  assert.equal((await postMemos([{ ...urlItem, id: randomUUID(), source: "com.android.chrome" }])).status, 422);

  await muse(async (call) => {
    const res = JSON.parse((await call("get_captures")).text);
    assert.equal(res.waiting, 1);
    assert.equal(res.captures[0].kind, "url");
    assert.equal(res.captures[0].body, "https://example.com/reading");
    assert.equal(res.captures[0].intent_hint, "remember");
  });
});

test("M27b approval queue: enforces approve-before-execute, prevents duplicate execution, blocks re-proposing rejected", async () => {
  const c1 = memo("Linear にバグ修正チケットを切る");
  const c2 = memo("あとで考えるアイデア");
  await postMemos([c1, c2]);

  await muse(async (call) => {
    const p1 = JSON.parse(
      (
        await call("propose_triage", {
          capture_id: c1.id,
          destination: "linear",
          card_prompt: "Linear に登録していい？",
          title: "通知バグの調査",
          draft_body: "詳細メモ",
          expression: "competitive",
          saki_line: "これ、課題に起こしておくわね？",
          urgent: false,
          a3_action: false,
        })
      ).text,
    );
    assert.equal(p1.state, "awaiting_approval");
    assert.equal(p1.requires_explicit_confirm, true);
    assert.equal(p1.idempotency_tag, `[capture_id:${c1.id}]`);

    // 未承認のまま実行しようとすると拒否される
    assert.ok((await call("mark_approval_executed", { approval_id: p1.approval_id, external_ref: "ENG-999" })).error);
    // 未実行のまま ack_captures すると blocked になり ack されない
    const blockedAck = JSON.parse((await call("ack_captures", { items: [{ id: c1.id, disposition: "linear" }] })).text);
    assert.deepEqual(blockedAck.acked, []);
    assert.deepEqual(blockedAck.blocked, [c1.id]);

    // 2件目も提案しておく
    const p2 = JSON.parse(
      (
        await call("propose_triage", {
          capture_id: c2.id,
          destination: "note",
          card_prompt: "控えにする？",
          title: "アイデア控え",
          draft_body: "メモ",
          expression: "normal",
          saki_line: "控えに入れておこうか？",
        })
      ).text,
    );

    // ランチャーが GET /v1/approvals で取得(ETag 対応)
    const getRes = await launcher("/v1/approvals");
    assert.equal(getRes.status, 200);
    const list = (await getRes.json()) as { approvals: { id: string }[] };
    assert.equal(list.approvals.length, 2);
    assert.equal((await launcher("/v1/approvals", { headers: { "if-none-match": getRes.headers.get("etag")! } })).status, 304);

    // スマホで c1 を修正承認、c2 を破棄(reject)
    const decRes = await launcher("/v1/approvals/decisions", {
      method: "POST",
      body: JSON.stringify({
        decisions: [
          {
            approval_id: p1.approval_id,
            decision: "edit",
            edited_title: "通知バグの調査(修正)",
            wrong: true,
            decided_at: 1_798_700_010_000,
          },
          {
            approval_id: p2.approval_id,
            decision: "reject",
            wrong: false,
            decided_at: 1_798_700_011_000,
          },
        ],
      }),
    });
    assert.equal(decRes.status, 200);

    // 承認済みの c1 を確認して実行記録
    const approvedList = JSON.parse((await call("get_approval_queue", { state: "approved" })).text);
    assert.equal(approvedList.length, 1);
    assert.equal(approvedList[0].title, "通知バグの調査(修正)");

    const execRes = JSON.parse((await call("mark_approval_executed", { approval_id: p1.approval_id, external_ref: "ENG-999" })).text);
    assert.equal(execRes.state, "executed");
    // 二重実行は拒否される
    assert.ok((await call("mark_approval_executed", { approval_id: p1.approval_id, external_ref: "ENG-1000" })).error);
    // 却下された c2 は実行できず、同じキャプチャを再提案もできない
    assert.ok((await call("mark_approval_executed", { approval_id: p2.approval_id, external_ref: "NOTE-1" })).error);
    assert.ok(
      (
        await call("propose_triage", {
          capture_id: c2.id,
          destination: "task",
          card_prompt: "出し直し",
          title: "出し直し",
          saki_line: "もう一度どう？",
        })
      ).error,
    );

    // 実行確定後の c1 と却下済みの c2 は ack_captures で完了できる
    const finalAck = JSON.parse(
      (
        await call("ack_captures", {
          items: [
            { id: c1.id, disposition: "linear" },
            { id: c2.id, disposition: "discard" },
          ],
        })
      ).text,
    );
    assert.deepEqual(finalAck.acked.sort(), [c1.id, c2.id].sort());
  });
});

// 最小の有効 JPEG ヘッダ付きダミーバイト列
const TINY_JPEG_BYTES = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46, 0x49, 0x46, 0x00, 0x01, 0xff, 0xd9]);
const TINY_JPEG_B64 = TINY_JPEG_BYTES.toString("base64");

test("M27c explicit image capture: readable by Muse, deleted immediately on ack, and expires in 3 days", async () => {
  const day = 24 * 60 * 60 * 1000;
  let now = 1_798_700_000_000;
  const store = await Store.open(dir, () => now);
  const img1 = {
    id: randomUUID(),
    kind: "image" as const,
    text: "レシートではなくホワイトボード写真",
    image_mime: "image/jpeg" as const,
    image_b64: TINY_JPEG_B64,
    created_at: now,
  };
  const img2 = {
    id: randomUUID(),
    kind: "image" as const,
    text: "",
    image_mime: "image/jpeg" as const,
    image_b64: TINY_JPEG_B64,
    created_at: now,
  };

  assert.deepEqual((await store.addCaptures([img1, img2])).sort(), [img1.id, img2.id].sort());
  assert.ok(await store.captureImage(img1.id));

  // 仕分け後(ack_captures)は画像バイナリを即時削除
  await store.ackCaptures([{ id: img1.id, disposition: "note" }]);
  assert.equal(await store.captureImage(img1.id), null);
  assert.ok(!(await readdir(join(dir, "capture_images"))).includes(`${img1.id}.bin`));

  // 未処理画像は 3 日で自動削除され、遅れた再送でも復活しない
  now += 3 * day - 1;
  assert.ok(await store.captureImage(img2.id));
  now += 1;
  assert.equal(await store.captureImage(img2.id), null);
  assert.ok(!(await readdir(join(dir, "capture_images"))).includes(`${img2.id}.bin`));
  await store.addCaptures([img2]);
  assert.equal(await store.captureImage(img2.id), null);

  // 不正な画像データ(偽 JPEG)は 422 拒否
  const badRes = await postMemos([
    {
      id: randomUUID(),
      kind: "image",
      text: "bad",
      image_mime: "image/jpeg",
      image_b64: Buffer.from("not a valid jpeg binary").toString("base64"),
      created_at: now,
    },
  ]);
  assert.equal(badRes.status, 422);
});
