import { compactDecrypt, CompactEncrypt } from "jose";
import { z } from "zod";
import { boundedJson, media, uncached } from "./core/api/response";
import type { Days, Delivery, Metric } from "./health";

// The separate demo bundle must also avoid probing for eval under the site's CSP.
z.config({ jitless: true });

const root = "/lab/v1/";
const id = z.uuid();
const envelope = z.strictObject({
  deliveryId: id,
  metric: z.enum(["steps", "sleep"]),
});
const payload = envelope.extend({
  days: z.array(z.int().nonnegative().nullable()).length(35),
});
export type Grant = {
  grantId: string;
  deliveryId: string;
  key: CryptoKey;
  metric: Metric;
  csrf: string;
  expires: number;
  published: Date;
};
// The public walkthrough has no lab service. Its fictional delivery exists only for the
// lifetime of this tab and its grant. The authenticated dashboard uses a separate client.
export const tabOnly = import.meta.env.MODE === "demo";
const samples = new WeakMap<Grant, Delivery>();
async function call(path: string, method = "GET", csrf?: string, data?: Delivery) {
  if (tabOnly) throw Error("The public walkthrough runs in this tab");
  const response = await fetch(root + path, {
    method,
    cache: "no-store",
    redirect: "error",
    credentials: "same-origin",
    signal: AbortSignal.timeout(8000),
    headers: csrf
      ? {
          "X-CSRF-TOKEN": csrf,
          ...(data ? { "Content-Type": "application/json" } : {}),
        }
      : {},
    body: data ? JSON.stringify(data) : undefined,
  });
  if (response.status !== (method === "DELETE" ? 204 : 200) || !uncached(response))
    throw Error("Access unavailable");
  if (method === "DELETE") return;
  if (!media(response, "application/json")) throw Error("Unexpected response");
  return boundedJson(response, 16384);
}
export async function publish(metric: Metric, days: Days): Promise<Grant> {
  const csrf = tabOnly
    ? ""
    : z.strictObject({ csrf: z.string().min(1) }).parse(await call("session")).csrf;
  const key = await crypto.subtle.generateKey({ name: "AES-GCM", length: 256 }, false, [
    "encrypt",
    "decrypt",
  ]);
  const deliveryId = crypto.randomUUID();
  const bytes = new TextEncoder().encode(
    JSON.stringify(payload.parse({ deliveryId, metric, days })),
  );
  let ciphertext: string;
  try {
    ciphertext = await new CompactEncrypt(bytes)
      .setProtectedHeader({ alg: "dir", enc: "A256GCM" })
      .encrypt(key);
  } finally {
    bytes.fill(0);
  }
  const delivery = { deliveryId, metric, ciphertext };
  if (tabOnly) {
    const grant = {
      grantId: crypto.randomUUID(),
      deliveryId,
      key,
      metric,
      csrf,
      published: new Date(),
      expires: Date.now() + 900000,
    };
    samples.set(grant, delivery);
    return grant;
  }
  const schema = z.strictObject({
    grantId: id,
    acceptedAt: z.iso.datetime(),
    expiresAt: z.iso.datetime(),
  });
  const { grantId, acceptedAt, expiresAt } = schema.parse(
    await call("grants", "POST", csrf, delivery),
  );
  const issued = Date.parse(acceptedAt),
    expires = Date.parse(expiresAt);
  if (
    issued > Date.now() + 2000 ||
    expires <= Date.now() ||
    expires <= issued ||
    expires - issued > 900000
  )
    throw Error("Invalid expiration");
  return {
    grantId,
    deliveryId,
    key,
    metric,
    csrf,
    published: new Date(acceptedAt),
    expires,
  };
}
export async function read(grant: Grant) {
  if (tabOnly && Date.now() >= grant.expires) samples.delete(grant);
  const data = envelope
    .extend({ ciphertext: z.string().max(8192) })
    .parse(tabOnly ? samples.get(grant) : await call("grants/" + grant.grantId));
  const dek = await compactDecrypt(data.ciphertext, grant.key, {
    keyManagementAlgorithms: ["dir"],
    contentEncryptionAlgorithms: ["A256GCM"],
  });
  const parsed = (() => {
    try {
      return payload.parse(
        JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(dek.plaintext)),
      );
    } finally {
      dek.plaintext.fill(0);
    }
  })();
  for (const obj of [parsed, data])
    if (obj.deliveryId !== grant.deliveryId || obj.metric !== grant.metric)
      throw Error("Unexpected delivery");
  return parsed.days;
}
export async function withdraw(grant: Grant) {
  if (tabOnly) samples.delete(grant);
  else await call("grants/" + grant.grantId, "DELETE", grant.csrf);
}
