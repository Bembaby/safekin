import { bytes, digest } from "./protocol";
import { store, type Protected } from "./indexed";
import type { PublicDevice } from "../api/schema";
import { publicKey } from "../api/schema";
import { Unverifiable } from "../api/client";

interface LocalKeyset {
  device: PublicDevice;
  salt: Uint8Array<ArrayBuffer>;
  proof: Protected;
  recipient: Protected;
}
export interface OpenKeys {
  account: string;
  device: PublicDevice;
  proof: CryptoKey;
  recipient: CryptoKey;
  storage: CryptoKey;
}
export const scope = (account: string) =>
  digest("safekin-browser-v1\n" + self.location.origin + "\n" + account);

export async function known(account: string) {
  return !!(await store<LocalKeyset>(await scope(account)));
}

async function derive(phrase: string, salt: Uint8Array<ArrayBuffer>) {
  if (phrase.length < 12 || phrase.length > 128) throw new Unverifiable();
  const material = bytes(phrase.normalize("NFC"));
  try {
    const key = await crypto.subtle.importKey("raw", material, "PBKDF2", false, ["deriveKey"]);
    return crypto.subtle.deriveKey(
      { name: "PBKDF2", salt, iterations: 600000, hash: "SHA-256" },
      key,
      { name: "AES-GCM", length: 256 },
      false,
      ["wrapKey", "unwrapKey", "encrypt", "decrypt"],
    );
  } finally {
    material.fill(0);
  }
}
export const enc = (label: string, iv = crypto.getRandomValues(new Uint8Array(12))) => ({
  name: "AES-GCM",
  additionalData: bytes(label),
  iv,
  tagLength: 128,
});
const curve = (name: string) => ({ name, namedCurve: "P-256" });
async function seal(key: CryptoKey, storage: CryptoKey, label: string): Promise<Protected> {
  const options = enc(label);
  return { iv: options.iv, value: await crypto.subtle.wrapKey("pkcs8", key, storage, options) };
}
async function create(
  scope: string,
  storage: CryptoKey,
  salt: Uint8Array<ArrayBuffer>,
): Promise<LocalKeyset> {
  // Exportable only during first wrapping inside this worker. For use, unwrap with extractable=false.
  const [proof, recipient] = await Promise.all([
    crypto.subtle.generateKey(curve("ECDSA"), true, ["sign", "verify"]),
    crypto.subtle.generateKey(curve("ECDH"), true, ["deriveBits"]),
  ]);
  const view = async (key: CryptoKey) => {
    const { kty, crv, x, y } = await crypto.subtle.exportKey("jwk", key);
    return publicKey.parse({ kty, crv, x, y });
  };
  const device = {
    deviceId: crypto.randomUUID(),
    proofKey: await view(proof.publicKey),
    wrappingKey: await view(recipient.publicKey),
  };
  const label = scope + "|" + JSON.stringify(device);
  const record = {
    salt,
    device,
    proof: await seal(proof.privateKey, storage, label + "|proof"),
    recipient: await seal(recipient.privateKey, storage, label + "|recipient"),
  };
  await store(scope, record);
  return record;
}
export async function unlock(account: string, phrase: string, setup: boolean): Promise<OpenKeys> {
  const namespace = await scope(account);
  const cached = await store<LocalKeyset>(namespace);
  if (setup === !!cached) throw new Unverifiable();
  const salt = cached?.salt ?? crypto.getRandomValues(new Uint8Array(32));
  const storage = await derive(phrase, salt);
  const saved = cached ?? (await create(namespace, storage, salt));
  const label = namespace + "|" + JSON.stringify(saved.device);
  const proof = await crypto.subtle.unwrapKey(
    "pkcs8",
    saved.proof.value,
    storage,
    enc(label + "|proof", saved.proof.iv),
    curve("ECDSA"),
    false,
    ["sign"],
  );
  const recipient = await crypto.subtle.unwrapKey(
    "pkcs8",
    saved.recipient.value,
    storage,
    enc(label + "|recipient", saved.recipient.iv),
    curve("ECDH"),
    false,
    ["deriveBits"],
  );
  if (proof.extractable || recipient.extractable) throw new Unverifiable();
  return { account, device: saved.device, storage, proof, recipient };
}
