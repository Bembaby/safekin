import { z } from "./validation";
import type { components } from "./generated";
import { deployment } from "./deployment";
type Contract = components["schemas"];
const uuid = z.uuid();
const instant = z.iso.datetime({ offset: true });
const token = z.string().regex(/^[A-Za-z0-9_-]{43}$/);
const notice = z.literal("family-trial-v1");
const version = z.int().min(1).max(2147483647);
export const publicKey = z.strictObject({
  kty: z.literal("EC"),
  crv: z.literal("P-256"),
  x: token,
  y: token,
}) satisfies z.ZodType<Contract["PublicKey"]>;
export const account = z.object({
  accountId: uuid,
  csrfToken: z.string().min(16).max(250),
  assuranceUntil: instant,
  sessionUntil: instant,
}) satisfies z.ZodType<Contract["Account"]>;
export const challenge = z.object({
  nonce: token,
  audience: z.literal(deployment.web),
  expiresAt: instant,
}) satisfies z.ZodType<Contract["Challenge"]>;
export const metric = z.enum(["steps", "sleep"]);
export const scope = z
  .object({ metric, kind: z.literal("summary"), from: z.iso.date(), to: z.iso.date() })
  .refine((s) => s.from <= s.to) satisfies z.ZodType<Contract["Scope"]>;
export const grant = z
  .object({
    grantId: uuid,
    ownerId: uuid,
    recipientId: uuid,
    generation: uuid,
    phoneId: uuid,
    phoneSigning: publicKey,
    deviceId: uuid,
    proofKey: publicKey,
    wrappingKey: publicKey,
    scopes: z.array(scope).min(1).max(2),
    zone: z.literal("America/New_York"),
    expiresAt: instant,
    version,
    state: z.enum(["pending", "active", "revoked", "expired"]),
    notice,
    oldestDay: z.iso.date(),
    latestDay: z.iso.date(),
  })
  .refine(
    (g) =>
      g.recipientId !== g.ownerId &&
      new Set(g.scopes.map((s) => s.metric)).size === g.scopes.length,
  ) satisfies z.ZodType<Contract["Grant"]>;
export const grants = z.array(grant).max(32);
export const devices = z
  .array(z.object({ deviceId: uuid, type: z.enum(["phone", "browser"]), registeredAt: instant }))
  .max(32) satisfies z.ZodType<Contract["Devices"]>;
export const erasure = z.object({
  disabledAt: instant,
  liveDataRemoved: z.boolean(),
}) satisfies z.ZodType<Contract["Erasure"]>;
export const problem = z.object({
  type: z.string().max(120),
  title: z.string().max(128),
  status: z.int().min(400).max(599),
  code: z.string().regex(/^[a-z_]{1,50}$/),
  requestId: uuid,
}) satisfies z.ZodType<Contract["Problem"]>;
const jose = z
  .string()
  .min(20)
  .regex(/^[A-Za-z0-9_-]+\.[A-Za-z0-9_.-]+$/);
export const record = z
  .object({
    recordId: uuid,
    metric,
    kind: z.literal("summary"),
    day: z.iso.date(),
    zone: z.literal("America/New_York"),
    revision: version,
    operation: z.enum(["upsert", "delete"]),
    format: z.literal("jose-v1"),
    ciphertext: jose.max(12288).optional(),
    signature: jose.max(18000),
    wrappedKey: jose.max(3072).optional(),
    wrapSignature: jose.max(18000).optional(),
  })
  .refine((r) =>
    r.operation === "delete"
      ? !(r.ciphertext || r.wrappedKey || r.wrapSignature)
      : Boolean(r.ciphertext) && !!r.wrappedKey === !!r.wrapSignature,
  ) satisfies z.ZodType<Contract["SharedRecord"]>;
export const page = z.object({
  items: z.array(record).max(31),
  nextCursor: token.optional(),
  marker: token,
}) satisfies z.ZodType<Contract["Page"]>;
export const freshness = z.object({
  checkedAt: instant,
  recheckBy: instant,
  latestCoveredDay: z.iso.date().optional(),
  lastChangedAt: instant.optional(),
  marker: token,
}) satisfies z.ZodType<Contract["Freshness"]>;
const reading = {
  value: z.int().min(0).max(2147483647),
  unit: z.enum(["steps", "seconds"]),
  quality: z.literal("complete"),
};
// A day names where it came from. Each source has exactly one calculation.
export const clear = z.discriminatedUnion("source", [
  z.strictObject({
    ...reading,
    source: z.literal("synthetic"),
    calculation: z.literal("trial-v1"),
  }),
  z.strictObject({
    ...reading,
    source: z.literal("health-connect-emulator"),
    calculation: z.literal("phone-daily-v1"),
  }),
]);
export type Account = z.infer<typeof account>;
export type Grant = z.infer<typeof grant>;
export type Scope = z.infer<typeof scope>;
export type Device = z.infer<typeof devices>[number];
export type Challenge = z.infer<typeof challenge>;
export type PublicKey = z.infer<typeof publicKey>;
export type EncryptedDay = z.infer<typeof record>;
export type Freshness = z.infer<typeof freshness>;
export type Metric = z.infer<typeof metric>;
export type View = { grant: Grant; scope: Scope };
export type ProofRequest = {
  challenge: Challenge;
  // The service clock minus this browser's clock in milliseconds, measured on the challenge.
  offset?: number;
  method: "POST" | "GET";
  target: string;
  body?: string;
  streamId?: string;
};
export type PublicDevice = Pick<Grant, "deviceId" | "proofKey" | "wrappingKey">;
export type DisplayDay =
  | { day: string; status: "missing" | "withdrawn" | "waiting" | "invalid" }
  | { day: string; status: "available"; value: number };
export type Redeem = Contract["Redeem"];
