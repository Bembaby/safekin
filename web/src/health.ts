import visit from "../../contracts/fixtures/visit.json";
import type { components } from "./generated";

export type Delivery = components["schemas"]["Delivery"];
export type Metric = Delivery["metric"];
export type Days = (number | null)[];
export const labels = { steps: "Steps", sleep: "Sleep" };
export const scenarios = ["Original", "Corrected", "Zero steps", "More gaps"] as const;
export function sample(metric: Metric, scenario: number): Days {
  if (metric === "sleep") return [...visit.sleepMinutes];
  const data = [...visit.steps];
  if (scenario === 1) data[29] = 5600;
  if (scenario === 2) data[31] = 0;
  if (scenario === 3) data[29] = data[33] = null;
  return data;
}
export function compare(days: Days) {
  if (days.length !== 35) throw Error("Expected 35 closed days");
  function period(rows: Days) {
    const a = rows.filter((v) => v !== null).sort((a, b) => a - b);
    const n = a.length;
    return {
      count: n,
      median:
        n >= Math.ceil(rows.length * 0.7)
          ? (a[Math.floor(n / 2)] + a[Math.ceil(n / 2) - 1]) / 2
          : null,
    };
  }
  const recent = period(days.slice(-7)),
    earlier = period(days.slice(0, 28));
  const diff =
    recent.median !== null && earlier.median !== null ? recent.median - earlier.median : null;
  const percent =
    diff !== null && earlier.median ? Math.round((1000 * diff) / earlier.median) / 10 : null;
  return { recent, earlier, diff, percent };
}
export function dateAt(index: number, weekday = false) {
  const date = new Date(visit.today + "T00:00:00Z");
  date.setUTCDate(date.getUTCDate() + index - 35);
  return date.toLocaleDateString("en-US", {
    timeZone: "UTC",
    month: "short",
    day: "numeric",
    weekday: weekday ? "short" : undefined,
  });
}
export function format(v: number | null, m: Metric) {
  if (v === null) return "No record";
  return m === "steps" ? v.toLocaleString("en-US") : Math.floor(v / 60) + "h " + (v % 60) + "m";
}
export const source = (m: Metric) =>
  m === "steps"
    ? "Combined steps, may include phone"
    : "Sleep sessions by end date. May include awake time.";
