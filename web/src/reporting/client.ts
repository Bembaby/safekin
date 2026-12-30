import { boundedJson, media, uncached } from "../core/api/response";
import { z } from "../core/api/validation";
import type { components } from "./generated";

type Contract = components["schemas"];
export type Report = Contract["Report"];
export type FileStatus = Contract["FileStatus"];
export type Selection = Pick<Report, "id" | "start" | "end"> & { check: boolean };
export const dates = Array.from({ length: 7 }, (_, i) => "2026-12-0" + (i + 1));
export const original: Selection = { id: "week", start: dates[0], end: dates[6], check: false };

const ids = ["week", "zero", "empty", "invalid"] as const;
const file = z
  .strictObject({
    id: z.enum(ids),
    status: z.enum(["pending", "ready", "failed"]),
    code: z.literal("INVALID_FILE").nullable(),
  })
  .refine((f) => (f.status === "failed") === (f.code === "INVALID_FILE"));
const catalog = z.strictObject({
  exports: z
    .array(file)
    .length(ids.length)
    .refine((files) => files.every((f, i) => f.id === ids[i])),
}) satisfies z.ZodType<Contract["Catalog"]>;

const day = z.strictObject({
  date: z.iso.date(),
  steps: z.int().min(0).max(100000).nullable(),
});
const report = z.strictObject({
  id: z.enum(ids),
  source: z.literal("synthetic-combined-steps"),
  effectiveDate: z.literal("2026-12-08"),
  zone: z.literal("America/New_York"),
  start: z.iso.date(),
  end: z.iso.date(),
  days: z.array(day).min(1).max(7),
  recordedDays: z.int().min(0).max(7),
  missingDates: z.array(z.iso.date()).max(7),
  medianSteps: z.number().min(0).max(100000).nullable(),
  summary: z.string().min(1).max(300),
  check: z.enum(["off", "verified", "refused", "timeout", "invalid", "unavailable"]),
}) satisfies z.ZodType<Report>;

export class ReadError extends Error {
  constructor(
    readonly status: number,
    readonly reference?: string,
  ) {
    super("Cannot read the fictional report");
  }
}

async function read(code: string, url: string, signal: AbortSignal) {
  const response = await fetch(url, {
    signal: AbortSignal.any([signal, AbortSignal.timeout(8000)]),
    headers: { Authorization: "Bearer " + code },
    credentials: "omit",
    mode: "same-origin",
    redirect: "error",
    cache: "no-store",
  });
  const reference = z.uuid().safeParse(response.headers.get("X-Request-Id"));
  if (!response.ok || !uncached(response) || !media(response, "application/json")) {
    throw new ReadError(response.status, reference.data);
  }
  return boundedJson(response, 8192);
}

export async function listFiles(code: string, signal: AbortSignal) {
  return catalog.parse(await read(code, "/v1/exports", signal)).exports;
}

export async function getReport(code: string, selection: Selection, signal: AbortSignal) {
  const { id, start, end, check } = selection;
  const query = new URLSearchParams({ start, end, check: String(check) });
  const data = report.parse(await read(code, "/v1/exports/" + id + "/report?" + query, signal));
  const range = dates.filter((date) => date >= start && date <= end);
  const missing = data.days.filter((d) => d.steps === null);
  if (
    data.id !== id ||
    data.start !== start ||
    data.end !== end ||
    check !== (data.check !== "off") ||
    data.days.length !== range.length ||
    data.days.some((d, i) => d.date !== range[i]) ||
    data.recordedDays !== range.length - missing.length ||
    data.missingDates.length !== missing.length ||
    data.missingDates.some((date, i) => date !== missing[i].date)
  )
    throw new ReadError(502);
  return data;
}
