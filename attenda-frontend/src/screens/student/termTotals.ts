import type { Summary } from "@/types/reporting";

export function termTotals(rows: Summary[]) {
  let total = 0, attended = 0, late = 0, absent = 0;
  for (const row of rows) {
    total += row.effectivePeriods;
    attended += Math.max(0, row.effectivePeriods - row.convertedAbsentCount);
    late += row.lateCount;
    absent += row.convertedAbsentCount;
  }
  return { total, attended, late, absent, rate: total ? (attended * 100 / total).toFixed(1) : null };
}
