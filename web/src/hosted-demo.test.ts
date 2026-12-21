import { afterEach, expect, it, vi } from "vitest";
import { sample } from "./health";

afterEach(() => {
  vi.unstubAllGlobals();
  vi.unstubAllEnvs();
  vi.useRealTimers();
  vi.resetModules();
});

it("keeps the hosted demo local to the tab and enforces expiry and withdrawal without any API", async () => {
  vi.stubEnv("MODE", "demo");
  vi.stubGlobal("fetch", vi.fn());
  vi.useFakeTimers({ toFake: ["Date"] });
  const { publish, read, withdraw } = await import("./api");
  const days = sample("sleep", 0);
  const grant = await publish("sleep", days);
  expect(grant.key.extractable).toBe(false);
  expect(await read(grant)).toEqual(days);
  await expect(read({ ...grant })).rejects.toThrow();
  await withdraw(grant);
  await expect(read(grant)).rejects.toThrow();
  const expiring = await publish("sleep", days);
  vi.setSystemTime(expiring.expires);
  await expect(read(expiring)).rejects.toThrow();
  expect(fetch).not.toHaveBeenCalled();
});
