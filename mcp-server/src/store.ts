import { createHash } from "node:crypto";
import { mkdir, readFile, readdir, rename, writeFile } from "node:fs/promises";
import { join } from "node:path";
import { SCHEMA_VERSION, type Policy, type PolicyContent, type Report, type StoredReport } from "./schema.ts";

export class VersionConflict extends Error {
  readonly current: number;
  constructor(current: number) {
    super(`the latest version is ${current}`);
    this.current = current;
  }
}

const MAX_REPORTS = 100;

/**
 * 方針と集計の保管(JSON ファイル)。方針は版ごとに 1 ファイルで、過去の版は消さない。
 * 1 つのプロセスだけが使う前提で、書き込みは順番に行う。
 */
export class Store {
  readonly #dir: string;
  #queue: Promise<unknown> = Promise.resolve();

  private constructor(dir: string) {
    this.#dir = dir;
  }

  static async open(dir: string): Promise<Store> {
    await mkdir(join(dir, "policies"), { recursive: true });
    return new Store(dir);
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
    });
  }

  async #read<T>(name: string): Promise<T | null> {
    try {
      return JSON.parse(await readFile(join(this.#dir, name), "utf8")) as T;
    } catch (e) {
      if ((e as NodeJS.ErrnoException).code === "ENOENT") return null;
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
