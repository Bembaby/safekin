import { beforeEach, afterEach, it, expect, vi } from "vitest";
import { IDBFactory } from "fake-indexeddb";
import { exportJWK, generateKeyPair } from "jose";
import { approved, days, id, site } from "../../testing/family";
import { publicKey } from "../api/schema";
import { enc, scope, unlock } from "./keystore";
import { replace, store, type Protected } from "./indexed";
import { checkPairing, openRevisions } from "./revisions";
import { bytes, digest, type Checkpoints } from "./protocol";

beforeEach(() => {
  vi.stubGlobal("self", { location: { origin: site } });
  vi.stubGlobal("indexedDB", new IDBFactory());
});
afterEach(() => vi.unstubAllGlobals());

const phrase = "A fresh fictional browser example";
async function fixture(confirm = true) {
  const keys = await unlock(id(), phrase, true);
  const signer = await generateKeyPair("ES256");
  const grant = approved({
    ...keys.device,
    recipientId: keys.account,
    phoneSigning: publicKey.parse(await exportJWK(signer.publicKey)),
  });
  const hash = (await checkPairing(keys, grant)).hash;
  if (confirm) await checkPairing(keys, grant, hash);
  const index = await digest("pair-v1|" + (await scope(keys.account)) + "|" + grant.grantId);
  return { keys, view: { grant, scope: days }, index, hash };
}

const item = (revision: number, record = "R", signature = "S") => ({
  record: record.repeat(43),
  revision,
  signature: signature.repeat(43),
});
const one = (revision: number): Checkpoints => new Map([[days.from, item(revision)]]);

it("retains only scoped verification evidence across unlocks and rejects conflicting old views", async () => {
  const { keys, view, index } = await fixture();
  const initial = await store<Protected>(index);
  const original = await openRevisions(keys, view);
  const otherTab = await openRevisions(keys, view);
  await original.commit(one(1));
  await original.commit(one(2));
  for (const stale of [
    one(1),
    new Map(),
    new Map([[days.from, item(3, "B")]]),
    new Map([[days.from, item(2, "R", "T")]]),
  ]) {
    await expect(otherTab.commit(stale)).rejects.toThrow();
  }
  const reopened = await unlock(keys.account, phrase, false);
  const again = await openRevisions(reopened, view);
  expect(again.checkpoints).toEqual(one(2));
  await again.commit(one(2));
  const sleep = await openRevisions(reopened, { ...view, scope: { ...days, metric: "sleep" } });
  expect(sleep.checkpoints.size).toBe(0);
  const narrow = await openRevisions(reopened, { ...view, scope: { ...days, from: days.to } });
  expect(narrow.checkpoints.size).toBe(0);
  await expect(narrow.commit(one(3))).rejects.toThrow();
  const persisted = await store<Protected>(index);
  expect(Object.keys(persisted!).sort()).toEqual(["iv", "value"]);
  expect(persisted!.iv).not.toEqual(initial!.iv);
  expect(persisted!.value.byteLength).toEqual(initial!.value.byteLength);
  const check = new TextDecoder().decode(persisted!.value);
  for (const forbidden of [days.from, view.grant.grantId, item(2).record, "steps", phrase]) {
    expect(check).not.toContain(forbidden);
  }
});

it("merges disjoint tabs and never rolls back the winner of conflicting writes", async () => {
  const { keys, view } = await fixture();
  const [first, last] = await Promise.all(
    [days.from, days.to].map((day) =>
      openRevisions(keys, { ...view, scope: { ...days, from: day, to: day } }),
    ),
  );
  await Promise.all([first.commit(one(1)), last.commit(new Map([[days.to, item(8)]]))]);
  const both = await openRevisions(keys, view);
  expect(both.checkpoints.size).toBe(2);
  const settled = await Promise.allSettled([first.commit(one(4)), first.commit(one(3))]);
  expect(settled[0].status).toBe("fulfilled");
  expect((await openRevisions(keys, view)).checkpoints).toEqual(
    new Map([
      [days.from, item(4)],
      [days.to, item(8)],
    ]),
  );
});

it("requires the original authenticated pin and fails closed if its storage changes", async () => {
  const { keys, view, index, hash } = await fixture(false);
  await expect(openRevisions(keys, view)).rejects.toThrow();
  await checkPairing(keys, view.grant, hash);
  const reading = await openRevisions(keys, view);
  const saved = (await store<Protected>(index))!;
  const broken = { iv: saved.iv, value: saved.value.slice(0) };
  new Uint8Array(broken.value)[44] ^= 1;
  expect(await replace(index, saved, broken)).toBe(true);
  expect(await replace(index, saved, saved)).toBe(false);
  await expect(reading.commit(new Map())).rejects.toThrow();
  await expect(checkPairing(keys, view.grant, hash)).rejects.toThrow();
  await expect(openRevisions(keys, view)).rejects.toThrow();
});

it("upgrades a compared first-generation pin and rejects extra fields in a checkpoint", async () => {
  const { keys, view, index, hash } = await fixture(false);
  const options = enc(index);
  await store(index, {
    iv: options.iv,
    value: await crypto.subtle.encrypt(options, keys.storage, bytes(hash)),
  });
  const reader = await openRevisions(keys, view);
  expect(reader.checkpoints.size).toBe(0);
  const extra = { ...item(1), value: 4242 };
  await expect(reader.commit(new Map([[days.from, extra]]))).rejects.toThrow();
  await reader.commit(one(7));
  expect((await openRevisions(keys, view)).checkpoints).toEqual(one(7));
  expect((await store<Protected>(index))!.value.byteLength).toBeGreaterThan(59);
});
