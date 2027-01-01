import { createHash } from "node:crypto";
import { mkdir, readFile, readdir, rename, unlink, writeFile } from "node:fs/promises";
import { join } from "node:path";
import {
  EXPLICIT_CONFIRM_DESTINATIONS,
  EXPRESSIONS,
  PACK_IMAGE_KEYS,
  type PackImageKey,
  PACK_SCHEMA_VERSION,
  PLAYBOOK_SCHEMA_VERSION,
  SCHEMA_VERSION,
  type ApprovalDecision,
  type ApprovalState,
  type Briefing,
  type CaptureImageMime,
  type CaptureInput,
  type DialoguePack,
  type Disposition,
  type ExpressionKey,
  type Measurement,
  type MeasurementPolicyProposal,
  type PackManifest,
  type PackProposal,
  type PersonaEvents,
  type Playbook,
  type PlaybookManifest,
  type PlaybookProposal,
  type Policy,
  type PolicyContent,
  type Report,
  type StoredApproval,
  type StoredBriefing,
  type StoredCapture,
  type StoredMeasurement,
  type StoredMeasurementPolicy,
  type StoredPack,
  type StoredPersonaEvents,
  type StoredPlaybook,
  type StoredReport,
  type TriageProposal,
} from "./schema.ts";

export class VersionConflict extends Error {
  readonly current: number;
  constructor(current: number) {
    super(`the latest version is ${current}`);
    this.current = current;
  }
}

export class ApprovalConflict extends Error {
  constructor(message: string) {
    super(message);
  }
}

export class InvalidImageError extends Error {
  constructor(message: string) {
    super(message);
  }
}

const MAX_REPORTS = 100;
const PNG_SIGNATURE = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);
const MAX_PNG_BYTES = 1_500_000;
const MAX_CAPTURE_IMAGE_BYTES = 350 * 1024;

const DAY = 24 * 60 * 60 * 1000;
/** メモの保持期限: 処理済みは処理から、未処理は受け取りから数える。画像は未処理 3 日・仕分け後は即時削除(ENG-27)。 */
const KEEP_ACKED = 7 * DAY;
const KEEP_WAITING = 30 * DAY;
const KEEP_IMAGE_WAITING = 3 * DAY;
const KEEP_TOMBSTONE = 30 * DAY;

interface Captures {
  items: StoredCapture[];
  /** 消したメモ。遅れて届いた再送で生き返らせないためのもので、本文は持たない。 */
  tombstones: { id: string; deleted_at: number }[];
}

interface ApprovalStoreData {
  items: StoredApproval[];
  rejected: { capture_id: string; rejected_at: number }[];
}

function isValidImageBuffer(mime: CaptureImageMime, buf: Buffer): boolean {
  if (buf.length < 12 || buf.length > MAX_CAPTURE_IMAGE_BYTES) return false;
  if (mime === "image/jpeg") return buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff;
  if (mime === "image/png") return buf.subarray(0, 8).equals(PNG_SIGNATURE);
  if (mime === "image/webp") return buf.subarray(0, 4).toString("ascii") === "RIFF" && buf.subarray(8, 12).toString("ascii") === "WEBP";
  return false;
}

const sha256 = (data: string | Buffer) => createHash("sha256").update(data).digest("hex");

/**
 * 方針・集計・メモ・台詞パック・ブリーフィングの保管(JSON / PNG ファイル)。
 * 方針とパックは版ごとに分離し、過去の版は消さない。1 つのプロセスだけが使う前提で、書き込みは順番に行う。
 */
export class Store {
  readonly #dir: string;
  readonly #now: () => number;
  #queue: Promise<unknown> = Promise.resolve();

  private constructor(dir: string, now: () => number) {
    this.#dir = dir;
    this.#now = now;
  }

  static async open(dir: string, now: () => number = Date.now): Promise<Store> {
    await mkdir(join(dir, "policies"), { recursive: true });
    await mkdir(join(dir, "packs"), { recursive: true });
    await mkdir(join(dir, "playbooks"), { recursive: true });
    await mkdir(join(dir, "capture_images"), { recursive: true });
    return new Store(dir, now);
  }

  async versions(): Promise<number[]> {
    const names = await readdir(join(this.#dir, "policies"));
    return names.flatMap((n) => /^(\d+)\.json$/.exec(n)?.[1] ?? []).map(Number).sort((a, b) => b - a);
  }

  async policy(version?: number): Promise<Policy | null> {
    const v = version ?? (await this.versions())[0];
    return v === undefined ? null : this.#read<Policy>(join("policies", `${v}.json`));
  }

  /** 新しい版を足す。[baseVersion] が最新でなければ、ほかの変更を上書きしないよう断る(まだないときは 0)。 */
  addPolicy(content: PolicyContent, note: string, baseVersion: number): Promise<Policy> {
    return this.#serial(async () => {
      const latest = (await this.versions())[0] ?? 0;
      if (baseVersion !== latest) throw new VersionConflict(latest);
      const policy: Policy = {
        schema_version: SCHEMA_VERSION,
        version: latest + 1,
        generated_at: new Date().toISOString(),
        content_hash: sha256(JSON.stringify(content)),
        note,
        content,
      };
      await this.#write(join("policies", `${policy.version}.json`), policy);
      return policy;
    });
  }

  /** 新しい順。 */
  async reports(limit = MAX_REPORTS): Promise<StoredReport[]> {
    return ((await this.#read<StoredReport[]>("reports.json")) ?? []).slice(0, limit);
  }

  addReport(report: Report): Promise<void> {
    return this.#serial(async () => {
      const all = [{ ...report, received_at: new Date().toISOString() }, ...(await this.reports())];
      await this.#write("reports.json", all.slice(0, MAX_REPORTS));
      // 集計は 1 時間に 1 回ほど届くので、メモを使わない間も、期限の切れたものがここで消える。
      await this.#captures(() => undefined);
    });
  }

  // ---- ミニ咲季 台詞パック + 表情素材(ENG-15 / ENG-17) ----

  async packVersions(): Promise<number[]> {
    const names = await readdir(join(this.#dir, "packs"));
    return names.flatMap((n) => /^(\d+)$/.exec(n)?.[1] ?? []).map(Number).sort((a, b) => b - a);
  }

  async pack(version?: number): Promise<StoredPack | null> {
    const v = version ?? (await this.packVersions())[0];
    if (v === undefined) return null;
    const pack = await this.#read<DialoguePack>(join("packs", String(v), "pack.json"));
    const manifest = await this.#read<PackManifest>(join("packs", String(v), "manifest.json"));
    return pack && manifest ? { pack, manifest } : null;
  }

  async packExpression(name: PackImageKey, version?: number): Promise<{ bytes: Buffer; sha256: string } | null> {
    const v = version ?? (await this.packVersions())[0];
    if (v === undefined) return null;
    try {
      const bytes = await readFile(join(this.#dir, "packs", String(v), "expressions", `${name}.png`));
      return { bytes, sha256: sha256(bytes) };
    } catch (e) {
      if ((e as NodeJS.ErrnoException).code === "ENOENT") return null;
      throw e;
    }
  }

  addPack(proposal: PackProposal, note: string, baseVersion: number): Promise<StoredPack> {
    return this.#serial(async () => {
      const latest = (await this.packVersions())[0] ?? 0;
      if (baseVersion !== latest) throw new VersionConflict(latest);
      const version = latest + 1;
      const versionDir = join(this.#dir, "packs", String(version));
      const exprDir = join(versionDir, "expressions");

      const decodedExpressions = new Map<PackImageKey, Buffer>();
      if (proposal.expressions) {
        for (const key of PACK_IMAGE_KEYS) {
          const b64 = proposal.expressions[key];
          if (!b64) continue;
          const buf = Buffer.from(b64, "base64");
          if (buf.length > MAX_PNG_BYTES || buf.length < PNG_SIGNATURE.length || !buf.subarray(0, 8).equals(PNG_SIGNATURE)) {
            throw new Error(`expression ${key} is not a valid PNG`);
          }
          decodedExpressions.set(key, buf);
        }
      }

      const pack: DialoguePack = {
        schema: PACK_SCHEMA_VERSION,
        version,
        note,
        slots: proposal.slots,
      };
      const packJson = JSON.stringify(pack);
      const expressionHashes: Partial<Record<PackImageKey, string>> = {};
      for (const [key, buf] of decodedExpressions) expressionHashes[key] = sha256(buf);

      const manifest: PackManifest = {
        schema: PACK_SCHEMA_VERSION,
        version,
        pack_sha256: sha256(packJson),
        expressions: expressionHashes,
      };

      await mkdir(exprDir, { recursive: true });
      for (const [key, buf] of decodedExpressions) {
        const target = join(exprDir, `${key}.png`);
        await writeFile(`${target}.tmp`, buf, { mode: 0o600 });
        await rename(`${target}.tmp`, target);
      }
      await this.#writeRaw(join("packs", String(version), "pack.json"), packJson);
      await this.#write(join("packs", String(version), "manifest.json"), manifest);
      return { pack, manifest };
    });
  }

  // ---- ミニ咲季 イベント集計(ENG-15) ----

  async personaEvents(limit = MAX_REPORTS): Promise<StoredPersonaEvents[]> {
    return ((await this.#read<StoredPersonaEvents[]>("persona_events.json")) ?? []).slice(0, limit);
  }

  addPersonaEvents(events: PersonaEvents): Promise<void> {
    return this.#serial(async () => {
      const all = [{ ...events, received_at: new Date().toISOString() }, ...(await this.personaEvents())];
      await this.#write("persona_events.json", all.slice(0, MAX_REPORTS));
    });
  }

  // ---- 今日の勝負どころ・復習カード同期(ENG-12 / ENG-16) ----

  async briefing(): Promise<StoredBriefing | null> {
    return this.#read<StoredBriefing>("briefing.json");
  }

  setBriefing(data: Briefing): Promise<StoredBriefing> {
    return this.#serial(async () => {
      const prev = await this.briefing();
      const stored: StoredBriefing = {
        ...data,
        version: (prev?.version ?? 0) + 1,
        updated_at: new Date().toISOString(),
        content_hash: sha256(JSON.stringify(data)),
      };
      await this.#write("briefing.json", stored);
      return stored;
    });
  }

  // ---- M5 行動パック(mini_saki_playbook_v1。ENG-18) ----

  async playbookVersions(): Promise<number[]> {
    const names = await readdir(join(this.#dir, "playbooks"));
    return names.flatMap((n) => /^(\d+)$/.exec(n)?.[1] ?? []).map(Number).sort((a, b) => b - a);
  }

  async playbook(version?: number): Promise<StoredPlaybook | null> {
    const v = version ?? (await this.playbookVersions())[0];
    if (v === undefined) return null;
    const playbook = await this.#read<Playbook>(join("playbooks", String(v), "playbook.json"));
    const manifest = await this.#read<PlaybookManifest>(join("playbooks", String(v), "manifest.json"));
    return playbook && manifest ? { playbook, manifest } : null;
  }

  addPlaybook(proposal: PlaybookProposal, note: string, baseVersion: number): Promise<StoredPlaybook> {
    return this.#serial(async () => {
      const latest = (await this.playbookVersions())[0] ?? 0;
      if (baseVersion !== latest) throw new VersionConflict(latest);
      const version = latest + 1;
      const playbook: Playbook = {
        schema: PLAYBOOK_SCHEMA_VERSION,
        version,
        note,
        budget: proposal.budget ?? {
          max_interventions_per_day: 5,
          max_a2_approvals_per_day: 3,
          max_sync_batches_per_day: 4,
          battery_target_pct_per_day: 1.0,
          polling_allowed: false,
          reprompt_cooldown_minutes: 30,
        },
        routines: proposal.routines,
      };
      const playbookJson = JSON.stringify(playbook);
      const manifest: PlaybookManifest = {
        schema: PLAYBOOK_SCHEMA_VERSION,
        version,
        playbook_sha256: sha256(playbookJson),
      };
      await mkdir(join(this.#dir, "playbooks", String(version)), { recursive: true });
      await this.#writeRaw(join("playbooks", String(version), "playbook.json"), playbookJson);
      await this.#write(join("playbooks", String(version), "manifest.json"), manifest);
      return { playbook, manifest };
    });
  }

  // ---- M9 実測回収基盤(ENG-22: 冪等キーで二重計上しない、90日保持) ----

  async measurements(limit = 90): Promise<StoredMeasurement[]> {
    const all = (await this.#read<StoredMeasurement[]>("measurements.json")) ?? [];
    return all.slice(0, limit);
  }

  addMeasurements(items: Measurement[]): Promise<string[]> {
    return this.#serial(async () => {
      const existing = (await this.#read<StoredMeasurement[]>("measurements.json")) ?? [];
      const byKey = new Map(existing.map((m) => [m.idempotency_key, m]));
      const nowIso = new Date().toISOString();
      const accepted: string[] = [];
      for (const item of items) {
        accepted.push(item.idempotency_key);
        // 冪等キー単位で上書き更新(二重計上しない)
        byKey.set(item.idempotency_key, { ...item, received_at: nowIso });
      }
      const cutoffDate = new Date(this.#now() - 90 * DAY).toISOString().slice(0, 10);
      const merged = [...byKey.values()]
        .filter((m) => m.date >= cutoffDate)
        .sort((a, b) => (b.date !== a.date ? b.date.localeCompare(a.date) : a.category.localeCompare(b.category)));
      await this.#write("measurements.json", merged);
      return [...new Set(accepted)];
    });
  }

  async measurementPolicy(): Promise<StoredMeasurementPolicy | null> {
    return this.#read<StoredMeasurementPolicy>("measurement_policy.json");
  }

  setMeasurementPolicy(proposal: MeasurementPolicyProposal, note: string, baseVersion: number): Promise<StoredMeasurementPolicy> {
    return this.#serial(async () => {
      const prev = await this.measurementPolicy();
      const latest = prev?.version ?? 0;
      if (baseVersion !== latest) throw new VersionConflict(latest);
      const stored: StoredMeasurementPolicy = {
        ...proposal,
        version: latest + 1,
        note,
        updated_at: new Date().toISOString(),
        content_hash: sha256(JSON.stringify(proposal)),
      };
      await this.#write("measurement_policy.json", stored);
      return stored;
    });
  }

  /** メモ・共有アイテムを受け取る。すでにあるもの・消したものも含めて、端末から消してよい id を返す。 */
  addCaptures(captures: CaptureInput[]): Promise<string[]> {
    return this.#serial(async () => {
      // 画像ペイロードは書き込み前に検証する(本文・画像中身はエラーに出さない)
      const decodedImages = new Map<string, { bytes: Buffer; sha256: string; mime: CaptureImageMime }>();
      for (const c of captures) {
        if (c.kind === "image") {
          const buf = Buffer.from(c.image_b64!, "base64");
          if (!isValidImageBuffer(c.image_mime!, buf)) {
            throw new InvalidImageError("invalid image payload");
          }
          const digest = sha256(buf);
          if (c.image_sha256 && c.image_sha256 !== digest) {
            throw new InvalidImageError("image sha256 mismatch");
          }
          decodedImages.set(c.id, { bytes: buf, sha256: digest, mime: c.image_mime! });
        }
      }

      const toWriteImages: [string, Buffer][] = [];
      const acceptedIds = await this.#captures((all, now) => {
        const known = new Set([...all.items, ...all.tombstones].map((c) => c.id));
        for (const c of captures) {
          if (known.has(c.id)) continue;
          known.add(c.id);
          const body = (c.body ?? c.text ?? "").trim();
          const img = decodedImages.get(c.id);
          if (img) toWriteImages.push([c.id, img.bytes]);
          all.items.push({
            id: c.id,
            kind: c.kind ?? "text",
            text: body,
            body,
            ...(c.intent_hint ? { intent_hint: c.intent_hint } : {}),
            ...(img ? { image_mime: img.mime, image_sha256: img.sha256 } : {}),
            created_at: c.created_at,
            received_at: now,
          });
        }
        return [...new Set(captures.map((c) => c.id))];
      });

      for (const [id, bytes] of toWriteImages) {
        const path = join(this.#dir, "capture_images", `${id}.bin`);
        await writeFile(`${path}.tmp`, bytes, { mode: 0o600 });
        await rename(`${path}.tmp`, path);
      }
      return acceptedIds;
    });
  }

  /** M27c: 明示共有された画像バイナリを Muse が読む。未処理かつ期限内のみ返す。 */
  captureImage(id: string): Promise<{ mime: CaptureImageMime; sha256: string; bytes: Buffer } | null> {
    return this.#serial(async () => {
      const found = await this.#captures((all) => all.items.find((c) => c.id === id && c.kind === "image" && c.acked_at === undefined && c.image_deleted_at === undefined) ?? null);
      if (!found || !found.image_mime || !found.image_sha256) return null;
      try {
        const bytes = await readFile(join(this.#dir, "capture_images", `${id}.bin`));
        return { mime: found.image_mime, sha256: found.image_sha256, bytes };
      } catch (e) {
        if ((e as NodeJS.ErrnoException).code === "ENOENT") return null;
        throw e;
      }
    });
  }

  /** まだ処理していないメモ(受け取った順。古いものから)と、その総数。 */
  waitingCaptures(limit: number): Promise<{ captures: StoredCapture[]; waiting: number }> {
    return this.#serial(() =>
      this.#captures((all) => {
        const waiting = all.items.filter((c) => c.acked_at === undefined).sort((a, b) => a.received_at - b.received_at);
        return { captures: waiting.slice(0, limit), waiting: waiting.length };
      }),
    );
  }

  /**
   * 処理済みにする。もう処理済みのものは、最初の記録を変えない。[unknown] は、期限切れなどで残っていない id。
   * M27b: 承認キューに載っているアイテムは executed または rejected(破棄) 後のみ ack 可能。
   * M27c: 画像キャプチャは ack 時にバイナリを即時削除する。
   */
  ackCaptures(items: { id: string; disposition: Disposition }[]): Promise<{ acked: string[]; unknown: string[]; blocked?: string[] }> {
    return this.#serial(async () => {
      const approvals = await this.#readApprovals();
      const approvalByCapture = new Map(approvals.items.map((a) => [a.capture_id, a]));
      const imagesToDelete: string[] = [];
      let approvalsChanged = false;

      const result = await this.#captures((all, now) => {
        const byId = new Map(all.items.map((c) => [c.id, c]));
        const out = { acked: [] as string[], unknown: [] as string[], blocked: [] as string[] };
        for (const { id, disposition } of items) {
          const found = byId.get(id);
          if (!found) {
            out.unknown.push(id);
            continue;
          }
          const apr = approvalByCapture.get(id);
          if (apr && apr.state !== "executed" && apr.state !== "rejected" && apr.state !== "acked") {
            out.blocked.push(id);
            continue;
          }
          out.acked.push(id);
          if (found.acked_at === undefined) {
            Object.assign(found, { acked_at: now, disposition });
            if (found.kind === "image" && found.image_deleted_at === undefined) {
              found.image_deleted_at = now;
              imagesToDelete.push(id);
            }
          }
          if (apr && apr.state !== "acked") {
            apr.state = "acked";
            apr.acked_at = now;
            apr.updated_at = now;
            apr.history.push({ state: "acked", at: now });
            approvalsChanged = true;
          }
        }
        return out;
      });

      if (approvalsChanged) await this.#write("approvals.json", approvals);
      for (const imgId of imagesToDelete) {
        await unlink(join(this.#dir, "capture_images", `${imgId}.bin`)).catch(() => undefined);
      }
      return result.blocked.length > 0 ? result : { acked: result.acked, unknown: result.unknown };
    });
  }

  // ---- M27b 承認キュー(ENG-26) ----

  /** Muse が未処理キャプチャに対して仕分け案を提案し、スマホの承認キュー(awaiting_approval)へ入れる。 */
  proposeTriage(proposal: TriageProposal): Promise<StoredApproval> {
    return this.#serial(async () => {
      const cap = await this.#captures((all) => all.items.find((c) => c.id === proposal.capture_id && c.acked_at === undefined) ?? null);
      if (!cap) throw new ApprovalConflict("capture not found or already acked");

      const data = await this.#readApprovals();
      const now = this.#now();
      if (data.rejected.some((r) => r.capture_id === proposal.capture_id)) {
        throw new ApprovalConflict("producer already rejected a proposal for this capture");
      }
      const existing = data.items.find((a) => a.capture_id === proposal.capture_id);
      if (existing) {
        if (existing.state === "rejected") throw new ApprovalConflict("producer already rejected a proposal for this capture");
        if (existing.state === "executed" || existing.state === "acked") throw new ApprovalConflict(`capture already ${existing.state}`);
        if (existing.state === "approved") throw new ApprovalConflict("capture already approved; execute it instead of re-proposing");
      }

      const requiresExplicit = EXPLICIT_CONFIRM_DESTINATIONS.has(proposal.destination) || proposal.a3_action || proposal.destination === "discard";
      const approval: StoredApproval = {
        id: existing?.id ?? `apr_${proposal.capture_id}`,
        capture_id: proposal.capture_id,
        state: "awaiting_approval",
        destination: proposal.destination,
        card_prompt: proposal.card_prompt,
        title: proposal.title,
        draft_body: proposal.draft_body,
        expression: proposal.expression,
        saki_line: proposal.saki_line,
        urgent: proposal.urgent,
        requires_explicit_confirm: requiresExplicit,
        idempotency_tag: `[capture_id:${proposal.capture_id}]`,
        created_at: existing?.created_at ?? now,
        updated_at: now,
        history: existing
          ? [...existing.history, { state: "triaged", at: now }, { state: "awaiting_approval", at: now }]
          : [
              { state: "inbox", at: cap.received_at },
              { state: "triaged", at: now },
              { state: "awaiting_approval", at: now },
            ],
      };

      const nextItems = existing ? data.items.map((a) => (a.id === existing.id ? approval : a)) : [...data.items, approval];
      await this.#write("approvals.json", { ...data, items: nextItems });
      return approval;
    });
  }

  /** スマホ取得用: 承認待ち(awaiting_approval)のカード一覧と ETag 用ハッシュ。 */
  async pendingApprovals(): Promise<{ items: StoredApproval[]; content_hash: string }> {
    const data = await this.#readApprovals();
    const items = data.items.filter((a) => a.state === "awaiting_approval").sort((a, b) => a.created_at - b.created_at);
    return { items, content_hash: sha256(JSON.stringify(items)) };
  }

  /** Muse 取得用: 状態別(既定は全状態または指定状態)の承認キュー。 */
  async approvals(state?: ApprovalState, limit = 50): Promise<StoredApproval[]> {
    const data = await this.#readApprovals();
    const list = state ? data.items.filter((a) => a.state === state) : data.items;
    return list.sort((a, b) => b.updated_at - a.updated_at).slice(0, limit);
  }

  /** スマホからの 1 タップ承認/修正/破棄を冪等に反映する。 */
  applyApprovalDecisions(decisions: ApprovalDecision[]): Promise<string[]> {
    return this.#serial(async () => {
      const data = await this.#readApprovals();
      const now = this.#now();
      const byId = new Map(data.items.map((a) => [a.id, a]));
      const accepted: string[] = [];
      let changed = false;

      for (const d of decisions) {
        const item = byId.get(d.approval_id);
        if (!item) {
          // 既に期限切れ等で消えていても端末側の再送ループを止めるため受け入れ扱い
          accepted.push(d.approval_id);
          continue;
        }
        accepted.push(d.approval_id);
        if (item.state !== "awaiting_approval") continue; // 既に決定済み(冪等)
        item.decision = d.decision;
        item.wrong = d.wrong;
        item.decided_at = d.decided_at;
        item.updated_at = now;
        if (d.decision === "reject") {
          item.state = "rejected";
          item.history.push({ state: "rejected", at: now });
          if (!data.rejected.some((r) => r.capture_id === item.capture_id)) {
            data.rejected.push({ capture_id: item.capture_id, rejected_at: now });
          }
        } else {
          if (d.decision === "edit") {
            if (d.edited_title) {
              item.edited_title = d.edited_title;
              item.title = d.edited_title;
            }
            if (d.edited_body !== undefined) {
              item.edited_body = d.edited_body;
              item.draft_body = d.edited_body;
            }
            if (d.edited_destination) {
              item.edited_destination = d.edited_destination;
              item.destination = d.edited_destination;
            }
          }
          item.state = "approved";
          item.history.push({ state: "approved", at: now });
        }
        changed = true;
      }

      if (changed) await this.#write("approvals.json", data);
      return [...new Set(accepted)];
    });
  }

  /**
   * Muse が外部作成(タスク/Linear/記憶/予定/返信下書き確定)を完了した後に呼ぶ。
   * 承認済み(approved)のものだけ遷移を許可し、未承認や二重実行を厳格に防ぐ(ENG-26)。
   */
  markApprovalExecuted(approvalId: string, externalRef: string): Promise<StoredApproval> {
    return this.#serial(async () => {
      const data = await this.#readApprovals();
      const item = data.items.find((a) => a.id === approvalId);
      if (!item) throw new ApprovalConflict(`approval ${approvalId} not found`);
      if (item.state === "executed" || item.state === "acked") {
        throw new ApprovalConflict(`approval ${approvalId} already executed (${item.external_ref ?? "done"}); duplicate creation prevented`);
      }
      if (item.state !== "approved") {
        throw new ApprovalConflict(`cannot execute approval ${approvalId} in state ${item.state}; producer approval is required`);
      }
      const now = this.#now();
      item.state = "executed";
      item.external_ref = externalRef;
      item.executed_at = now;
      item.updated_at = now;
      item.history.push({ state: "executed", at: now });
      await this.#write("approvals.json", data);
      return item;
    });
  }

  async #readApprovals(): Promise<ApprovalStoreData> {
    const raw = (await this.#read<ApprovalStoreData>("approvals.json")) ?? { items: [], rejected: [] };
    const now = this.#now();
    const keepItem = (a: StoredApproval) => (a.state === "acked" ? now - (a.acked_at ?? a.updated_at) < KEEP_ACKED : now - a.created_at < KEEP_WAITING);
    return {
      items: raw.items.filter(keepItem),
      rejected: raw.rejected.filter((r) => now - r.rejected_at < KEEP_TOMBSTONE),
    };
  }

  /** メモを読み、期限の切れたものを消してから [job] を行い、変わっていれば書く。必ず [#serial] の中で呼ぶ。 */
  async #captures<T>(job: (all: Captures, now: number) => T): Promise<T> {
    const stored = (await this.#read<Captures>("captures.json")) ?? { items: [], tombstones: [] };
    const before = JSON.stringify(stored);
    const now = this.#now();
    const expired = (c: StoredCapture) => {
      if (c.acked_at !== undefined) return now - c.acked_at >= KEEP_ACKED;
      const limit = c.kind === "image" ? KEEP_IMAGE_WAITING : KEEP_WAITING;
      return now - c.received_at >= limit;
    };
    const expiredItems = stored.items.filter(expired);
    const all: Captures = {
      items: stored.items.filter((c) => !expired(c)),
      tombstones: [
        ...stored.tombstones.filter((t) => now - t.deleted_at < KEEP_TOMBSTONE),
        ...expiredItems.map((c) => ({ id: c.id, deleted_at: now })),
      ],
    };
    const result = job(all, now);
    if (JSON.stringify(all) !== before) await this.#write("captures.json", all);
    for (const c of expiredItems) {
      if (c.kind === "image") {
        await unlink(join(this.#dir, "capture_images", `${c.id}.bin`)).catch(() => undefined);
      }
    }
    return result;
  }

  async #read<T>(name: string): Promise<T | null> {
    try {
      return JSON.parse(await readFile(join(this.#dir, name), "utf8")) as T;
    } catch (e) {
      if ((e as NodeJS.ErrnoException).code === "ENOENT") return null;
      // JSON の誤りの文には、中身の一部が入る。ログに出さない。
      if (e instanceof SyntaxError) throw new Error(`${name} is not valid JSON`);
      throw e;
    }
  }

  /** 途中で落ちても壊れたファイルが残らないよう、別名で書いてから置き換える。 */
  async #write(name: string, value: unknown): Promise<void> {
    await this.#writeRaw(name, JSON.stringify(value));
  }

  async #writeRaw(name: string, text: string): Promise<void> {
    const path = join(this.#dir, name);
    await writeFile(`${path}.tmp`, text, { mode: 0o600 });
    await rename(`${path}.tmp`, path);
  }

  #serial<T>(job: () => Promise<T>): Promise<T> {
    const run = this.#queue.then(job);
    this.#queue = run.catch(() => undefined);
    return run;
  }
}
