import { beforeEach, afterEach, it, expect, vi } from "vitest";
import { IDBFactory } from "fake-indexeddb";
import { compactVerify, exportJWK, generateKeyPair, importJWK } from "jose";
import { known, unlock } from "./keystore";
import { checkPairing } from "./revisions";
import { digest, sign } from "./protocol";
import { Unverifiable } from "../api/client";
import { approved, days, id, proof, site, view } from "../../testing/family";
import { publicKey } from "../api/schema";

const phrase = "Only for the synthetic test suite";
beforeEach(() => {
  vi.stubGlobal("self", { location: { origin: site } });
  vi.stubGlobal("indexedDB", new IDBFactory());
});
afterEach(() => vi.unstubAllGlobals());

it("binds a local key set to the origin, account and passphrase, then unwraps with export disabled", async () => {
  const account = id();
  expect(await known(account)).toBe(false);
  await expect(unlock(account, "short", true)).rejects.toThrow(Unverifiable);
  await expect(unlock(account, phrase, false)).rejects.toThrow(Unverifiable);
  const first = await unlock(account, phrase, true);
  expect(await known(account)).toBe(true);
  expect(await known(id())).toBe(false);
  for (const key of [first.storage, first.proof, first.recipient]) {
    expect(key.extractable).toBe(false);
    await expect(crypto.subtle.exportKey("jwk", key)).rejects.toThrow();
  }
  expect(first.proof.usages).toEqual(["sign"]);
  expect(first.recipient.usages).toEqual(["deriveBits"]);
  await expect(unlock(account, phrase, true)).rejects.toThrow(Unverifiable);
  await expect(unlock(account, phrase + " changed", false)).rejects.toThrow();
  const second = await unlock(account, phrase, false);
  expect(second.device).toEqual(first.device);
  const q = proof(view());
  const signed = await sign(first.device.deviceId, second.proof, q);
  const verified = await compactVerify(signed, await importJWK(first.device.proofKey, "ES256"));
  expect(verified.protectedHeader).toEqual({ typ: "safekin-proof+jwt", alg: "ES256" });
  expect(JSON.parse(new TextDecoder().decode(verified.payload))).toMatchObject({
    nonce: q.challenge.nonce,
    deviceId: first.device.deviceId,
    aud: site,
    target: q.target,
    digest: await digest(""),
  });
  await expect(
    sign(first.device.deviceId, second.proof, {
      ...q,
      challenge: { ...q.challenge, expiresAt: "2020-01-01T00:00:00Z" },
    }),
  ).rejects.toThrow();
  // A computer whose clock is 30 seconds behind the service signs with the measured difference.
  const ahead = {
    ...q,
    challenge: { ...q.challenge, expiresAt: new Date(Date.now() + 86000).toISOString() },
  };
  await expect(sign(first.device.deviceId, second.proof, ahead)).rejects.toThrow(Unverifiable);
  const corrected = await compactVerify(
    await sign(first.device.deviceId, second.proof, { ...ahead, offset: 30000 }),
    await importJWK(first.device.proofKey, "ES256"),
  );
  const iat = JSON.parse(new TextDecoder().decode(corrected.payload)).iat;
  expect(Math.abs(iat - (Date.now() + 30000) / 1000)).toBeLessThan(2);
  for (const offset of [NaN, Infinity, 86400001])
    await expect(sign(first.device.deviceId, second.proof, { ...q, offset })).rejects.toThrow(
      Unverifiable,
    );
  vi.stubGlobal("self", { location: { origin: "http://127.0.0.1:4100" } });
  expect(await known(account)).toBe(false);
  await expect(sign(first.device.deviceId, second.proof, q)).rejects.toThrow(Unverifiable);
});

it("does not persist an unconfirmed pairing or silently trust changed terms", async () => {
  const account = id();
  const keys = await unlock(account, phrase, true);
  const sender = await generateKeyPair("ES256");
  const grant = approved({
    ...keys.device,
    recipientId: account,
    phoneSigning: publicKey.parse(await exportJWK(sender.publicKey)),
  });
  const { hash, paired } = await checkPairing(keys, grant);
  expect(paired).toBe(false);
  await expect(checkPairing(keys, grant, "Z".repeat(43))).rejects.toThrow(Unverifiable);
  expect((await checkPairing(keys, grant)).paired).toBe(false);
  expect(await checkPairing(keys, grant, hash)).toEqual({ hash, paired: true });
  const recovered = await unlock(account, phrase, false);
  expect(await checkPairing(recovered, { ...grant, version: 3 })).toEqual({ hash, paired: true });
  for (const change of [
    { scopes: [days] },
    { generation: id() },
    { ownerId: id() },
    { recipientId: id() },
  ]) {
    await expect(checkPairing(recovered, { ...grant, ...change })).rejects.toThrow();
  }
  expect((await checkPairing(recovered, { ...grant, grantId: id() })).paired).toBe(false);
});

it("concurrent creation never overwrites a keyset already added by another tab", async () => {
  const account = id();
  const settled = await Promise.allSettled([
    unlock(account, phrase, true),
    unlock(account, phrase, true),
  ]);
  const fulfilled = settled.filter((item) => item.status === "fulfilled");
  expect(fulfilled).toHaveLength(1);
  const read = await unlock(account, phrase, false);
  expect(read.device).toEqual(fulfilled[0].value.device);
});
