import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { FamilyApi, RequestFailure, serviceReference, Unverifiable, whoAmI } from "./client";
import { boundedJson } from "./response";
import type { ProofRequest } from "./schema";
import { account, approved, challenge, days, fresh, id, marker, view } from "../../testing/family";

const fetcher = vi.fn<typeof fetch>();
const json = (
  body: unknown,
  status = 200,
  type = "application/json",
  cache = "private, no-store",
) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": type, "Cache-Control": cache },
  });
const signal = () => new AbortController().signal;
const session = account();
const done = () => new Response(null, { status: 204, headers: { "Cache-Control": "no-store" } });
beforeEach(() => {
  fetcher.mockReset();
  vi.stubGlobal("fetch", fetcher);
});
afterEach(() => vi.unstubAllGlobals());

it("constrains all browser calls to the session origin and protects every mutation", async () => {
  const api = new FamilyApi(session);
  const device = { deviceId: id(), registeredAt: new Date().toISOString(), type: "phone" };
  const grant = approved({ ownerId: session.accountId });
  const receipt = { disabledAt: new Date().toISOString(), liveDataRemoved: true };
  fetcher
    .mockResolvedValueOnce(json(session, 200, "application/json;charset=UTF-8"))
    .mockResolvedValueOnce(json([]))
    .mockResolvedValueOnce(json([grant]))
    .mockResolvedValueOnce(json([device]))
    .mockResolvedValueOnce(done())
    .mockResolvedValueOnce(done())
    .mockResolvedValueOnce(done())
    .mockResolvedValueOnce(json(receipt, 202))
    .mockResolvedValueOnce(done());
  expect(await whoAmI(signal())).toEqual(session);
  expect(await api.grants(signal())).toEqual([]);
  expect(await api.outgoing(signal())).toEqual([grant]);
  expect(await api.devices(signal())).toEqual([device]);
  await api.active();
  await api.disable("devices", device.deviceId);
  await api.disable("grants", grant.grantId);
  expect(await api.stop("upload-policy")).toEqual(receipt);
  await api.logout();
  expect(fetcher.mock.calls.map(([url]) => String(url).slice("/dashboard/api/v1".length))).toEqual([
    "/me",
    "/grants",
    "/owner/grants",
    "/owner/devices",
    "/activity",
    "/owner/devices/" + device.deviceId,
    "/owner/grants/" + grant.grantId,
    "/owner/upload-policy",
    "/logout",
  ]);
  for (const [url, options] of fetcher.mock.calls) {
    expect(url).toMatch(/^\/dashboard\/api\/v1\//);
    expect(options).toMatchObject({
      cache: "no-store",
      redirect: "error",
      credentials: "same-origin",
      referrerPolicy: "no-referrer",
    });
    const headers = new Headers(options?.headers);
    expect(headers.has("Authorization")).toBe(false);
    if (options?.method) expect(headers.get("X-CSRF-TOKEN")).toBe(session.csrfToken);
  }
});

it("requires a real confirmation before describing a withdrawal as complete", async () => {
  const api = new FamilyApi(session);
  const incomplete = { disabledAt: new Date().toISOString(), liveDataRemoved: false };
  fetcher
    .mockResolvedValueOnce(json(incomplete, 202))
    .mockResolvedValueOnce(json({ ...incomplete, liveDataRemoved: true }, 200))
    .mockResolvedValueOnce(json({}, 200))
    .mockResolvedValueOnce(new Response(null, { status: 204 }));
  await expect(api.stop("account")).rejects.toThrow(Unverifiable);
  await expect(api.stop("upload-policy")).rejects.toThrow(Unverifiable);
  await expect(api.disable("grants", id())).rejects.toThrow(Unverifiable);
  await expect(api.logout()).rejects.toThrow(Unverifiable);
});

it("binds the proof to the exact path, scope, cursor, request body or stream", async () => {
  const v = view();
  const api = new FamilyApi(session);
  const { deviceId, proofKey, wrappingKey } = v.grant;
  const signer = { sign: vi.fn(async (_request: ProofRequest) => "local-proof") };
  const freshness = fresh();
  for (const reply of [
    json(v.grant, 201),
    json(freshness),
    json({ items: [], marker }),
    new Response(null, { status: 200 }),
  ]) {
    fetcher.mockResolvedValueOnce(json(challenge())).mockResolvedValueOnce(reply);
  }
  const code = "G".repeat(43);
  expect(await api.redeem(code, { deviceId, proofKey, wrappingKey }, signer, signal())).toEqual(
    v.grant,
  );
  const protectedView = api.view(v, signer);
  expect(await protectedView.freshness(signal())).toEqual(freshness);
  expect(await protectedView.records(signal(), marker)).toEqual({ items: [], marker });
  await protectedView.updates(signal());
  const base = "/dashboard/api/v1/grants/" + v.grant.grantId + "/";
  const query = "?" + new URLSearchParams(days);
  expect(signer.sign.mock.calls.map(([q]) => q.target)).toEqual([
    "/dashboard/api/v1/invitations/redeem",
    base + "freshness" + query,
    base + "records" + query + "&cursor=" + marker,
    base + "events" + query,
  ]);
  for (const [index, [request]] of signer.sign.mock.calls.entries()) {
    const [url, init] = fetcher.mock.calls[2 * index + 1];
    expect(request.target).toBe(url);
    expect(request.body).toBe(init?.body);
    expect(request.method).toBe(index === 0 ? "POST" : "GET");
    expect(Boolean(request.streamId)).toBe(index === 3);
    const headers = new Headers(init?.headers);
    expect(headers.get("X-Device-Proof")).toBe("local-proof");
    expect(headers.has("X-CSRF-TOKEN")).toBe(index === 0);
    expect(headers.get("Accept")).toBe(index === 3 ? "text/event-stream" : "application/json");
  }
});

it("measures the service clock on each challenge instead of assuming this computer's", async () => {
  const signer = { sign: vi.fn(async (_request: ProofRequest) => "local-proof") };
  const api = new FamilyApi(session).view(view(), signer);
  expect(api.offset()).toBe(0);
  const ahead = json(challenge());
  ahead.headers.set("Date", new Date(Date.now() + 45000).toUTCString());
  fetcher.mockResolvedValueOnce(ahead).mockResolvedValueOnce(json(fresh()));
  await api.freshness(signal());
  const measured = signer.sign.mock.calls[0][0].offset!;
  expect(Math.abs(measured - 45000)).toBeLessThanOrEqual(1500);
  expect(api.offset()).toBe(measured);
  // Without a usable Date header the browser falls back to its own clock.
  fetcher.mockResolvedValueOnce(json(challenge())).mockResolvedValueOnce(json(fresh()));
  await api.freshness(signal());
  expect(signer.sign.mock.calls[1][0].offset).toBe(0);
  expect(api.offset()).toBe(0);
});

it("never sends the second request when the view closes while signing", async () => {
  const abort = new AbortController();
  fetcher.mockResolvedValueOnce(json(challenge()));
  const api = new FamilyApi(session).view(view(), {
    sign: async () => {
      abort.abort();
      return "unused";
    },
  });
  await expect(api.records(abort.signal)).rejects.toThrow();
  expect(fetcher).toHaveBeenCalledOnce();
});

it("checks response metadata and rejects malformed, oversized or cacheable successful data", async () => {
  for (const r of [
    json(session, 200, "application/jsonp"),
    json(session, 200, "application/json", "public,no-store"),
    json(session, 200, "application/json", "no-store-extra"),
    json(session, 200, "application/json;charset=utf-16"),
    json(session, 206),
    json({ id: "wrong" }),
    json({ ...session, accountId: "bad" }),
  ]) {
    fetcher.mockResolvedValueOnce(r);
    await expect(whoAmI(signal())).rejects.toThrow(Unverifiable);
  }
  expect(
    await boundedJson(new Response("{}", { headers: { "Content-Length": "200" } }), 25),
  ).toBeNull();
  expect(await boundedJson(new Response("12345"), 4)).toBeNull();
  expect(await boundedJson(new Response(null))).toBeNull();
  expect(await boundedJson(new Response(new Uint8Array([34, 255, 34])))).toBeNull();
});

it("retains only allowlisted problem details and honors retry advice", async () => {
  const rid = id();
  const problem = {
    requestId: rid,
    status: 429,
    code: "retry_later",
    type: "urn:safekin:retry_later",
    title: "Too many requests",
  };
  const response = json(problem, 429, "application/problem+json");
  response.headers.set("Retry-After", "32");
  fetcher
    .mockResolvedValueOnce(response)
    .mockResolvedValueOnce(json(problem, 401, "application/problem+json"));
  await expect(whoAmI(signal())).rejects.toMatchObject({
    status: 429,
    retry: 32000,
    reason: "retry_later",
    requestId: rid,
    denied: false,
  });
  const error = await whoAmI(signal()).catch((err: unknown) => err);
  expect(error).toBeInstanceOf(RequestFailure);
  expect(error).toMatchObject({
    status: 401,
    denied: true,
    reason: undefined,
    requestId: undefined,
  });
  expect(JSON.stringify(error)).not.toContain(rid);
});

it("limits support references to the two known service responses with a random server ID", async () => {
  const ref = id();
  const safe = {
    requestId: ref,
    type: "urn:safekin:temporarily_unavailable",
    title: marker,
    status: 503,
    code: "temporarily_unavailable",
  };
  const asProblem = (override: object) =>
    json({ ...safe, ...override }, 503, "application/problem+json");
  const fail = () => whoAmI(signal()).catch((e: unknown) => e);
  fetcher.mockResolvedValueOnce(asProblem({}));
  const error = await fail();
  expect(serviceReference(error)).toBe(ref);
  expect(JSON.stringify(error)).not.toContain(marker);
  for (const override of [
    { requestId: marker },
    { requestId: "00000000-0000-1000-8000-000000000001" },
    { code: "unsupported" },
    { type: marker },
    { status: 500 },
  ]) {
    fetcher.mockResolvedValueOnce(asProblem(override));
    expect(serviceReference(await fail())).toBeUndefined();
  }
  expect(serviceReference(new RequestFailure(500, 0, ref, "request_failed"))).toBe(ref);
  expect(serviceReference(new RequestFailure(401, 0, ref, "request_failed"))).toBeUndefined();
  expect(serviceReference(new Error(ref))).toBeUndefined();
});
