import type { Grant, Metric, Scope } from "../../core/api/schema";
export const periods = [
  "7 days",
  "14 days",
  "30 days",
  "90 days",
  "6 months",
  "12 months",
  "Custom",
] as const;
export type Period = (typeof periods)[number];
const date = (d: Date) => d.toISOString().slice(0, 10);
const day = (v: string) =>
  /^\d{4}-\d{2}-\d{2}$/.test(v) && Number.isFinite(Date.parse(v)) && date(new Date(v)) === v;
export function bounds(grant: Grant, metric: Metric) {
  const right = grant.scopes.find((s) => s.metric === metric);
  if (!right) return;
  const from = right.from > grant.oldestDay ? right.from : grant.oldestDay;
  const to = right.to < grant.latestDay ? right.to : grant.latestDay;
  if (from <= to) return { metric, from, to, kind: "summary" as const };
}
export function range(
  allowed: Scope,
  period: Period,
  custom?: { from: string; to: string },
): Scope | undefined {
  if (period === "Custom") {
    if (
      !custom ||
      !day(custom.from) ||
      !day(custom.to) ||
      custom.from < allowed.from ||
      custom.to > allowed.to ||
      custom.from > custom.to
    )
      return;
    return { ...allowed, ...custom };
  }
  const start = new Date(allowed.to);
  const duration = Number.parseInt(period);
  if (period.includes("months")) {
    const day = start.getUTCDate();
    start.setUTCDate(1);
    start.setUTCMonth(start.getUTCMonth() - duration);
    const last = new Date(
      Date.UTC(start.getUTCFullYear(), start.getUTCMonth() + 1, 0),
    ).getUTCDate();
    start.setUTCDate(Math.min(day, last) + 1);
  } else start.setUTCDate(start.getUTCDate() - duration + 1);
  return { ...allowed, from: date(start) > allowed.from ? date(start) : allowed.from };
}
