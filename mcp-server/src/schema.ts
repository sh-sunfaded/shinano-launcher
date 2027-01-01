import * as z from "zod/v4";

/** 方針・集計・メモ・ミニ咲季パックの形(docs/SPEC-M18.md / SPEC-M26.md / ENG-12..17)。知らない項目はすべて拒否する。 */
export const SCHEMA_VERSION = 1;
export const PACK_SCHEMA_VERSION = "mini_saki_pack_v1";
export const PLAYBOOK_SCHEMA_VERSION = "mini_saki_playbook_v1";
export const MEASUREMENT_SCHEMA_VERSION = "mini_saki_measurement_v1";

const id = z.string().regex(/^[a-z0-9][a-z0-9._-]{0,63}$/, "use lowercase letters, digits, '.', '_' or '-'");
const packageName = z.string().max(200).regex(/^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$/, "not an Android package name");
const lane = z.enum(["PASS", "REPLACE", "DIGEST", "DROP_LOG"]);

const rule = z.strictObject({
  id,
  package: packageName,
  channel: z.string().min(1).max(200).optional(),
  titleContains: z.string().min(1).max(100).optional().describe("Plain text, not a regular expression. '#' matches any number."),
  textContains: z.string().min(1).max(100).optional().describe("Plain text, not a regular expression. '#' matches any number."),
  lane: lane.describe("PASS: leave as is. REPLACE: rewrite with a template. DIGEST: bundle for later. DROP_LOG: remove, keep in history."),
  templateId: id.optional().describe("Required for REPLACE, not allowed otherwise."),
  priority: z.int().min(0).max(1000).default(100),
  reason: z.string().min(1).max(200).describe("Shown to the producer when they approve the rule."),
});

const SLOTS = new Set(["app", "title", "text"]);
const line = (max: number) =>
  z.string().min(1).max(max).refine((s) => !/https?:|www\./i.test(s), "must not contain a URL");

const template = z.strictObject({
  id,
  variants: z
    .array(
      line(240).superRefine((s, ctx) => {
        for (const m of s.matchAll(/\{([^{}]*)\}/g)) {
          if (!SLOTS.has(m[1] ?? "")) ctx.addIssue({ code: "custom", message: `unknown slot {${m[1]}}` });
        }
        if (/[0-9０-９]/.test(s)) ctx.addIssue({ code: "custom", message: "must not contain digits; facts come from {title} or {text}" });
      }),
    )
    .min(1)
    .max(10)
    .describe("Slots: {app}, {title}, {text}. Numbers, dates and URLs must come from the slots, never from the template."),
});

const persona = z.strictObject({
  name: line(40),
  callsUser: line(40).describe("How the persona addresses the producer."),
  greetings: z.array(z.strictObject({ when: z.enum(["morning", "daytime", "night"]), text: line(120) })).max(30).default([]),
});

export const policyShape = {
  rules: z.array(rule).max(500),
  templates: z.array(template).max(200),
  persona: persona.optional(),
};

function duplicates(ids: string[]): string[] {
  return [...new Set(ids.filter((x, i) => ids.indexOf(x) !== i))];
}

export const policyContent = z.strictObject(policyShape).superRefine((p, ctx) => {
  const fail = (path: (string | number)[], message: string) => ctx.addIssue({ code: "custom", path, message });
  for (const d of duplicates(p.rules.map((r) => r.id))) fail(["rules"], `duplicate id ${d}`);
  for (const d of duplicates(p.templates.map((t) => t.id))) fail(["templates"], `duplicate id ${d}`);
  const templates = new Set(p.templates.map((t) => t.id));
  p.rules.forEach((r, i) => {
    if (r.lane === "REPLACE" && !r.templateId) fail(["rules", i, "templateId"], "required for REPLACE");
    if (r.lane !== "REPLACE" && r.templateId) fail(["rules", i, "templateId"], "only allowed for REPLACE");
    if (r.templateId && !templates.has(r.templateId)) fail(["rules", i, "templateId"], `no template ${r.templateId}`);
  });
});

export type PolicyContent = z.infer<typeof policyContent>;

export interface Policy {
  schema_version: number;
  version: number;
  generated_at: string;
  /** `content` を JSON にした文字列の SHA-256。 */
  content_hash: string;
  note: string;
  content: PolicyContent;
}

const code = z.string().regex(/^[A-Z][A-Z_]{0,39}$/);
const count = z.int().min(0).max(1_000_000);

/** 集計。自由な文字列の項目を持たないので、通知の件名・本文・送信者は入れられない。 */
export const reportSchema = z.strictObject({
  schema_version: z.literal(SCHEMA_VERSION),
  generated_at: z.iso.datetime({ offset: true }),
  period_days: z.int().min(1).max(30),
  applied_version: z.int().min(1).nullable(),
  rejected: z.array(z.strictObject({ version: z.int().min(1), code })).max(20).default([]),
  apps: z
    .array(
      z.strictObject({
        package: packageName,
        total: count,
        wrong: count,
        reasons: z.record(code, count),
        candidates: z.partialRecord(lane, count),
      }),
    )
    .max(1000),
});

export type Report = z.infer<typeof reportSchema>;
export type StoredReport = Report & { received_at: string };

/** メモ・咲季に投げる箱(docs/SPEC-M26.md / ENG-25 / ENG-27)。時刻は epoch millis。source は既定で送らない。 */
export const captureKind = z.enum(["text", "url", "image"]);
export type CaptureKind = z.infer<typeof captureKind>;

export const intentHint = z.enum(["do", "remember", "reply", "later"]);
export type IntentHint = z.infer<typeof intentHint>;

export const captureImageMime = z.enum(["image/jpeg", "image/png", "image/webp"]);
export type CaptureImageMime = z.infer<typeof captureImageMime>;

export const captureSchema = z
  .strictObject({
    id: z.uuid().toLowerCase(),
    kind: captureKind.default("text"),
    text: z.string().max(2000).optional(),
    body: z.string().max(2000).optional(),
    intent_hint: intentHint.optional(),
    image_mime: captureImageMime.optional(),
    image_b64: z
      .string()
      .min(16)
      .max(520_000)
      .regex(/^[A-Za-z0-9+/=\r\n]+$/, "invalid base64")
      .optional(),
    image_sha256: z
      .string()
      .regex(/^[a-f0-9]{64}$/)
      .optional(),
    created_at: z.int().min(0).max(8.64e15),
  })
  .superRefine((c, ctx) => {
    const content = (c.body ?? c.text ?? "").trim();
    if (c.text !== undefined && c.body !== undefined && c.text !== c.body) {
      ctx.addIssue({ code: "custom", path: ["body"], message: "text and body must match" });
    }
    if (c.kind === "image") {
      if (!c.image_mime || !c.image_b64) {
        ctx.addIssue({ code: "custom", path: ["image_b64"], message: "image capture requires image_mime and image_b64" });
      }
    } else {
      if (content === "") {
        ctx.addIssue({ code: "custom", path: ["text"], message: "blank" });
      }
      if (c.image_mime || c.image_b64 || c.image_sha256) {
        ctx.addIssue({ code: "custom", path: ["image_b64"], message: "image fields are only allowed for kind=image" });
      }
    }
  });

export const capturesSchema = z.strictObject({ captures: z.array(captureSchema).min(1).max(30) });

export type Capture = z.infer<typeof captureSchema>;
export type CaptureInput = z.input<typeof captureSchema>;

/** 仕分けた先(M26 + M27b 拡張)。 */
export const disposition = z.enum(["task", "linear", "memory_draft", "reply_draft", "calendar_draft", "note", "discard"]);
export type Disposition = z.infer<typeof disposition>;

/** 承認キューの状態遷移(ENG-26)。 */
export const approvalState = z.enum(["inbox", "triaged", "awaiting_approval", "approved", "rejected", "executed", "acked"]);
export type ApprovalState = z.infer<typeof approvalState>;

export const EXPLICIT_CONFIRM_DESTINATIONS = new Set<Disposition>(["linear", "calendar_draft", "reply_draft"]);

export type StoredCapture = {
  id: string;
  kind: CaptureKind;
  text: string;
  body: string;
  intent_hint?: IntentHint;
  image_mime?: CaptureImageMime;
  image_sha256?: string;
  image_deleted_at?: number;
  created_at: number;
  received_at: number;
  acked_at?: number;
  disposition?: Disposition;
};

// ---- ミニ咲季 台詞パック v1 + 表情素材(ENG-15 / ENG-17) ----

export const DIALOGUE_SLOTS = [
  "wake_up",
  "morning",
  "noon",
  "afternoon",
  "evening",
  "sleep",
  "charging",
  "notif_pile",
  "focus",
  "praise",
  "gentle_scold",
  "depart",
  "homecoming",
] as const;

export const EXPRESSIONS = [
  "normal",
  "victory",
  "competitive",
  "sleepy",
  "shy",
  "smug",
  "frustrated",
  "scold",
] as const;

export type ExpressionKey = (typeof EXPRESSIONS)[number];
const expressionEnum = z.enum(EXPRESSIONS);

/** パックに同梱できる画像キー: 8 表情 + 任意の共有シート専用アイコン `share_icon`(ENG-29)。 */
export const PACK_IMAGE_KEYS = [...EXPRESSIONS, "share_icon"] as const;
export type PackImageKey = (typeof PACK_IMAGE_KEYS)[number];
const packImageKeyEnum = z.enum(PACK_IMAGE_KEYS);

const dialogueLineSchema = z.strictObject({
  id,
  text: line(140).refine((s) => s.trim() !== "", "blank"),
  expression: expressionEnum.default("normal"),
  weight: z.int().min(1).max(100).default(10),
  cooldown_minutes: z.int().min(0).max(7 * 24 * 60).default(60),
});

export const dialogueSlotsSchema = z
  .strictObject(
    Object.fromEntries(DIALOGUE_SLOTS.map((slot) => [slot, z.array(dialogueLineSchema).min(8).max(64)])) as Record<
      (typeof DIALOGUE_SLOTS)[number],
      z.ZodArray<typeof dialogueLineSchema>
    >,
  )
  .superRefine((slots, ctx) => {
    const ids: string[] = [];
    for (const s of DIALOGUE_SLOTS) ids.push(...slots[s].map((l) => l.id));
    for (const d of duplicates(ids)) ctx.addIssue({ code: "custom", path: ["slots"], message: `duplicate line id ${d}` });
  });

/** 表情 PNG および共有シート専用アイコン `share_icon`(base64、最大約 1.5MB/枚)。 */
export const expressionUploadSchema = z
  .partialRecord(
    packImageKeyEnum,
    z
      .string()
      .min(16)
      .max(2_200_000)
      .regex(/^[A-Za-z0-9+/=\r\n]+$/, "invalid base64"),
  )
  .optional();

export const packProposalShape = {
  slots: dialogueSlotsSchema,
  expressions: expressionUploadSchema,
};

export const packProposalSchema = z.strictObject(packProposalShape);
export type PackProposal = z.infer<typeof packProposalSchema>;

export interface DialoguePack {
  schema: typeof PACK_SCHEMA_VERSION;
  version: number;
  note: string;
  slots: z.infer<typeof dialogueSlotsSchema>;
}

export interface PackManifest {
  schema: typeof PACK_SCHEMA_VERSION;
  version: number;
  pack_sha256: string;
  expressions: Partial<Record<PackImageKey, string>>;
}

export interface StoredPack {
  pack: DialoguePack;
  manifest: PackManifest;
}

// ---- ミニ咲季 イベント集計(ENG-15: 件数と種別のみ、生データなし) ----

export const personaEventsSchema = z.strictObject({
  schema_version: z.literal(SCHEMA_VERSION),
  generated_at: z.iso.datetime({ offset: true }),
  period_days: z.int().min(1).max(30),
  applied_pack_version: z.int().min(0),
  rejected_packs: z.array(z.strictObject({ version: z.int().min(1), code })).max(20).default([]),
  counts: z.record(code, count),
  wrong_counts: z.record(code, count).default({}),
  streaks: z.record(z.string().regex(/^[a-z][a-z0-9_]{0,31}$/), count).default({}),
  focus_completed: count.default(0),
});

export type PersonaEvents = z.infer<typeof personaEventsSchema>;
export type StoredPersonaEvents = PersonaEvents & { received_at: string };

// ---- 今日の勝負どころ・週の勝負・復習カード同期(ENG-12 / ENG-16) ----

export const briefingSchema = z.strictObject({
  focus_goals: z
    .array(z.strictObject({ id, title: line(80) }))
    .max(3)
    .default([]),
  weekly_challenge: line(80).or(z.literal("")).default(""),
  review_cards: z
    .array(z.strictObject({ id, front: line(160), back: line(300) }))
    .max(20)
    .default([]),
});

export type Briefing = z.infer<typeof briefingSchema>;
export interface StoredBriefing extends Briefing {
  version: number;
  updated_at: string;
  content_hash: string;
}

// ---- M5 行動パック(mini_saki_playbook_v1。ENG-18) ----

export const AUTONOMY_LEVELS = ["A0", "A1", "A2"] as const;
export const SAFE_ACTIONS = new Set([
  "set_phase",
  "pick_dialogue",
  "check_battery",
  "check_preflight",
  "check_departure",
  "check_vip_overdue",
  "draft_capture_triage",
  "draft_screenshot_triage",
  "draft_vip_reply",
  "draft_evening_review",
  "record_streak",
  "audit_dormant",
  "degrade_low_battery",
  "batch_sync",
  "summarize_day",
  "collect_measurement",
]);
export const APPROVAL_ACTIONS = new Set([
  "propose_external_create",
  "propose_phase_change",
  "propose_break",
  "propose_threshold_adjust",
  "propose_dormant_cleanup",
]);
export const PLAYBOOK_TRIGGERS = [
  "wake_up",
  "departure",
  "daytime_triage",
  "homecoming",
  "sleep",
  "weekly",
  "low_battery",
  "manual",
] as const;

const autonomyLevelEnum = z.enum(AUTONOMY_LEVELS);
const allowedAction = z.string().refine((a) => SAFE_ACTIONS.has(a) || APPROVAL_ACTIONS.has(a), "action is not in allowlist or is forbidden (A3)");
const safeAction = z.string().refine((a) => SAFE_ACTIONS.has(a), "fallback action must be a safe A0/A1 action");

const playbookBudgetSchema = z.strictObject({
  max_interventions_per_day: z.int().min(1).max(5).default(5),
  max_a2_approvals_per_day: z.int().min(0).max(3).default(3),
  max_sync_batches_per_day: z.int().min(1).max(6).default(4),
  battery_target_pct_per_day: z.number().gt(0).lte(1.0).default(1.0),
  polling_allowed: z.literal(false).default(false),
  reprompt_cooldown_minutes: z.int().min(5).max(24 * 60).default(30),
});

const playbookStepSchema = z.strictObject({
  id,
  action: allowedAction,
  level: autonomyLevelEnum.default("A0"),
  params: z.record(z.string().min(1).max(40), line(160)).default({}),
  max_retries: z.int().min(0).max(3).default(1),
  fallback_action: safeAction.optional(),
});

const playbookRoutineSchema = z
  .strictObject({
    id,
    name: line(80),
    trigger: z.enum(PLAYBOOK_TRIGGERS),
    conditions: z.record(z.string().min(1).max(40), line(100)).default({}),
    max_level: autonomyLevelEnum.default("A1"),
    steps: z.array(playbookStepSchema).min(1).max(12),
    fallback_action: safeAction.optional(),
    cooldown_minutes: z.int().min(0).max(7 * 24 * 60).default(60),
    priority: z.int().min(0).max(1000).default(50),
    benefit_score: z.int().min(0).max(100).default(60),
    interrupt_cost: z.int().min(0).max(100).default(30),
    report_template: line(140).or(z.literal("")).default(""),
  })
  .superRefine((r, ctx) => {
    const rank = { A0: 0, A1: 1, A2: 2 };
    for (const d of duplicates(r.steps.map((s) => s.id))) {
      ctx.addIssue({ code: "custom", path: ["steps"], message: `duplicate step id ${d}` });
    }
    r.steps.forEach((s, idx) => {
      if (APPROVAL_ACTIONS.has(s.action) && s.level !== "A2") {
        ctx.addIssue({ code: "custom", path: ["steps", idx, "level"], message: `${s.action} requires A2` });
      }
      if (rank[s.level] > rank[r.max_level]) {
        ctx.addIssue({ code: "custom", path: ["steps", idx, "level"], message: `step level ${s.level} exceeds routine max_level ${r.max_level}` });
      }
    });
  });

export const playbookProposalShape = {
  budget: playbookBudgetSchema.optional(),
  routines: z.array(playbookRoutineSchema).min(1).max(20),
};

export const playbookProposalSchema = z.strictObject(playbookProposalShape).superRefine((p, ctx) => {
  for (const d of duplicates(p.routines.map((r) => r.id))) {
    ctx.addIssue({ code: "custom", path: ["routines"], message: `duplicate routine id ${d}` });
  }
  const totalSteps = p.routines.reduce((sum, r) => sum + r.steps.length, 0);
  if (totalSteps > 80) ctx.addIssue({ code: "custom", path: ["routines"], message: `too many total steps (${totalSteps} > 80)` });
});

export type PlaybookProposal = z.infer<typeof playbookProposalSchema>;

export interface Playbook {
  schema: typeof PLAYBOOK_SCHEMA_VERSION;
  version: number;
  note: string;
  budget: z.infer<typeof playbookBudgetSchema>;
  routines: z.infer<typeof playbookRoutineSchema>[];
}

export interface PlaybookManifest {
  schema: typeof PLAYBOOK_SCHEMA_VERSION;
  version: number;
  playbook_sha256: string;
}

export interface StoredPlaybook {
  playbook: Playbook;
  manifest: PlaybookManifest;
}

// ---- M9 実測回収基盤(mini_saki_measurement_v1。ENG-22) ----

const bandToken = z.string().regex(/^[a-z0-9_]{1,40}$/);
const COORD_LIKE = /-?\d{1,2}\.\d{4,}\s*,\s*-?\d{1,3}\.\d{4,}/;

const d0MetricsSchema = z.strictObject({
  routine_success: count.default(0),
  routine_recovered: count.default(0),
  routine_failed: count.default(0),
  interventions: count.default(0),
  a2_approved: count.default(0),
  a2_rejected: count.default(0),
  a2_deferred: count.default(0),
  wrong_marks: count.default(0),
  crashes: count.default(0),
  sync_batches: count.default(0),
  sync_bytes_kb: count.default(0),
  wakeup_count: count.default(0),
  routine_latency_band: bandToken.default("fast_lt_50ms"),
  shinano_battery_band: bandToken.default("lt_0_5pct"),
  shinano_memory_band: bandToken.default("100_200mb"),
});

const d1MetricsSchema = z.strictObject({
  wake_band: bandToken.default("unknown"),
  sleep_band: bandToken.default("unknown"),
  screen_on_by_band: z.record(bandToken, count).default({}),
  notif_lane_counts: z.record(code, count).default({}),
  capture_count: count.default(0),
  streak_best: count.default(0),
  charging_sessions: count.default(0),
});

const d2MetricsSchema = z.strictObject({
  battery_drain_band: bandToken.default("normal"),
  charge_speed_band: bandToken.default("normal"),
  storage_free_band: bandToken.default("gt_10gb"),
  wifi_hours_rounded: z.int().min(0).max(24).default(0),
  cellular_hours_rounded: z.int().min(0).max(24).default(0),
  app_usage_by_category_min: z.record(bandToken, count).default({}),
  top_app_minutes_bucketed: z.record(packageName, count).default({}),
  dormant_app_count: count.default(0),
});

export const measurementCategoryEnum = z.enum(["D0", "D1", "D2"]);

export const measurementSchema = z
  .strictObject({
    schema: z.literal(MEASUREMENT_SCHEMA_VERSION),
    idempotency_key: z.string().regex(/^\d{4}-\d{2}-\d{2}:D[012]:\d+$/),
    date: z.string().regex(/^\d{4}-\d{2}-\d{2}$/),
    category: measurementCategoryEnum,
    policy_version: z.int().min(1),
    generated_at: z.iso.datetime({ offset: true }),
    d0: d0MetricsSchema.optional(),
    d1: d1MetricsSchema.optional(),
    d2: d2MetricsSchema.optional(),
  })
  .superRefine((m, ctx) => {
    const expected = `${m.date}:${m.category}:${m.policy_version}`;
    if (m.idempotency_key !== expected) {
      ctx.addIssue({ code: "custom", path: ["idempotency_key"], message: "idempotency_key must match date:category:policy_version" });
    }
    const ok =
      (m.category === "D0" && m.d0 !== undefined && m.d1 === undefined && m.d2 === undefined) ||
      (m.category === "D1" && m.d1 !== undefined && m.d0 === undefined && m.d2 === undefined) ||
      (m.category === "D2" && m.d2 !== undefined && m.d0 === undefined && m.d1 === undefined);
    if (!ok) ctx.addIssue({ code: "custom", path: ["category"], message: "payload block must match category" });
    if (COORD_LIKE.test(JSON.stringify(m))) ctx.addIssue({ code: "custom", path: [], message: "raw coordinates forbidden" });
  });

export const measurementsBatchSchema = z.strictObject({
  measurements: z.array(measurementSchema).min(1).max(30),
});

export type Measurement = z.infer<typeof measurementSchema>;
export type StoredMeasurement = Measurement & { received_at: string };

export const measurementPolicyProposalShape = {
  d0_enabled: z.boolean().default(true),
  d1_enabled: z.boolean().default(true),
  d2_enabled: z.boolean().default(true),
};

export const measurementPolicyProposalSchema = z.strictObject(measurementPolicyProposalShape);
export type MeasurementPolicyProposal = z.infer<typeof measurementPolicyProposalSchema>;

export interface StoredMeasurementPolicy extends MeasurementPolicyProposal {
  version: number;
  note: string;
  updated_at: string;
  content_hash: string;
}

// ---- M27b 承認キュー(ENG-26: inbox -> triaged -> awaiting_approval -> approved/rejected -> executed -> acked) ----

export const triageProposalShape = {
  capture_id: z.uuid().toLowerCase(),
  destination: disposition.describe("Where to route this capture after producer approval."),
  card_prompt: line(120).describe("Short Japanese prompt on the approval card (e.g. 'タスクにする？')."),
  title: line(120).describe("Short Japanese summary title for the card."),
  draft_body: z.string().max(2000).default("").describe("Draft content (task detail, reply draft, memory note, etc.)."),
  expression: expressionEnum.default("normal"),
  saki_line: line(140).describe("Mini-Saki one-line comment shown with the expression."),
  urgent: z.boolean().default(false).describe("False bundles into evening inventory within daily budget; true surfaces immediately within budget."),
  a3_action: z
    .boolean()
    .default(false)
    .describe("Set true for send/delete/purchase/contract/schedule change. A3 actions are never executed without explicit producer approval."),
};

export const triageProposalSchema = z.strictObject(triageProposalShape);
export type TriageProposal = z.infer<typeof triageProposalSchema>;

export const approvalDecisionSchema = z.strictObject({
  approval_id: z.string().min(1).max(80),
  decision: z.enum(["approve", "edit", "reject"]),
  edited_title: z.string().min(1).max(120).optional(),
  edited_body: z.string().max(2000).optional(),
  edited_destination: disposition.optional(),
  wrong: z.boolean().default(false),
  decided_at: z.int().min(0).max(8.64e15),
});

export const approvalDecisionsBatchSchema = z.strictObject({
  decisions: z.array(approvalDecisionSchema).min(1).max(30),
});

export type ApprovalDecision = z.infer<typeof approvalDecisionSchema>;

export interface StoredApproval {
  id: string;
  capture_id: string;
  state: ApprovalState;
  destination: Disposition;
  card_prompt: string;
  title: string;
  draft_body: string;
  expression: ExpressionKey;
  saki_line: string;
  urgent: boolean;
  requires_explicit_confirm: boolean;
  idempotency_tag: string;
  created_at: number;
  updated_at: number;
  decision?: "approve" | "edit" | "reject";
  edited_title?: string;
  edited_body?: string;
  edited_destination?: Disposition;
  wrong?: boolean;
  decided_at?: number;
  external_ref?: string;
  executed_at?: number;
  acked_at?: number;
  history: { state: ApprovalState; at: number }[];
}

/** 端末から届いたものの誤り: 送られた文字列を一切返さない(項目名のところに本文が入っていても漏らさない)。 */
export function describeInputIssues(error: z.ZodError): string[] {
  const known = new Set<PropertyKey>([
    ...Object.keys(reportSchema.shape),
    "package",
    "total",
    "wrong",
    "reasons",
    "candidates",
    "version",
    "code",
    "captures",
    ...Object.keys(captureSchema.shape),
    ...Object.keys(personaEventsSchema.shape),
    "measurements",
    ...Object.keys(measurementSchema.shape),
    "decisions",
    ...Object.keys(approvalDecisionSchema.shape),
  ]);
  return error.issues.slice(0, 20).map((i) => `${i.path.map((k) => (typeof k === "number" || known.has(k) ? String(k) : "?")).join(".") || "(root)"}: ${i.code}`);
}

/** 方針・パックの誤りの場所と理由(Muse が直すために読む)。 */
export function describeIssues(error: z.ZodError): string[] {
  return error.issues.slice(0, 20).map((i) => `${i.path.join(".") || "(root)"}: ${i.message}`);
}
