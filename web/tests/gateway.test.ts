import { describe, expect, it, vi } from "vitest";
import { createLogger } from "vite";
import { selectSession, runtimeLogger } from "../local-gateway";

describe("local service isolation", () => {
  const lab = "SAFEKIN_LAB=syntheticdemo12345";
  const family = "__Host-safekin=syntheticfamily12345";
  it.each([
    ["SAFEKIN_LAB", lab],
    ["__Host-safekin", family],
  ] as const)("only sends %s to its own service", (name, expected) => {
    const headers = {
      cookie: family + "; other=value; " + lab,
      "x-forwarded-host": "another",
      "proxy-authorization": "other",
      forwarded: "another",
      "content-type": "application/json",
    };
    expect(selectSession(headers, name)).toBe(true);
    expect(headers).toEqual({ cookie: expected, "content-type": "application/json" });
  });
  it("omits foreign sessions, blocks ambiguous cookies and never accepts a bearer header", () => {
    const unrelated = { cookie: family };
    expect(selectSession(unrelated, "SAFEKIN_LAB")).toBe(true);
    expect(unrelated).toEqual({});
    expect(selectSession({ cookie: lab + "; " + lab }, "SAFEKIN_LAB")).toBe(false);
    expect(selectSession({ cookie: family + ", " + lab }, "__Host-safekin")).toBe(false);
    expect(selectSession({ cookie: family, authorization: "wrong client" }, "__Host-safekin")).toBe(
      false,
    );
  });
  it("discards URLs and nested errors before logging", () => {
    const out = vi.fn();
    const logger = runtimeLogger({ ...createLogger(), warn: out, warnOnce: out, error: out });
    const msg = "http proxy error: /dashboard/oidc/callback?code=synthetic";
    logger.error(msg, { error: new Error(msg) });
    logger.warn(msg);
    logger.warnOnce(msg);
    expect(out).toHaveBeenCalledTimes(3);
    expect(JSON.stringify(out.mock.calls)).not.toContain("synthetic");
  });
});
