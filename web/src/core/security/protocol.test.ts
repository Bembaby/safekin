import { expect, it } from "vitest";
import {
  base64url,
  calculateJwkThumbprint,
  CompactEncrypt,
  CompactSign,
  exportJWK,
  generateKeyPair,
} from "jose";
import {
  publicKey,
  type View,
  type Grant,
  type ProofRequest,
  type EncryptedDay,
} from "../api/schema";
import {
  bytes,
  decryptDays,
  digest,
  pairing,
  validTarget,
  validView,
  type Checkpoints,
} from "./protocol";
import { Unverifiable } from "../api/client";

const origin = "http://127.0.0.1:18766";
const scope = { kind: "summary", metric: "steps", from: "2026-03-07", to: "2026-03-08" } as const;
const key = async (value: CryptoKey) => publicKey.parse(await exportJWK(value));
const id = () => crypto.randomUUID();
const sign = (key: CryptoKey, type: string, values: (string | number)[]) =>
  new CompactSign(bytes(values.join("\n")))
    .setProtectedHeader({ typ: type, alg: "ES256" })
    .sign(key);
async function example() {
  const sender = await generateKeyPair("ES256");
  const proof = await generateKeyPair("ES256");
  const viewer = await generateKeyPair("ECDH-ES");
  const grant: Grant = {
    state: "active",
    grantId: id(),
    ownerId: id(),
    recipientId: id(),
    phoneId: id(),
    deviceId: id(),
    generation: id(),
    version: 2,
    notice: "family-trial-v1",
    phoneSigning: await key(sender.publicKey),
    proofKey: await key(proof.publicKey),
    wrappingKey: await key(viewer.publicKey),
    scopes: [scope],
    oldestDay: scope.from,
    latestDay: scope.to,
    zone: "America/New_York",
    expiresAt: new Date((Math.floor(Date.now() / 1000) + 3600) * 1000).toISOString(),
  };
  const view: View = { grant, scope };
  const recordId = id();
  async function issue(
    revision: number,
    operation: "upsert" | "delete" = "upsert",
    unit = "steps",
    label: object = { source: "synthetic", calculation: "trial-v1" },
    size = 128,
  ): Promise<EncryptedDay> {
    const plaintext = bytes(
      JSON.stringify({ value: 0, unit, quality: "complete", ...label }).padEnd(size),
    );
    const cek = crypto.getRandomValues(new Uint8Array(32));
    const ciphertext =
      operation === "delete"
        ? undefined
        : await new CompactEncrypt(plaintext)
            .setProtectedHeader({ alg: "dir", enc: "A256GCM", typ: "safekin-day+jwe" })
            .encrypt(cek);
    const context = [origin, grant.ownerId, grant.phoneId, grant.generation, recordId];
    const signature = await sign(sender.privateKey, "safekin-record+jws", [
      "safekin-record-v1",
      ...context,
      "jose-v1",
      "steps",
      "summary",
      scope.to,
      grant.zone,
      operation,
      revision,
      await digest(ciphertext ?? ""),
    ]);
    const entry: EncryptedDay = {
      recordId,
      revision,
      metric: "steps",
      day: scope.to,
      kind: "summary",
      zone: grant.zone,
      operation,
      format: "jose-v1",
      ciphertext,
      signature,
    };
    if (operation === "delete") return entry;
    const wrappedKey = await new CompactEncrypt(cek)
      .setProtectedHeader({ alg: "ECDH-ES", enc: "A256GCM", typ: "safekin-key+jwe" })
      .encrypt(viewer.publicKey);
    const wrapSignature = await sign(sender.privateKey, "safekin-key+jws", [
      "safekin-key-v1",
      ...context,
      revision,
      await digest(signature),
      grant.grantId,
      grant.version,
      grant.recipientId,
      grant.deviceId,
      await calculateJwkThumbprint(grant.wrappingKey),
      await digest(wrappedKey),
    ]);
    return { ...entry, wrappedKey, wrapSignature };
  }
  const read = (items: EncryptedDay[], seen: Checkpoints = new Map(), as: View = view) =>
    decryptDays(as, items, viewer.privateKey, seen);
  return { view, issue, read };
}

it("shows a signed zero, a missing day, a pending envelope and a withdrawal distinctly", async () => {
  const { issue, read } = await example();
  const first = await issue(1);
  expect(await read([first])).toEqual([
    { day: scope.from, status: "missing" },
    { day: scope.to, status: "available", value: 0 },
  ]);
  expect(
    (await read([{ ...first, wrappedKey: undefined, wrapSignature: undefined }]))[1].status,
  ).toBe("waiting");
  expect((await read([await issue(2, "delete")]))[1].status).toBe("withdrawn");
});
it("blocks stale, removed and conflicting versions in a single active view", async () => {
  const { issue, read } = await example();
  const seen: Checkpoints = new Map();
  const prior = await issue(1);
  const newer = await issue(2);
  expect((await read([newer], seen))[1].status).toBe("available");
  expect((await read([prior], seen))[1].status).toBe("invalid");
  expect((await read([await issue(2)], seen))[1].status).toBe("invalid");
  expect((await read([], seen))[1].status).toBe("invalid");
  expect((await read([await issue(3, "delete")], seen))[1].status).toBe("withdrawn");
  expect((await read([newer], seen))[1].status).toBe("invalid");
});
it("will not open a record bound to a different account, grant, browser or revision", async () => {
  const { issue, read, view } = await example();
  const r = await issue(1);
  for (const name of ["ownerId", "phoneId", "grantId", "recipientId", "deviceId", "generation"]) {
    const different = { ...view, grant: { ...view.grant, [name]: id() } };
    expect((await read([r], new Map(), different))[1].status).toBe("invalid");
  }
  for (const item of [
    { ...r, revision: 2 },
    { ...r, ciphertext: r.ciphertext + "A" },
    { ...r, wrappedKey: r.wrappedKey + "A" },
    { ...r, recordId: id() },
    await issue(2, "upsert", "seconds"),
  ]) {
    expect((await read([item]))[1]).toEqual({ day: scope.to, status: "invalid" });
  }
});
it("opens a day from either known source and refuses any other provenance label", async () => {
  const { issue, read } = await example();
  const phone = { source: "health-connect-emulator", calculation: "phone-daily-v1" };
  expect((await read([await issue(1, "upsert", "steps", phone)]))[1]).toEqual({
    day: scope.to,
    status: "available",
    value: 0,
  });
  for (const label of [
    { source: "health-connect-emulator", calculation: "trial-v1" },
    { source: "synthetic", calculation: "phone-daily-v1" },
    { source: "health-connect", calculation: "phone-daily-v1" },
    { source: "synthetic" },
    { ...phone, device: "watch" },
  ]) {
    expect((await read([await issue(1, "upsert", "steps", label)]))[1].status).toBe("invalid");
  }
});
it("refuses a day payload that is not the one fixed size", async () => {
  const { issue, read } = await example();
  for (const size of [0, 127, 129, 1024]) {
    const item = await issue(1, "upsert", "steps", undefined, size);
    expect((await read([item]))[1].status).toBe("invalid");
  }
});
it("keeps a day readable after the service re-encodes or flips its signature", async () => {
  const { issue, read } = await example();
  const honest = await issue(1);
  const [head, body, mark] = honest.signature.split(".");
  const raw = base64url.decode(mark);
  const order = BigInt("0xffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551");
  const hex = (part: Uint8Array) => [...part].map((b) => b.toString(16).padStart(2, "0")).join("");
  const s = (order - BigInt("0x" + hex(raw.slice(32)))).toString(16).padStart(64, "0");
  const twin = new Uint8Array(64);
  twin.set(raw.slice(0, 32));
  twin.set(
    s.match(/../g)!.map((pair) => parseInt(pair, 16)),
    32,
  );
  const last = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
  const loose = mark.slice(0, -1) + last[last.indexOf(mark.at(-1)!) ^ 1];
  for (const changed of [`${head}.${body}.${base64url.encode(twin)}`, `${head}.${body}.${loose}`]) {
    const seen: Checkpoints = new Map();
    expect((await read([{ ...honest, signature: changed }], seen))[1].status).toBe("invalid");
    expect((await read([honest], seen))[1].status).toBe("available");
  }
});
it("rejects duplicate dates, unrequested metrics and records outside the selected range", async () => {
  const { issue, read } = await example();
  const row = await issue(1);
  for (const items of [
    [row, row],
    [{ ...row, day: "2026-03-09" }],
    [{ ...row, metric: "sleep" as const }],
    [row, { ...row, day: scope.from }],
  ]) {
    await expect(read(items)).rejects.toThrow(Unverifiable);
  }
});
it("pins the complete comparison context including expiry and both public keys", async () => {
  const { view } = await example();
  const g = view.grant;
  const h = await pairing(g, g, g.recipientId);
  const changed = { ...g, expiresAt: new Date(Date.parse(g.expiresAt) + 1000).toISOString() };
  expect(await pairing(changed, g, g.recipientId)).not.toBe(h);
  expect(
    await pairing({ ...g, scopes: [{ ...scope, from: scope.to }] }, g, g.recipientId),
  ).not.toBe(h);
  await expect(pairing(g, g, id())).rejects.toThrow(Unverifiable);
  await expect(pairing(g, { ...g, wrappingKey: g.proofKey }, g.recipientId)).rejects.toThrow(
    Unverifiable,
  );
  await expect(pairing(g, { ...g, deviceId: id() }, g.recipientId)).rejects.toThrow(Unverifiable);
  expect(() => validView({ ...view, grant: { ...g, state: "pending" } })).toThrow(Unverifiable);
  expect(() => validView({ ...view, grant: { ...g, expiresAt: "2026-01-01T00:00:00Z" } })).toThrow(
    Unverifiable,
  );
});
it("restricts the worker signing interface to one view and exact request shapes", async () => {
  const { view } = await example();
  const prefix = "/dashboard/api/v1/grants/" + view.grant.grantId + "/";
  const query = "?" + new URLSearchParams(scope);
  const target = prefix + "records" + query;
  const proof: ProofRequest = {
    target,
    method: "GET",
    challenge: {
      nonce: "A".repeat(43),
      audience: "http://127.0.0.1:4173",
      expiresAt: view.grant.expiresAt,
    },
  };
  expect(() => validTarget(view, proof)).not.toThrow();
  expect(() =>
    validTarget(view, { ...proof, target: prefix + "events" + query, streamId: id() }),
  ).not.toThrow();
  for (const wrong of [
    target + "&from=" + scope.from,
    target + "?",
    target + "&cursor=a",
    target + "&extra=1",
    prefix + "events" + query,
    prefix + "freshness" + query + "&cursor=" + "X".repeat(43),
    target.replace("steps", "sleep"),
    target.replace(view.grant.grantId, id()),
  ]) {
    expect(() => validTarget(view, { ...proof, target: wrong })).toThrow(Unverifiable);
  }
  expect(() => validTarget(view, { ...proof, body: "{}" })).toThrow(Unverifiable);
  expect(() => validTarget(view, { ...proof, streamId: id() })).toThrow(Unverifiable);
});
