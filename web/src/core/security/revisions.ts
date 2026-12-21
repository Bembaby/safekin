import { z } from "../api/validation";
import { Unverifiable } from "../api/client";
import type { Grant, View } from "../api/schema";
import { store, replace, type Protected } from "./indexed";
import { enc, scope, type OpenKeys } from "./keystore";
import {
  advances,
  bytes,
  digest,
  pairing,
  validView,
  type Checkpoints,
  type Remembered,
} from "./protocol";

const fingerprint = z.string().regex(/^[A-Za-z0-9_-]{43}$/);
const checkpoint = z.strictObject({
  record: fingerprint,
  revision: z.int().min(1).max(2147483647),
  signature: fingerprint,
});
const pin = z.strictObject({
  format: z.literal(1),
  hash: fingerprint,
  entries: z.array(z.tuple([fingerprint, checkpoint])).max(180),
});
type Verified = z.infer<typeof pin>;

// The trial accepts at most two fixed 90-day summary ranges. Pad the encrypted pin to avoid
// disclosing how many signed days the viewer has already checked through the size of this entry.
const width = 40960;

async function binding(keys: OpenKeys, grant: Grant) {
  const hash = await pairing(grant, keys.device, keys.account);
  const index = await digest("pair-v1|" + (await scope(keys.account)) + "|" + grant.grantId);
  return { hash, index, key: keys.storage };
}
type Pin = Awaited<ReturnType<typeof binding>>;

async function protect(local: Pin, data: Verified): Promise<Protected> {
  const serialized = JSON.stringify(pin.parse(data));
  if (serialized.length > width) throw new Unverifiable();
  const options = enc(local.index);
  const plain = bytes(serialized.padEnd(width));
  try {
    return { iv: options.iv, value: await crypto.subtle.encrypt(options, local.key, plain) };
  } finally {
    plain.fill(0);
  }
}

async function load(local: Pin) {
  const saved = await store<Protected>(local.index);
  if (saved === undefined) return;
  if (saved.iv.byteLength !== 12 || ![59, width + 16].includes(saved.value.byteLength)) {
    throw new Unverifiable();
  }
  const plain = new Uint8Array(
    await crypto.subtle.decrypt(enc(local.index, saved.iv), local.key, saved.value),
  );
  try {
    const text = new TextDecoder("utf-8", { fatal: true }).decode(plain);
    // The first trial format protected just the compared digest, with no prior revision history.
    const data: Verified =
      text === local.hash ? { format: 1, hash: text, entries: [] } : pin.parse(JSON.parse(text));
    const entries = new Map(data.entries);
    if (data.hash !== local.hash || entries.size !== data.entries.length) throw new Unverifiable();
    return { saved, entries };
  } finally {
    plain.fill(0);
  }
}

export async function checkPairing(keys: OpenKeys, grant: Grant, confirm?: string) {
  const local = await binding(keys, grant);
  const { hash, index } = local;
  if (await load(local)) return { hash, paired: true };
  if (confirm === undefined) return { hash, paired: false };
  if (confirm !== hash) throw new Unverifiable();
  await store(index, await protect(local, { format: 1, hash, entries: [] }));
  return { hash, paired: true };
}

/** The device worker holds the storage key. A reader learns only checkpoints for its active range. */
export async function openRevisions(keys: OpenKeys, view: View) {
  validView(view);
  const local = await binding(keys, view.grant);
  const current = await load(local);
  if (!current) throw new Unverifiable();
  const ids = new Map<string, string>();
  const checkpoints: Checkpoints = new Map();
  const s = view.scope;
  for (let t = Date.parse(s.from); t <= Date.parse(s.to); t += 86400000) {
    const day = new Date(t).toISOString().slice(0, 10);
    const slot = await digest(["safekin-seen-v1", local.hash, s.metric, s.kind, day].join("|"));
    ids.set(day, slot);
    const known = current.entries.get(slot);
    if (known) checkpoints.set(day, known);
  }

  // Check the latest state even if the reader saw nothing new. A different tab may already
  // have seen a correction or a signed removal while this view was decrypting earlier bytes.
  async function commit(next: Checkpoints) {
    if (!(next instanceof Map) || next.size > ids.size) throw new Unverifiable();
    const changes = new Map<string, Remembered>();
    for (const [day, value] of next) {
      const slot = ids.get(day);
      if (!slot) throw new Unverifiable();
      changes.set(slot, checkpoint.parse(value));
    }
    for (let attempt = 0; attempt < 4; attempt++) {
      validView(view);
      const state = await load(local);
      if (!state) throw new Unverifiable();
      let changed = false;
      for (const slot of ids.values()) {
        const previous = state.entries.get(slot);
        const update = changes.get(slot);
        if (previous && (!update || !advances(previous, update))) throw new Unverifiable();
        if (update && update.revision !== previous?.revision) {
          state.entries.set(slot, update);
          changed = true;
        }
      }
      if (!changed) return;
      const sealed = await protect(local, {
        format: 1,
        hash: local.hash,
        entries: [...state.entries],
      });
      if (await replace(local.index, state.saved, sealed)) return;
    }
    throw new Unverifiable();
  }
  return { checkpoints, commit };
}
