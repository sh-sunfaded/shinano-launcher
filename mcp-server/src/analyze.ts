import { analyzeMeasurements } from "./analytics.ts";
import { Store } from "./store.ts";

/**
 * M10 決定的週次集計 CLI(ENG-23)。
 * 1 行 JSON を標準出力へ出力する。外部通信は一切行わない(L2 私的情報扱い)。
 */
const dir = process.argv[2] ?? process.env.DATA_DIR ?? "./data";
const days = Number(process.argv[3] ?? 7);
const store = await Store.open(dir);
const items = await store.measurements(days * 3);
const report = analyzeMeasurements(items, { windowDays: days });
process.stdout.write(`${JSON.stringify(report)}\n`);
