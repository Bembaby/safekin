import { it, expect } from "vitest";
import type { Grant, Scope } from "../../core/api/schema";
import { bounds, range } from "./range";
const window: Scope = { metric: "steps", kind: "summary", from: "2026-01-01", to: "2026-03-10" };
it("intersects the grant with currently retained, closed days", () => {
  const grant = { scopes: [window], oldestDay: "2026-02-28", latestDay: "2026-03-07" } as Grant;
  expect(bounds(grant, "steps")).toEqual({ ...window, from: "2026-02-28", to: "2026-03-07" });
  expect(bounds(grant, "sleep")).toBeUndefined();
  expect(bounds({ ...grant, oldestDay: "2026-03-11" }, "steps")).toBeUndefined();
});
it("uses inclusive calendar days across daylight saving and caps the period", () => {
  expect(range(window, "7 days")?.from).toBe("2026-03-04");
  expect(range(window, "14 days")?.from).toBe("2026-02-25");
  expect(range(window, "90 days")?.from).toBe(window.from);
  const wide = { ...window, from: "2023-01-01", to: "2024-08-31" };
  expect(range(wide, "6 months")?.from).toBe("2024-03-01");
  expect(range(wide, "12 months")?.from).toBe("2023-09-01");
});
it("accepts one day while rejecting impossible, incomplete and out-of-range edits", () => {
  expect(range(window, "Custom", { from: window.to, to: window.to })).toEqual({
    ...window,
    from: window.to,
  });
  expect(range(window, "Custom")).toBeUndefined();
  for (const from of ["2026-02-29", "2026-02-31", "2025-12-31", "2026-03-11", "2026-01", ""]) {
    expect(range(window, "Custom", { from, to: window.to })).toBeUndefined();
  }
});
