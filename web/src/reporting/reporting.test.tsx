// @vitest-environment jsdom
import { act, cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { App } from "./App";
import { dates, getReport, listFiles, original, type Report } from "./client";

const catalog = {
  exports: [
    { id: "week", status: "ready", code: null },
    { id: "zero", status: "ready", code: null },
    { id: "empty", status: "pending", code: null },
    { id: "invalid", status: "failed", code: "INVALID_FILE" },
  ],
};
const week: Report = {
  id: "week",
  source: "synthetic-combined-steps",
  zone: "America/New_York",
  effectiveDate: "2026-12-08",
  start: dates[0],
  end: dates[6],
  days: [4100, 3600, 4000, null, 5100, 3200, 3800].map((steps, i) => ({ date: dates[i], steps })),
  recordedDays: 6,
  missingDates: [dates[3]],
  medianSteps: 3900,
  summary: "Daily steps recorded on 6 of 7 days. The median was 3,900 steps.",
  check: "off",
};
function response(data: unknown, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Cache-Control": "no-store", "Content-Type": "application/json" },
  });
}
const request = vi.fn<typeof fetch>();
beforeEach(() => {
  vi.stubGlobal("fetch", request);
  request.mockReset();
});
afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

const button = (name: string | RegExp) => screen.getByRole("button", { name });
async function enter() {
  const user = userEvent.setup();
  render(<App />);
  await user.type(screen.getByLabelText("Local access code"), "sample{Enter}");
  return user;
}

it("allows only the reviewed catalog and same-origin uncached requests", async () => {
  const signal = new AbortController().signal;
  request
    .mockResolvedValueOnce(response(catalog))
    .mockResolvedValueOnce(response({ ...catalog, extra: true }))
    .mockResolvedValueOnce(response({ exports: [...catalog.exports].reverse() }));
  expect(await listFiles("sample", signal)).toEqual(catalog.exports);
  expect(request).toHaveBeenCalledWith(
    "/v1/exports",
    expect.objectContaining({
      credentials: "omit",
      mode: "same-origin",
      redirect: "error",
      cache: "no-store",
    }),
  );
  await expect(listFiles("sample", signal)).rejects.toThrow();
  await expect(listFiles("sample", signal)).rejects.toThrow();
});

it.each([
  { id: "zero" },
  { extra: "unsupported" },
  { source: "unknown" },
  { effectiveDate: "2026-12-07" },
  { recordedDays: 7 },
  { missingDates: [] },
  { check: "verified" },
  { days: [...week.days].reverse() },
])("rejects a mismatched report %#", async (patch) => {
  request.mockResolvedValueOnce(response({ ...week, ...patch }));
  await expect(getReport("sample", original, new AbortController().signal)).rejects.toThrow();
});

it("clears the code on rejection and never displays an untrusted error body", async () => {
  request.mockResolvedValueOnce(response({ reason: "do not display" }, 401));
  await enter();
  expect((await screen.findByRole("alert")).textContent).toContain("didn’t match");
  expect(screen.queryByText(/do not display/)).toBeNull();
  expect((screen.getByLabelText("Local access code") as HTMLInputElement).value).toBe("");
});

it("clears a report when a different file is pending or invalid, and closes on pagehide", async () => {
  request.mockResolvedValueOnce(response(catalog)).mockResolvedValueOnce(response(week));
  const user = await enter();
  await screen.findByText("3,900");
  expect(
    within(screen.getByRole("list", { name: "Steps by day" })).getAllByRole("listitem"),
  ).toHaveLength(7);
  await user.click(button(/No readings/));
  expect(screen.getByText("Waiting for this file")).toBeTruthy();
  expect(screen.queryByText("3,900")).toBeNull();
  await user.click(button(/Duplicate day/));
  expect(screen.getByText("Two totals for December 1")).toBeTruthy();
  expect(request).toHaveBeenCalledTimes(2);
  act(() => {
    window.dispatchEvent(new Event("pagehide"));
  });
  expect(screen.getByLabelText("Local access code")).toBeTruthy();
});

it("discards an older request that returns after switching files", async () => {
  let finish!: (result: Response) => void;
  const pending = new Promise<Response>((resolve) => {
    finish = resolve;
  });
  request.mockResolvedValueOnce(response(catalog)).mockReturnValueOnce(pending);
  const user = await enter();
  await screen.findByText(/Reading the selected days/);
  await user.click(button(/Duplicate day/));
  await act(async () => {
    finish(response(week));
    await pending;
  });
  expect(screen.queryByText("3,900")).toBeNull();
  expect(request.mock.calls[1][1]?.signal?.aborted).toBe(true);
});

it("checks the selected days and preserves the visit note after a refusal", async () => {
  request
    .mockResolvedValueOnce(response(catalog))
    .mockResolvedValueOnce(response(week))
    .mockResolvedValueOnce(response({ ...week, check: "refused" }));
  const user = await enter();
  await screen.findByText("3,900");
  await user.click(button("Check summary"));
  await screen.findByText(/provider declined/);
  expect(screen.getByText(week.summary)).toBeTruthy();
  expect(request.mock.calls[2][0]).toContain("check=true");
});
