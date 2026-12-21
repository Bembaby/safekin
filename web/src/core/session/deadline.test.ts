import { expect, it } from "vitest";
import { lease } from "./deadline";
import type { Freshness, Scope } from "../api/schema";
import { Unverifiable } from "../api/client";

const origin = Date.parse("2026-12-15T10:24:36.000Z");
const at = (offset: number) => new Date(origin + offset).toISOString();
const start = { wall: origin, steady: 320 };
const scope: Scope = { from: "2026-12-01", to: "2026-12-07", metric: "steps", kind: "summary" };
const info: Freshness = {
  checkedAt: at(100),
  recheckBy: at(60100),
  latestCoveredDay: scope.to,
  marker: "a".repeat(43),
};
const timed = (offset: number, drift = 0) => ({
  wall: start.wall + offset,
  steady: start.steady + offset + drift,
});
it("charges transit time even if the server decided after the request started", () => {
  const remain = lease(start, info, at(63000), scope);
  expect(remain(timed(9000))).toBe(51000);
  expect(remain(timed(9000, 1000))).toBe(50000);
  expect(remain(timed(59999))).toBe(1);
  expect(remain(timed(60000))).toBe(0);
});
it("observes a shorter deadline even after the system clock steps", () => {
  const remain = lease(
    start,
    { ...info, checkedAt: at(-100), recheckBy: at(3900) },
    at(3900),
    scope,
  );
  expect(remain(timed(1000))).toBe(2900);
  expect(remain(timed(3900))).toBe(0);
  expect(remain(timed(400, -500))).toBe(0);
  expect(remain(timed(2800, -2600))).toBe(0);
  expect(remain(timed(-1))).toBe(0);
  expect(remain(timed(2500, 3000))).toBe(0);
});
it.each([
  { checkedAt: "invalid" },
  { checkedAt: at(-5000) },
  { recheckBy: at(100) },
  { recheckBy: at(60101) },
  { lastChangedAt: at(1101) },
  { latestCoveredDay: "2026-12-08" },
  { latestCoveredDay: "2026-11-30" },
])("rejects untrustworthy timing or unrequested dates %#", (invalid) => {
  expect(() => lease(start, { ...info, ...invalid }, at(84000), scope)).toThrow(Unverifiable);
});
it("fails closed on a missing or shorter grant deadline", () => {
  expect(() => lease(start, info, "", scope)).toThrow(Unverifiable);
  expect(() => lease(start, info, at(20000), scope)).toThrow(Unverifiable);
});
it.each([30000, -30000, 600000, -600000])(
  "keeps a view when this computer's clock is %i ms behind the service",
  (offset) => {
    // The service answered 100 ms into the request by its own clock.
    const served = { ...info, checkedAt: at(offset + 100), recheckBy: at(offset + 60100) };
    const remain = lease(start, served, at(offset + 63000), scope, offset);
    expect(remain(timed(9000))).toBe(51000);
    expect(remain(timed(60000))).toBe(0);
    // Assuming one clock either refuses the reply or closes the view at once.
    if (offset > 0) expect(lease(start, served, at(offset + 63000), scope)(timed(9000))).toBe(0);
    else expect(() => lease(start, served, at(offset + 63000), scope)).toThrow(Unverifiable);
  },
);
it("still refuses an earlier reply and a reply from the future on the service clock", () => {
  const offset = 30000;
  const stale = { ...info, checkedAt: at(offset - 2100), recheckBy: at(offset + 57900) };
  expect(() => lease(start, stale, at(offset + 63000), scope, offset)).toThrow(Unverifiable);
  const ahead = { ...info, checkedAt: at(offset + 3000), recheckBy: at(offset + 63000) };
  expect(lease(start, ahead, at(offset + 66000), scope, offset)(start)).toBe(0);
  expect(() => lease(start, info, at(63000), scope, NaN)).toThrow(Unverifiable);
});
it("rejects a server clock too far ahead and invalid elapsed time", () => {
  const remaining = lease(start, { ...info, checkedAt: at(3000) }, at(66000), scope);
  expect(remaining(start)).toBe(0);
  expect(remaining(timed(NaN))).toBe(0);
});
