import { afterEach, expect, it, vi } from "vitest";
import { publish, read, withdraw } from "./api";
import { sample, type Delivery } from "./health";

const grantId = crypto.randomUUID();
const headers = { "Content-Type": "application/json", "Cache-Control": "no-store" };
function reply(body: unknown) {
  return new Response(JSON.stringify(body), { headers });
}
afterEach(() => vi.unstubAllGlobals());
it("sends encrypted bytes only, keeps the key non-exportable, rejects metadata changes and requires a 204 on withdrawal", async () => {
  let stored: Delivery;
  const csrf = "dummy-session-value";
  let withdrawn = false;
  const fetcher = vi.fn<typeof fetch>().mockImplementation(async (path, init) => {
    if (path === "/lab/v1/session") return reply({ csrf });
    if (path === "/lab/v1/grants") {
      expect(new Headers(init?.headers).get("X-CSRF-TOKEN")).toBe(csrf);
      stored = JSON.parse(String(init?.body));
      const now = Date.now();
      return reply({
        grantId,
        acceptedAt: new Date(now).toISOString(),
        expiresAt: new Date(now + 900000).toISOString(),
      });
    }
    expect(path).toBe("/lab/v1/grants/" + grantId);
    if (init?.method === "DELETE") {
      expect(new Headers(init.headers).get("X-CSRF-TOKEN")).toBe(csrf);
      withdrawn = true;
      return new Response(null, { status: 204, headers });
    }
    if (withdrawn) return new Response(null, { status: 403 });
    return reply(stored);
  });
  vi.stubGlobal("fetch", fetcher);
  const days = sample("steps", 2);
  const grant = await publish("steps", days);
  expect(Object.keys(stored!).sort()).toEqual(["ciphertext", "deliveryId", "metric"]);
  expect(stored!.ciphertext.split(".")).toHaveLength(5);
  expect(grant.key.extractable).toBe(false);
  expect(await read(grant)).toEqual(days);
  fetcher.mockResolvedValueOnce(reply({ ...stored!, metric: "sleep" }));
  await expect(read(grant)).rejects.toThrow("Unexpected delivery");
  fetcher.mockResolvedValueOnce(reply({ ...stored!, ciphertext: "unverified" }));
  await expect(read(grant)).rejects.toThrow();
  fetcher.mockResolvedValueOnce(reply({}));
  await expect(withdraw(grant)).rejects.toThrow();
  await withdraw(grant);
  await expect(read(grant)).rejects.toThrow();
});
it("does not accept a receipt extending the reviewed lifetime of the example", async () => {
  const fetcher = vi
    .fn<typeof fetch>()
    .mockResolvedValueOnce(reply({ csrf: "test" }))
    .mockResolvedValueOnce(
      reply({
        grantId,
        acceptedAt: new Date().toISOString(),
        expiresAt: new Date(Date.now() + 3600000).toISOString(),
      }),
    );
  vi.stubGlobal("fetch", fetcher);
  await expect(publish("sleep", sample("sleep", 0))).rejects.toThrow("Invalid expiration");
});
