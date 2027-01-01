import type { StoredMeasurement } from "./schema.ts";

export interface Anomaly {
  code:
    | "BATTERY_OVER_BUDGET"
    | "HIGH_WRONG_RATE"
    | "LOW_APPROVAL_RATE"
    | "ROUTINE_FAILURE_SPIKE"
    | "CRASH_DETECTED"
    | "INTERVENTION_OVER_BUDGET";
  severity: "warn" | "critical";
  detail: string;
}

export interface CalibrationHint {
  target: "playbook" | "trust" | "battery" | "policy";
  action: string;
  detail: string;
}

export interface WeeklyReport {
  schema: "mini_saki_weekly_report_v1";
  privacy_tier: "L2_PRIVATE";
  generated_at: string;
  window_days: number;
  sample_days: number;
  intervention_budget: {
    avg_interventions_per_day: number;
    budget_limit_per_day: number;
    utilization_ratio: number;
    a2_approved: number;
    a2_rejected: number;
    a2_approval_rate: number;
  };
  detection_accuracy: {
    total_wrong_marks: number;
    wrong_rate: number;
  };
  battery_and_sync: {
    avg_wakeups_per_day: number;
    avg_sync_batches_per_day: number;
    avg_sync_bytes_kb_per_day: number;
    estimated_daily_drain_pct: number;
    within_budget: boolean;
  };
  life_rhythm: {
    dominant_wake_band: string;
    dominant_sleep_band: string;
    avg_streak_best: number;
    avg_captures_per_day: number;
    avg_dormant_apps: number;
  };
  routines: {
    total_runs: number;
    success_rate: number;
    failure_recovery_rate: number;
    crash_count: number;
  };
  anomalies: Anomaly[];
  calibration_hints: CalibrationHint[];
  comparison?: {
    baseline_days: number;
    delta_wrong_rate: number;
    delta_a2_approval_rate: number;
    delta_estimated_drain_pct: number;
    delta_routine_success_rate: number;
  };
}

const round4 = (n: number) => Math.round(n * 10000) / 10000;

function modeString(values: string[]): string {
  const counts = new Map<string, number>();
  for (const v of values) {
    if (!v || v === "unknown") continue;
    counts.set(v, (counts.get(v) ?? 0) + 1);
  }
  let best = "unknown";
  let bestCount = 0;
  for (const [k, c] of counts) {
    if (c > bestCount || (c === bestCount && k < best)) {
      best = k;
      bestCount = c;
    }
  }
  return best;
}

/**
 * M10 決定的週次レポート生成・異常検知・較正接続(ENG-23)。
 * 外部 AI やクラウドへ出さず、L2 私的情報としてローカルで決定的に集計する。
 */
export function analyzeMeasurements(
  items: StoredMeasurement[],
  options: { windowDays?: number; budgetLimitPerDay?: number; nowIso?: string; baseline?: StoredMeasurement[] } = {},
): WeeklyReport {
  const windowDays = options.windowDays ?? 7;
  const budgetLimit = options.budgetLimitPerDay ?? 5;
  const nowIso = options.nowIso ?? new Date().toISOString();

  const d0Items = items.filter((m) => m.category === "D0" && m.d0);
  const d1Items = items.filter((m) => m.category === "D1" && m.d1);
  const d2Items = items.filter((m) => m.category === "D2" && m.d2);
  const allDates = new Set(items.map((m) => m.date));
  const sampleDays = allDates.size;
  const d0Days = Math.max(1, new Set(d0Items.map((m) => m.date)).size);
  const d1Days = Math.max(1, new Set(d1Items.map((m) => m.date)).size);
  const d2Days = Math.max(1, new Set(d2Items.map((m) => m.date)).size);

  let routineSuccess = 0;
  let routineRecovered = 0;
  let routineFailed = 0;
  let interventions = 0;
  let a2Approved = 0;
  let a2Rejected = 0;
  let wrongMarks = 0;
  let crashes = 0;
  let syncBatches = 0;
  let syncBytesKb = 0;
  let wakeups = 0;

  for (const m of d0Items) {
    const d = m.d0!;
    routineSuccess += d.routine_success;
    routineRecovered += d.routine_recovered;
    routineFailed += d.routine_failed;
    interventions += d.interventions;
    a2Approved += d.a2_approved;
    a2Rejected += d.a2_rejected;
    wrongMarks += d.wrong_marks;
    crashes += d.crashes;
    syncBatches += d.sync_batches;
    syncBytesKb += d.sync_bytes_kb;
    wakeups += d.wakeup_count;
  }

  const totalRuns = routineSuccess + routineRecovered + routineFailed;
  const totalDecisions = a2Approved + a2Rejected;
  const avgInterventions = d0Items.length === 0 ? 0 : interventions / d0Days;
  const a2ApprovalRate = totalDecisions === 0 ? 1 : a2Approved / totalDecisions;
  const wrongRate = totalRuns === 0 ? 0 : wrongMarks / totalRuns;
  const successRate = totalRuns === 0 ? 1 : (routineSuccess + routineRecovered) / totalRuns;
  const failureRecoveryRate = routineRecovered + routineFailed === 0 ? 1 : routineRecovered / (routineRecovered + routineFailed);

  const avgWakeups = d0Items.length === 0 ? 0 : wakeups / d0Days;
  const avgSyncBatches = d0Items.length === 0 ? 0 : syncBatches / d0Days;
  const avgSyncBytesKb = d0Items.length === 0 ? 0 : syncBytesKb / d0Days;
  const estDrain = avgWakeups * 0.008 + avgSyncBatches * 0.03 + (avgSyncBytesKb / 100) * 0.01;

  const wakeBands = d1Items.map((m) => m.d1!.wake_band);
  const sleepBands = d1Items.map((m) => m.d1!.sleep_band);
  const avgStreak = d1Items.length === 0 ? 0 : d1Items.reduce((s, m) => s + m.d1!.streak_best, 0) / d1Days;
  const avgCaptures = d1Items.length === 0 ? 0 : d1Items.reduce((s, m) => s + m.d1!.capture_count, 0) / d1Days;
  const avgDormant = d2Items.length === 0 ? 0 : d2Items.reduce((s, m) => s + m.d2!.dormant_app_count, 0) / d2Days;

  const anomalies: Anomaly[] = [];
  const hints: CalibrationHint[] = [];

  if (crashes > 0) {
    anomalies.push({ code: "CRASH_DETECTED", severity: "critical", detail: `期間中にクラッシュ ${crashes} 件を検知` });
    hints.push({ target: "playbook", action: "ROLLBACK_OR_STABILIZE", detail: "直近変更のロールバックまたはセーフモード確認を推奨" });
  }
  if (estDrain >= 1.0) {
    anomalies.push({ code: "BATTERY_OVER_BUDGET", severity: "warn", detail: `推定電池消費 ${round4(estDrain)}%/日が予算 1.0%/日を超過` });
    hints.push({ target: "battery", action: "WIDEN_INTERVAL_AND_DEMOTE", detail: "チェック間隔延長と低優先ルーチン降格を推奨" });
  }
  if (avgInterventions > budgetLimit) {
    anomalies.push({ code: "INTERVENTION_OVER_BUDGET", severity: "warn", detail: `平均介入 ${round4(avgInterventions)}回/日が上限 ${budgetLimit}回を超過` });
    hints.push({ target: "playbook", action: "TIGHTEN_INTERVENTION_BUDGET", detail: "interrupt_cost 引上げまたはクールダウン延長を推奨" });
  }
  if (totalRuns >= 3 && wrongRate >= 0.2) {
    anomalies.push({ code: "HIGH_WRONG_RATE", severity: "warn", detail: `誤検知率 ${round4(wrongRate * 100)}% が閾値 20% を超過` });
    hints.push({ target: "trust", action: "DEMOTE_ROUTINE", detail: "誤検知の多いルーチンを A1→A0 降格し、二条件閾値を見直し" });
  }
  if (totalDecisions >= 3 && a2ApprovalRate < 0.5) {
    anomalies.push({ code: "LOW_APPROVAL_RATE", severity: "warn", detail: `A2 承認率 ${round4(a2ApprovalRate * 100)}% が閾値 50% 未満` });
    hints.push({ target: "playbook", action: "REDUCE_A2_PROPOSALS", detail: "不要な A2 提案を削減し、束ね単位を絞ることを推奨" });
  }
  if (totalRuns >= 3 && 1 - successRate >= 0.15) {
    anomalies.push({ code: "ROUTINE_FAILURE_SPIKE", severity: "warn", detail: `ルーチン失敗率 ${round4((1 - successRate) * 100)}% が閾値 15% を超過` });
    hints.push({ target: "playbook", action: "ADD_FALLBACK_STEP", detail: "失敗ステップへ代替行動(fallback_action)の追加を推奨" });
  }
  if (anomalies.length === 0 && totalRuns >= 5 && a2ApprovalRate >= 0.8 && wrongRate <= 0.1) {
    hints.push({ target: "trust", action: "ELIGIBLE_FOR_PROMOTION", detail: "安定稼働のため、対象ルーチンの信頼昇格(A0→A1 / A1→A2)候補" });
  }

  let comparison: WeeklyReport["comparison"];
  if (options.baseline && options.baseline.length > 0) {
    const base = analyzeMeasurements(options.baseline, { windowDays, budgetLimitPerDay: budgetLimit, nowIso });
    comparison = {
      baseline_days: base.sample_days,
      delta_wrong_rate: round4(wrongRate - base.detection_accuracy.wrong_rate),
      delta_a2_approval_rate: round4(a2ApprovalRate - base.intervention_budget.a2_approval_rate),
      delta_estimated_drain_pct: round4(estDrain - base.battery_and_sync.estimated_daily_drain_pct),
      delta_routine_success_rate: round4(successRate - base.routines.success_rate),
    };
  }

  return {
    schema: "mini_saki_weekly_report_v1",
    privacy_tier: "L2_PRIVATE",
    generated_at: nowIso,
    window_days: windowDays,
    sample_days: sampleDays,
    intervention_budget: {
      avg_interventions_per_day: round4(avgInterventions),
      budget_limit_per_day: budgetLimit,
      utilization_ratio: round4(budgetLimit > 0 ? avgInterventions / budgetLimit : 0),
      a2_approved: a2Approved,
      a2_rejected: a2Rejected,
      a2_approval_rate: round4(a2ApprovalRate),
    },
    detection_accuracy: {
      total_wrong_marks: wrongMarks,
      wrong_rate: round4(wrongRate),
    },
    battery_and_sync: {
      avg_wakeups_per_day: round4(avgWakeups),
      avg_sync_batches_per_day: round4(avgSyncBatches),
      avg_sync_bytes_kb_per_day: round4(avgSyncBytesKb),
      estimated_daily_drain_pct: round4(estDrain),
      within_budget: estDrain < 1.0,
    },
    life_rhythm: {
      dominant_wake_band: modeString(wakeBands),
      dominant_sleep_band: modeString(sleepBands),
      avg_streak_best: round4(avgStreak),
      avg_captures_per_day: round4(avgCaptures),
      avg_dormant_apps: round4(avgDormant),
    },
    routines: {
      total_runs: totalRuns,
      success_rate: round4(successRate),
      failure_recovery_rate: round4(failureRecoveryRate),
      crash_count: crashes,
    },
    anomalies,
    calibration_hints: hints,
    ...(comparison ? { comparison } : {}),
  };
}
