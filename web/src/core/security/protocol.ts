import {
  base64url,
  calculateJwkThumbprint,
  compactDecrypt,
  compactVerify,
  decodeProtectedHeader,
  importJWK,
  SignJWT,
} from "jose";
import {
  clear,
  record,
  scope,
  grant,
  challenge as challengeSchema,
  type ProofRequest,
  type PublicDevice,
  type Grant,
  type View,
  type EncryptedDay,
  type DisplayDay,
} from "../api/schema";
import { Unverifiable } from "../api/client";
import { deployment } from "../api/deployment";

// The phone API origin that the sender signed for. Fixed when the bundle is built.
const host = deployment.publisher;
// Every day payload is padded to one size, so stored lengths say nothing about a value.
const payloadBytes = 128;
export const bytes = (s: string) => new TextEncoder().encode(s);
const decode = (b: Uint8Array) => new TextDecoder("utf-8", { fatal: true }).decode(b);
export async function digest(text: string) {
  return base64url.encode(new Uint8Array(await crypto.subtle.digest("SHA-256", bytes(text))));
}
const binding = (...fields: (string | number)[]) => fields.join("\n");
function check(pass: unknown): asserts pass {
  if (!pass) throw new Unverifiable();
}
export async function pairing(g: Grant, device: PublicDevice, account: string) {
  grant.parse(g);
  const [phone, proof, wrapping, localProof, localWrap] = await Promise.all(
    [g.phoneSigning, g.proofKey, g.wrappingKey, device.proofKey, device.wrappingKey].map((key) =>
      calculateJwkThumbprint(key),
    ),
  );
  check(
    account === g.recipientId &&
      device.deviceId === g.deviceId &&
      proof === localProof &&
      wrapping === localWrap &&
      proof !== wrapping,
  );
  const coverage = g.scopes
    .map((s) => [s.metric, s.kind, s.from, s.to].join(":"))
    .sort()
    .join(",");
  check(Date.parse(g.expiresAt) % 1000 === 0);
  return digest(
    binding(
      "safekin-pair-v1",
      host,
      g.ownerId,
      g.recipientId,
      g.generation,
      g.phoneId,
      phone,
      g.grantId,
      g.deviceId,
      proof,
      wrapping,
      g.zone,
      coverage,
      Date.parse(g.expiresAt) / 1000,
      g.notice,
    ),
  );
}
export async function sign(deviceId: string, key: CryptoKey, request: ProofRequest) {
  const { challenge, method, target, body } = request;
  const offset = request.offset ?? 0;
  check(Number.isFinite(offset) && Math.abs(offset) <= 86400000);
  // The service's time as this browser estimates it. A clock a few seconds off can still sign.
  const now = Date.now() + offset;
  const lifetime = Date.parse(challengeSchema.parse(challenge).expiresAt) - now;
  check(lifetime > 0 && lifetime <= 62000);
  check(
    challenge.audience === self.location.origin &&
      /^(?:\/dashboard\/api\/v1\/)/.test(target) &&
      target.length <= 1024,
  );
  return new SignJWT({
    nonce: challenge.nonce,
    aud: challenge.audience,
    method,
    target,
    digest: await digest(body ?? ""),
    deviceId,
    streamId: request.streamId,
    iat: Math.floor(now / 1000),
  })
    .setProtectedHeader({ alg: "ES256", typ: "safekin-proof+jwt" })
    .sign(key);
}
export function validView(view: View) {
  const g = grant.parse(view.grant);
  const s = scope.parse(view.scope);
  check(
    g.state === "active" &&
      Date.parse(g.expiresAt) > Date.now() &&
      s.from >= g.oldestDay &&
      s.to <= g.latestDay &&
      (Date.parse(s.to) - Date.parse(s.from)) / 86400000 < 90 &&
      g.scopes.some(
        (v) => v.metric === s.metric && v.kind === s.kind && v.from <= s.from && s.to <= v.to,
      ),
  );
}
export function validTarget({ grant: g, scope: s }: View, proof: ProofRequest) {
  const [target, query, extra] = proof.target.split("?");
  check(extra === undefined && query && !query.includes("#"));
  const params = new URLSearchParams(query);
  const path = "/dashboard/api/v1/grants/" + g.grantId + "/";
  const resource = target.slice(path.length);
  check(
    proof.method === "GET" &&
      proof.body === undefined &&
      target.startsWith(path) &&
      ["events", "records", "freshness"].includes(resource),
  );
  check((resource === "events") === (proof.streamId !== undefined));
  if (proof.streamId !== undefined)
    check(/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/.test(proof.streamId));
  if (params.has("cursor"))
    check(
      resource === "records" &&
        params.getAll("cursor").length === 1 &&
        /^[A-Za-z0-9_-]{43}$/.test(params.get("cursor") ?? ""),
    );
  for (const [key, value] of Object.entries(s))
    check(params.getAll(key).length === 1 && params.get(key) === value);
  for (const key of params.keys()) check(["from", "to", "kind", "metric", "cursor"].includes(key));
  check(new URLSearchParams(query).toString() === query);
}
export interface Remembered {
  record: string;
  revision: number;
  signature: string;
}
export type Checkpoints = Map<string, Remembered>;

export function advances(previous: Remembered, next: Remembered) {
  return (
    previous.record === next.record &&
    (previous.revision < next.revision ||
      (previous.revision === next.revision && previous.signature === next.signature))
  );
}
function header(compact: string, typ: string, alg: string, extra: string[] = []) {
  const h = decodeProtectedHeader(compact);
  check(
    h.typ === typ &&
      h.alg === alg &&
      Object.keys(h).sort().join(",") === ["typ", "alg", ...extra].sort().join(","),
  );
  if (extra.length) check(h.enc === "A256GCM");
}
async function verify(publicKey: CryptoKey, signature: string, type: string, expected: string) {
  header(signature, type, "ES256");
  const mark = signature.split(".")[2] ?? "";
  check(mark.length === 86 && base64url.encode(base64url.decode(mark)) === mark);
  const signed = await compactVerify(signature, publicKey, { algorithms: ["ES256"] });
  check(decode(signed.payload) === expected);
}
async function openDay(
  view: View,
  r: EncryptedDay,
  signing: CryptoKey,
  wrapping: CryptoKey,
  remember: Checkpoints,
): Promise<DisplayDay> {
  const g = view.grant;
  const day = r.day;
  const recordBinding = binding(
    "safekin-record-v1",
    host,
    g.ownerId,
    g.phoneId,
    g.generation,
    r.recordId,
    r.format,
    r.metric,
    r.kind,
    day,
    r.zone,
    r.operation,
    r.revision,
    await digest(r.ciphertext ?? ""),
  );
  await verify(signing, r.signature, "safekin-record+jws", recordBinding);
  const previous = remember.get(day);
  const signature = await digest(r.signature);
  // The checkpoint covers what was signed. Another valid signature over it is not a conflict.
  const checkpoint = {
    record: await digest(r.recordId),
    revision: r.revision,
    signature: await digest(recordBinding),
  };
  if (previous) check(advances(previous, checkpoint));
  remember.set(day, checkpoint);
  if (r.operation === "delete") return { day, status: "withdrawn" };
  if (!r.wrappedKey || !r.wrapSignature || !r.ciphertext) return { day, status: "waiting" };
  const wrapBinding = binding(
    "safekin-key-v1",
    host,
    g.ownerId,
    g.phoneId,
    g.generation,
    r.recordId,
    r.revision,
    signature,
    g.grantId,
    g.version,
    g.recipientId,
    g.deviceId,
    await calculateJwkThumbprint(g.wrappingKey),
    await digest(r.wrappedKey),
  );
  await verify(signing, r.wrapSignature, "safekin-key+jws", wrapBinding);
  header(r.wrappedKey, "safekin-key+jwe", "ECDH-ES", ["enc", "epk"]);
  header(r.ciphertext, "safekin-day+jwe", "dir", ["enc"]);
  const { plaintext: key } = await compactDecrypt(r.wrappedKey, wrapping, {
    keyManagementAlgorithms: ["ECDH-ES"],
    contentEncryptionAlgorithms: ["A256GCM"],
  });
  try {
    check(key.length === 32);
    const { plaintext } = await compactDecrypt(r.ciphertext, key, {
      keyManagementAlgorithms: ["dir"],
      contentEncryptionAlgorithms: ["A256GCM"],
    });
    try {
      check(plaintext.length === payloadBytes);
      const payload = clear.parse(JSON.parse(decode(plaintext)));
      check(payload.unit === (r.metric === "steps" ? "steps" : "seconds"));
      return { day, status: "available", value: payload.value };
    } finally {
      plaintext.fill(0);
    }
  } finally {
    key.fill(0);
  }
}
export async function decryptDays(
  view: View,
  items: EncryptedDay[],
  wrapping: CryptoKey,
  checkpoints: Checkpoints,
) {
  validView(view);
  const s = view.scope;
  check(items.length <= 90);
  const signing = await importJWK(view.grant.phoneSigning, "ES256");
  check(signing instanceof CryptoKey);
  const found = new Map<string, DisplayDay>();
  const ids = new Set<string>();
  for (const raw of items) {
    const r = record.parse(raw);
    check(
      !found.has(r.day) &&
        !ids.has(r.recordId) &&
        r.metric === s.metric &&
        r.kind === s.kind &&
        r.zone === view.grant.zone &&
        r.day >= s.from &&
        r.day <= s.to,
    );
    ids.add(r.recordId);
    try {
      found.set(r.day, await openDay(view, r, signing, wrapping, checkpoints));
    } catch {
      found.set(r.day, { day: r.day, status: "invalid" });
    }
  }
  const rows: DisplayDay[] = [];
  for (let t = Date.parse(s.from); t <= Date.parse(s.to); t += 86400000) {
    const day = new Date(t).toISOString().slice(0, 10);
    rows.push(found.get(day) ?? { day, status: checkpoints.has(day) ? "invalid" : "missing" });
  }
  return rows;
}
