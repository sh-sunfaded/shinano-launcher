import * as z from "zod/v4";

/** 方針・集計・メモ・ミニ咲季パックの形(docs/SPEC-M18.md / SPEC-M26.md / ENG-12..17)。知らない項目はすべて拒否する。 */
export const SCHEMA_VERSION = 1;
export const PACK_SCHEMA_VERSION = "mini_saki_pack_v1";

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

/** メモ(docs/SPEC-M26.md)。時刻は、端末と同じ epoch millis。長さは、端末と同じ UTF-16 の数。 */
export const captureSchema = z.strictObject({
  id: z.uuid().toLowerCase(),
  text: z.string().min(1).max(2000).refine((s) => s.trim() !== "", "blank"),
  created_at: z.int().min(0).max(8.64e15),
});

export const capturesSchema = z.strictObject({ captures: z.array(captureSchema).min(1).max(30) });

export type Capture = z.infer<typeof captureSchema>;

/** 仕分けた先。 */
export const disposition = z.enum(["task", "linear", "memory_draft", "note", "discard"]);
export type Disposition = z.infer<typeof disposition>;

export type StoredCapture = Capture & { received_at: number; acked_at?: number; disposition?: Disposition };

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

/** 表情 PNG(base64、最大約 1.5MB/枚)。 */
export const expressionUploadSchema = z
  .partialRecord(
    expressionEnum,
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
  expressions: Partial<Record<ExpressionKey, string>>;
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
  ]);
  return error.issues.slice(0, 20).map((i) => `${i.path.map((k) => (typeof k === "number" || known.has(k) ? String(k) : "?")).join(".") || "(root)"}: ${i.code}`);
}

/** 方針・パックの誤りの場所と理由(Muse が直すために読む)。 */
export function describeIssues(error: z.ZodError): string[] {
  return error.issues.slice(0, 20).map((i) => `${i.path.join(".") || "(root)"}: ${i.message}`);
}
