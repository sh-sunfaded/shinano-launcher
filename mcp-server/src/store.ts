import { createHash } from "node:crypto";
import { mkdir, readFile, readdir, rename, writeFile } from "node:fs/promises";
import { join } from "node:path";
import { SCHEMA_VERSION, type Capture, type Disposition, type Policy, type PolicyContent, type Report, type StoredCapture, type StoredReport } from "./schema.ts";

export class VersionConflict extends Error {
  readonly current: number;
  constructor(current: number) {
    super(`the latest version is ${current}`);
    this.current = current;
  }
}

const MAX_REPORTS = 100;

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

/**
 * 方針・集計・メモの保管(JSON ファイル)。方針は版ごとに 1 ファイルで、過去の版は消さない。
 * 1 つのプロセスだけが使う前提で、書き込みは順番に行う。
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
        content_hash: createHash("sha256").update(JSON.stringify(content)).digest("hex"),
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
    const path = join(this.#dir, name);
    await writeFile(`${path}.tmp`, JSON.stringify(value), { mode: 0o600 });
    await rename(`${path}.tmp`, path);
  }

  #serial<T>(job: () => Promise<T>): Promise<T> {
    const run = this.#queue.then(job);
    this.#queue = run.catch(() => undefined);
    return run;
  }
}
