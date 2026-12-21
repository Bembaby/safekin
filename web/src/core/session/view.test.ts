import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { FamilyApi, RequestFailure, Unverifiable } from "../api/client";
import type { Vault } from "../security/keys";
import { ActiveView, type ViewState } from "./view";
import { account, fresh, marker, rows, view } from "../../testing/family";

const bridge = vi.hoisted(() => ({
  close: vi.fn(),
  display: vi.fn(),
  listen: vi.fn(),
}));
vi.mock("../security/keys", () => ({
  Reader: class {
    close = bridge.close;
    display = bridge.display;
  },
}));
vi.mock("../updates/hints", () => ({ listen: bridge.listen }));

const advance = async (t = 0) => vi.advanceTimersByTimeAsync(t);
const controllers = new Set<ActiveView>();
beforeEach(() => {
  vi.useFakeTimers();
  vi.setSystemTime(new Date("2026-11-09T09:00:00Z"));
  vi.stubGlobal("document", { visibilityState: "visible" });
  bridge.display.mockReset().mockResolvedValue(rows);
  bridge.listen.mockReset().mockReturnValue(new Promise(() => {}));
});
afterEach(() => {
  for (const c of controllers) c.close();
  controllers.clear();
  vi.useRealTimers();
  vi.unstubAllGlobals();
});
function setup() {
  const states: ViewState[] = [];
  const api = new FamilyApi(account());
  const bind = vi.fn().mockResolvedValue(undefined);
  type Calls = ReturnType<FamilyApi["view"]>;
  const updates = vi.fn<Calls["updates"]>().mockImplementation(async () => new Response());
  const freshness = vi.fn<Calls["freshness"]>().mockImplementation(async () => fresh());
  const records = vi.fn<Calls["records"]>().mockResolvedValue({ items: [], marker });
  vi.spyOn(api, "view").mockReturnValue({ updates, freshness, records, offset: () => 0 });
  const c = new ActiveView(api, { bind } as unknown as Vault, view(), (state) =>
    states.push(state),
  );
  controllers.add(c);
  return {
    updates,
    freshness,
    records,
    bind,
    c,
    states,
    last: () => states.at(-1),
    start: async () => {
      await c.start();
      await advance();
    },
  };
}

it("verifies the whole page set before showing it and reuses unchanged rows only while authorized", async () => {
  const s = setup();
  s.records.mockResolvedValueOnce({ items: [], marker, nextCursor: "C".repeat(43) });
  await s.start();
  expect(s.last()).toMatchObject({ kind: "ready", feed: "stream", rows });
  expect(s.records).toHaveBeenCalledTimes(2);
  expect(s.records.mock.calls[1][1]).toBe("C".repeat(43));
  expect(bridge.display).toHaveBeenCalledOnce();
  expect(s.freshness).toHaveBeenCalledTimes(2);
  s.c.refresh();
  await advance();
  expect(s.freshness).toHaveBeenCalledTimes(3);
  expect(bridge.display).toHaveBeenCalledOnce();
  s.c.close();
  expect(s.updates.mock.calls[0][0].aborted).toBe(true);
  expect(bridge.close).toHaveBeenCalledOnce();
  expect(vi.getTimerCount()).toBe(0);
});

it("drops a late decryption result when another view has already taken its place", async () => {
  const s = setup();
  let release!: () => void;
  bridge.display.mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        release = () => resolve(rows);
      }),
  );
  await s.start();
  expect(s.last()?.kind).toBe("loading");
  s.c.close();
  release();
  await advance();
  expect(s.states.some((v) => v.kind === "ready")).toBe(false);
  expect(s.freshness).toHaveBeenCalledOnce();
  expect(bridge.close).toHaveBeenCalledOnce();
});

it("erases rows immediately on a change hint, then checks permission again before revealing replacements", async () => {
  const s = setup();
  await s.start();
  s.freshness.mockResolvedValueOnce(fresh()).mockRejectedValueOnce(new RequestFailure(404));
  const refresh = bridge.listen.mock.calls[0][1] as () => void;
  refresh();
  expect(s.last()).toEqual({ kind: "loading" });
  await advance();
  expect(s.last()).toEqual({ kind: "closed", reason: "access" });
  expect(s.states.filter((v) => v.kind === "ready")).toHaveLength(1);
  expect(bridge.close).toHaveBeenCalledOnce();
});

it("ignores data from a changed snapshot and closes after a bounded number of restarts", async () => {
  const s = setup();
  s.records.mockResolvedValue({ items: [], marker: "Y".repeat(43) });
  await s.start();
  await advance(500);
  expect(s.records).toHaveBeenCalledTimes(4);
  expect(s.last()).toEqual({ kind: "closed", reason: "verification" });
  expect(bridge.display).not.toHaveBeenCalled();
});

it("rejects a cursor chain that exceeds three pages", async () => {
  const s = setup();
  s.records.mockResolvedValue({ items: [], marker, nextCursor: "B".repeat(43) });
  await s.start();
  expect(s.records).toHaveBeenCalledTimes(3);
  expect(s.last()).toEqual({ kind: "closed", reason: "verification" });
  expect(bridge.display).not.toHaveBeenCalled();
});

it("uses polling if the stream is down, then reconnects without a second reader", async () => {
  const s = setup();
  s.updates.mockRejectedValueOnce(new Error());
  await s.start();
  expect(s.last()).toMatchObject({ kind: "ready", feed: "polling" });
  await advance(3400);
  expect(s.last()).toMatchObject({ kind: "ready", feed: "stream" });
  expect(s.bind).toHaveBeenCalledOnce();
  expect(s.updates).toHaveBeenCalledTimes(2);
});

it("does not renew a lease on a retryable outage or poll before Retry-After", async () => {
  const s = setup();
  await s.start();
  s.freshness.mockRejectedValue(new RequestFailure(503, 90000));
  s.c.refresh();
  await advance();
  expect(s.last()).toMatchObject({ kind: "ready", feed: "interrupted" });
  s.c.refresh();
  await advance(59000);
  expect(s.freshness).toHaveBeenCalledTimes(3);
  await advance(1000);
  expect(s.last()).toEqual({ kind: "closed", reason: "expired" });
  expect(bridge.close).toHaveBeenCalledOnce();
  expect(vi.getTimerCount()).toBe(0);
});

it.each([
  [new RequestFailure(401), "session"],
  [new RequestFailure(403), "access"],
  [new RequestFailure(409), "verification"],
  [new RequestFailure(429, 3500), "network"],
  [new Unverifiable(), "verification"],
  [new TypeError(), "network"],
] as const)("clears protected state on a failed initial check %#", async (error, reason) => {
  const s = setup();
  s.freshness.mockRejectedValueOnce(error);
  await s.start();
  expect(s.last()).toEqual({ kind: "closed", reason });
  expect(s.records).not.toHaveBeenCalled();
});

it("cannot read after the stream explicitly denies authorization", async () => {
  const s = setup();
  s.updates.mockRejectedValueOnce(new RequestFailure(401));
  await s.start();
  expect(s.last()).toEqual({ kind: "closed", reason: "session" });
  expect(s.freshness).not.toHaveBeenCalled();
});

it("discards an older response and never displays a newer page under its earlier marker", async () => {
  const s = setup();
  s.freshness
    .mockResolvedValueOnce(fresh())
    .mockResolvedValueOnce(fresh({ marker: "M".repeat(43) }));
  await s.start();
  expect(s.last()?.kind).toBe("loading");
  await advance(125);
  expect(s.last()?.kind).toBe("ready");
  s.freshness.mockResolvedValueOnce(fresh({ checkedAt: new Date(Date.now() - 400).toISOString() }));
  s.c.refresh();
  await advance();
  expect(s.last()).toEqual({ kind: "closed", reason: "verification" });
});

it("retains only a support reference after closing a failed initial view", async () => {
  const s = setup();
  const ref = crypto.randomUUID();
  s.freshness.mockRejectedValueOnce(new RequestFailure(503, 60000, ref, "temporarily_unavailable"));
  await s.start();
  expect(s.last()).toEqual({ kind: "closed", reason: "network", reference: ref });
  expect(s.records).not.toHaveBeenCalled();
  expect(bridge.close).toHaveBeenCalledOnce();
});
