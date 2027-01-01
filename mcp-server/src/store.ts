import { createHash } from "node:crypto";
import { mkdir, readFile, readdir, rename, writeFile } from "node:fs/promises";
import { join } from "node:path";
import {
  EXPRESSIONS,
  PACK_SCHEMA_VERSION,
  PLAYBOOK_SCHEMA_VERSION,
  SCHEMA_VERSION,
  type Briefing,
  type Capture,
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
  type StoredBriefing,
  type StoredCapture,
  type StoredMeasurement,
  type StoredMeasurementPolicy,
  type StoredPack,
  type StoredPersonaEvents,
  type StoredPlaybook,
  type StoredReport,
} from "./schema.ts";

export class VersionConflict extends Error {
  readonly current: number;
  constructor(current: number) {
    super(`the latest version is ${current}`);
    this.current = current;
  }
}

const MAX_REPORTS = 100;
const PNG_SIGNATURE = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);
const MAX_PNG_BYTES = 1_500_000;

const DAY = 24 * 60 * 60 * 1000;
/** メモの保持期限: 処理済みは処理から、未処理は受け取りから数える。消したあとは、id だけをしばらく覚えておく。 */
const KEEP_ACKED = 7 * DAY;
const KEEP_WAITING = 30 * DAY;
const KEEP_TOMBSTONE = 30 * DAY;

interface Captures {
  items: StoredCapture[];
  /** 消したメモ。遅れて届いた再送で生き返らせないためのもので、本文は持たない。 */
  tombstones: { id: string; deleted_at: number }[];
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

  async packExpression(name: ExpressionKey, version?: number): Promise<{ bytes: Buffer; sha256: string } | null> {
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

      const decodedExpressions = new Map<ExpressionKey, Buffer>();
      if (proposal.expressions) {
        for (const key of EXPRESSIONS) {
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
      const expressionHashes: Partial<Record<ExpressionKey, string>> = {};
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

  /** メモを受け取る。すでにあるもの・消したものも含めて、端末から消してよい id を返す。 */
  addCaptures(captures: Capture[]): Promise<string[]> {
    return this.#serial(() =>
      this.#captures((all, now) => {
        const known = new Set([...all.items, ...all.tombstones].map((c) => c.id));
        for (const c of captures) {
          if (known.has(c.id)) continue;
          known.add(c.id);
          all.items.push({ ...c, received_at: now });
        }
        return [...new Set(captures.map((c) => c.id))];
      }),
    );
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

  /** 処理済みにする。もう処理済みのものは、最初の記録を変えない。[unknown] は、期限切れなどで残っていない id。 */
  ackCaptures(items: { id: string; disposition: Disposition }[]): Promise<{ acked: string[]; unknown: string[] }> {
    return this.#serial(() =>
      this.#captures((all, now) => {
        const byId = new Map(all.items.map((c) => [c.id, c]));
        const result = { acked: [] as string[], unknown: [] as string[] };
        for (const { id, disposition } of items) {
          const found = byId.get(id);
          (found ? result.acked : result.unknown).push(id);
          if (found && found.acked_at === undefined) Object.assign(found, { acked_at: now, disposition });
        }
        return result;
      }),
    );
  }

  /** メモを読み、期限の切れたものを消してから [job] を行い、変わっていれば書く。必ず [#serial] の中で呼ぶ。 */
  async #captures<T>(job: (all: Captures, now: number) => T): Promise<T> {
    const stored = (await this.#read<Captures>("captures.json")) ?? { items: [], tombstones: [] };
    const before = JSON.stringify(stored);
    const now = this.#now();
    const expired = (c: StoredCapture) => (c.acked_at === undefined ? now - c.received_at >= KEEP_WAITING : now - c.acked_at >= KEEP_ACKED);
    const all: Captures = {
      items: stored.items.filter((c) => !expired(c)),
      tombstones: [
        ...stored.tombstones.filter((t) => now - t.deleted_at < KEEP_TOMBSTONE),
        ...stored.items.filter(expired).map((c) => ({ id: c.id, deleted_at: now })),
      ],
    };
    const result = job(all, now);
    if (JSON.stringify(all) !== before) await this.#write("captures.json", all);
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
