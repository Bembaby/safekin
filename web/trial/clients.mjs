// Synthetic, independent JOSE interoperability fixture. Never imported by the web application.
import {
  CompactEncrypt,
  CompactSign,
  SignJWT,
  exportJWK,
  generateKeyPair,
  importJWK,
  calculateJwkThumbprint,
} from "jose";
import { randomBytes, randomUUID } from "node:crypto";
import { phoneOrigin, webOrigin, sha } from "./issuer.mjs";

export const notice = "family-trial-v1";
export const zone = "America/New_York";
const utf8 = (value) => new TextEncoder().encode(value);
const base = "/dashboard/api/v1";
const phoneBase = "/api/v1";
const proofFor = async (key, deviceId, challenge, method, target, body, changes = {}) => {
  const payload = {
    nonce: challenge.nonce,
    aud: challenge.audience,
    method,
    target,
    digest: sha(body || ""),
    deviceId,
    iat: Math.floor(Date.now() / 1000),
    ...changes,
  };
  return new SignJWT(payload)
    .setProtectedHeader({ alg: "ES256", typ: "safekin-proof+jwt" })
    .sign(key);
};
export function status(response, expected, description) {
  if (response.status !== expected)
    throw Error(description + " returned " + response.status + " instead of " + expected);
  return response.body;
}
export async function pairingDigest(grant) {
  const coverage = [...grant.scopes]
    .sort((a, b) => a.metric.localeCompare(b.metric))
    .map((s) => [s.metric, s.kind, s.from, s.to].join(":"))
    .join(",");
  return sha(
    [
      "safekin-pair-v1",
      phoneOrigin,
      grant.ownerId,
      grant.recipientId,
      grant.generation,
      grant.phoneId,
      await calculateJwkThumbprint(grant.phoneSigning),
      grant.grantId,
      grant.deviceId,
      await calculateJwkThumbprint(grant.proofKey),
      await calculateJwkThumbprint(grant.wrappingKey),
      grant.zone,
      coverage,
      String(Date.parse(grant.expiresAt) / 1000),
      grant.notice,
    ].join("\n"),
  );
}
export async function publisher(tokens) {
  const proof = await generateKeyPair("ES256");
  const signing = await generateKeyPair("ES256");
  const deviceId = randomUUID();
  const keys = {
    deviceId,
    proofKey: await exportJWK(proof.publicKey),
    signingKey: await exportJWK(signing.publicKey),
  };
  const raw = async (path, init = {}, access = tokens.access_token) => {
    const r = await fetch(phoneOrigin + phoneBase + path, {
      ...init,
      redirect: "error",
      headers: { Authorization: "Bearer " + access, ...init.headers },
    });
    return {
      status: r.status,
      body: await r.json().catch(() => null),
      etag: r.headers.get("ETag"),
      cache: r.headers.get("Cache-Control"),
    };
  };
  const call = async (path, method = "GET", data, headers = {}, changes = {}) => {
    const body = data ? JSON.stringify(data) : undefined;
    const challenge = status(await raw("/challenge"), 200, "publisher proof");
    if (challenge.audience !== phoneOrigin) throw Error("Untrusted phone authority");
    const signed = await proofFor(
      proof.privateKey,
      deviceId,
      challenge,
      method,
      phoneBase + path,
      body,
      { ifMatch: headers["If-Match"], ...changes },
    );
    const init = {
      method,
      body,
      headers: {
        ...(body && { "Content-Type": "application/json" }),
        ...headers,
        "X-Device-Proof": signed,
      },
    };
    return { ...(await raw(path, init)), retry: () => raw(path, init) };
  };
  const ownerId = status(await raw("/me"), 200, "publisher account").accountId;
  const sign = (typ, lines) =>
    new CompactSign(utf8(lines.join("\n")))
      .setProtectedHeader({ typ, alg: "ES256" })
      .sign(signing.privateKey);
  const encrypt = async (
    policy,
    day,
    recordId = randomUUID(),
    revision = 1,
    operation = "upsert",
    metric = "steps",
  ) => {
    const cek = randomBytes(32);
    const entry = {
      recordId,
      day,
      metric,
      kind: "summary",
      zone,
      revision,
      operation,
      format: "jose-v1",
    };
    const payload = {
      value: metric === "steps" ? 3010 + revision : 25440,
      unit: metric === "steps" ? "steps" : "seconds",
      source: "synthetic",
      quality: "complete",
      calculation: "trial-v1",
    };
    if (operation === "upsert")
      entry.ciphertext = await new CompactEncrypt(utf8(JSON.stringify(payload).padEnd(128)))
        .setProtectedHeader({ alg: "dir", enc: "A256GCM", typ: "safekin-day+jwe" })
        .encrypt(cek);
    entry.signature = await sign("safekin-record+jws", [
      "safekin-record-v1",
      phoneOrigin,
      ownerId,
      deviceId,
      policy.generation,
      recordId,
      entry.format,
      metric,
      entry.kind,
      day,
      zone,
      operation,
      revision,
      sha(entry.ciphertext || ""),
    ]);
    return { entry, cek, payload };
  };
  const wrap = async (grant, local) => {
    const { entry, cek } = local;
    const wrappedKey = await new CompactEncrypt(cek)
      .setProtectedHeader({ alg: "ECDH-ES", enc: "A256GCM", typ: "safekin-key+jwe" })
      .encrypt(await importJWK(grant.wrappingKey, "ECDH-ES"));
    const signature = await sign("safekin-key+jws", [
      "safekin-key-v1",
      phoneOrigin,
      ownerId,
      deviceId,
      grant.generation,
      entry.recordId,
      entry.revision,
      sha(entry.signature),
      grant.grantId,
      grant.version,
      grant.recipientId,
      grant.deviceId,
      await calculateJwkThumbprint(grant.wrappingKey),
      sha(wrappedKey),
    ]);
    return { recordId: entry.recordId, revision: entry.revision, wrappedKey, signature };
  };
  const batch = (policy, entries, grant) => ({
    deliveryId: randomUUID(),
    phoneId: deviceId,
    generation: policy.generation,
    policyVersion: policy.version,
    ...(grant && { grantVersion: grant.version, deviceId: grant.deviceId }),
    entries,
  });
  return { call, deviceId, keys, ownerId, raw, encrypt, batch, wrap };
}
export async function viewer(p) {
  const proof = await generateKeyPair("ES256");
  const wrapping = await generateKeyPair("ECDH-ES");
  const deviceId = randomUUID();
  const keys = {
    deviceId,
    proofKey: await exportJWK(proof.publicKey),
    wrappingKey: await exportJWK(wrapping.publicKey),
  };
  const raw = (path, init = {}) =>
    p.evaluate(
      async ({ target, init }) => {
        const r = await fetch(target, { ...init, redirect: "error", cache: "no-store" });
        return {
          status: r.status,
          body: await r.json().catch(() => null),
          cache: r.headers.get("Cache-Control"),
        };
      },
      { target: base + path, init },
    );
  const me = status(await raw("/me"), 200, "browser session");
  const prepare = async (path, method = "GET", data, needsProof = true, changes = {}) => {
    const body = data ? JSON.stringify(data) : undefined;
    const headers =
      method === "GET"
        ? {}
        : { "X-CSRF-TOKEN": me.csrfToken, ...(body && { "Content-Type": "application/json" }) };
    if (needsProof) {
      const c = status(await raw("/challenge"), 200, "browser proof");
      if (c.audience !== webOrigin) throw Error("Untrusted browser authority");
      headers["X-Device-Proof"] = await proofFor(
        proof.privateKey,
        deviceId,
        c,
        method,
        base + path,
        body,
        changes,
      );
    }
    return { method, headers, body };
  };
  const call = async (...args) => raw(args[0], await prepare(...args));
  const stream = async (path) =>
    p.evaluate(
      async ({ url, init }) => {
        const r = await fetch(url, init);
        if (!r.ok) return r.status;
        window.signal = { count: 0, invalid: false, ended: false };
        const reader = r.body.pipeThrough(new TextDecoderStream()).getReader();
        void (async () => {
          let buffer = "";
          try {
            for (;;) {
              const { done, value } = await reader.read();
              if (done) break;
              buffer += value;
              const frames = buffer.replaceAll("\r\n", "\n").split("\n\n");
              buffer = frames.pop();
              for (const frame of frames) {
                if (frame.startsWith(":")) continue;
                if (/^event: *refresh\ndata: *\{\}$/.test(frame)) window.signal.count++;
                else window.signal.invalid = true;
              }
            }
          } catch {
            // Revocation and local disconnects can close the stream before the next frame.
          } finally {
            window.signal.ended = true;
          }
        })();
        return r.status;
      },
      { url: base + path, init: await prepare(path) },
    );
  return { me, keys, call, raw, stream, wrapping };
}
