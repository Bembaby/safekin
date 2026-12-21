import type { DisplayDay, Metric } from "../../core/api/schema";
const date = new Intl.DateTimeFormat("en-US", {
  month: "short",
  day: "numeric",
  year: "numeric",
  timeZone: "UTC",
});
const short = new Intl.DateTimeFormat("en-US", { month: "short", day: "numeric", timeZone: "UTC" });
const local = new Intl.DateTimeFormat("en-US", {
  month: "short",
  day: "numeric",
  hour: "numeric",
  minute: "2-digit",
  second: "2-digit",
  timeZoneName: "short",
});
export const reportDay = (value?: string) =>
  value ? date.format(new Date(value)) : "No covered day";
export const calendar = (value: string) => short.format(new Date(value));
export const timeLabel = (value?: string) =>
  value ? local.format(new Date(value)) : "No change received";
export const metricName = (metric: Metric) => (metric === "steps" ? "Steps" : "Sleep sessions");
export const units = (metric: Metric) => (metric === "steps" ? "steps" : "in recorded sessions");
export function number(value: number, metric: Metric) {
  if (metric === "steps") return value.toLocaleString("en-US");
  const h = Math.floor(value / 3600);
  const m = Math.floor((value % 3600) / 60);
  const s = value % 60;
  return [h + "h", m + "m", s ? s + "s" : null].filter(Boolean).join(" ");
}
export function label(row: DisplayDay, metric: Metric) {
  switch (row.status) {
    case "available":
      return number(row.value, metric) + " " + units(metric);
    case "missing":
      return "No recorded data";
    case "waiting":
      return "Waiting for access key";
    case "withdrawn":
      return "Day withdrawn";
    case "invalid":
      return "Unable to verify";
  }
}
export const shortId = (id: string) => id.slice(0, 8).toUpperCase();
export const profile = (id: string) => "Demo wearer " + shortId(id);
export const group = (text: string) => text.match(/.{1,4}/g)?.join(" ") ?? "";
