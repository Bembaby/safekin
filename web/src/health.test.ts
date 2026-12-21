import { it, expect } from "vitest";
import { compare, dateAt, sample } from "./health";
import fixture from "../../contracts/fixtures/visit.json";

it("keeps dates and both denominators aligned", () => {
  const x = compare(sample("steps", 0));
  expect([dateAt(0), dateAt(28), dateAt(34)]).toEqual(["Nov 3", "Dec 1", "Dec 7"]);
  expect({
    recent: x.recent.median,
    earlier: x.earlier.median,
    recentCount: x.recent.count,
    earlierCount: x.earlier.count,
    change: x.percent,
  }).toEqual(fixture.expected);
});
it("distinguishes corrections, zero and missing records", () => {
  expect(compare(sample("steps", 1)).percent).toBe(-22.1);
  expect(compare(sample("steps", 2)).recent).toEqual({
    count: 7,
    median: 3800,
  });
  expect(compare(sample("steps", 3)).percent).toBeNull();
  expect(compare(sample("steps", 0)).recent.median).toBe(3900);
});
it("withholds percentages for a zero baseline or insufficient coverage", () => {
  const days = Array<number | null>(35).fill(0);
  days.fill(null, 0, 8).fill(1, 28).fill(null, 33);
  expect(compare(days)).toMatchObject({ diff: 1, percent: null });
  days[8] = null;
  expect(compare(days).diff).toBeNull();
});
