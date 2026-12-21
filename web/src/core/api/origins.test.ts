import { describe, expect, it } from "vitest";
import { loopback, origins } from "./origins";
import { deployment } from "./deployment";

const web = "https://app.example.test";
const api = "https://phone.example.test";

describe("deployment origins", () => {
  it("stays on the loopback trial when a build names no origin", () => {
    expect(origins(undefined, undefined)).toBe(loopback);
    expect(deployment).toBe(loopback);
  });

  it("accepts two different https DNS origins", () => {
    expect(origins(web, api)).toEqual({ web, publisher: api });
  });

  it("stops when only one origin is named or both are the same", () => {
    expect(() => origins(web, undefined)).toThrow();
    expect(() => origins(undefined, api)).toThrow();
    expect(() => origins(web, "")).toThrow();
    expect(() => origins(web, web)).toThrow();
  });

  it.each([
    "http://app.example.test",
    "https://app.example.test:8443",
    "https://app.example.test/",
    "https://app.example.test/family",
    "https://user@app.example.test",
    "https://APP.example.test",
    "https://example",
    "https://192.0.2.10",
    "https://[2001:db8::1]",
    "https://app.example.123",
    "https://localhost.example.test",
    "https://app.localdomain",
    "https://app..example.test",
    "https://-app.example.test",
    " https://app.example.test",
    "https://app.example.test\n",
    "http://127.0.0.1:4173",
  ])("refuses %j as a staging origin", (value) => {
    expect(() => origins(value, api)).toThrow();
    expect(() => origins(web, value)).toThrow();
  });
});
