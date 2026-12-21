import type {
  Account,
  Challenge,
  DisplayDay,
  Freshness,
  Grant,
  ProofRequest,
  PublicKey,
  Scope,
  View,
} from "../core/api/schema";

export const site = "http://127.0.0.1:4173";
export const id = () => crypto.randomUUID();
export const after = (seconds: number) =>
  new Date((Math.floor(Date.now() / 1000) + seconds) * 1000).toISOString();
export const account = (): Account => ({
  accountId: id(),
  assuranceUntil: after(300),
  sessionUntil: after(900),
  csrfToken: "F".repeat(48),
});
const publicKey = (symbol: string): PublicKey => ({
  kty: "EC",
  crv: "P-256",
  x: symbol.repeat(43),
  y: "W".repeat(43),
});
export const days: Scope = {
  metric: "steps",
  kind: "summary",
  from: "2026-11-01",
  to: "2026-11-07",
};
export function approved(overrides: Partial<Grant> = {}): Grant {
  return {
    state: "active",
    version: 2,
    notice: "family-trial-v1",
    ownerId: id(),
    recipientId: id(),
    phoneId: id(),
    generation: id(),
    grantId: id(),
    deviceId: id(),
    phoneSigning: publicKey("A"),
    proofKey: publicKey("B"),
    wrappingKey: publicKey("C"),
    scopes: [days, { ...days, metric: "sleep" }],
    oldestDay: days.from,
    latestDay: days.to,
    zone: "America/New_York",
    expiresAt: after(3600),
    ...overrides,
  };
}
export const view = (): View => ({ grant: approved(), scope: days });
export const rows: DisplayDay[] = [
  { day: "2026-11-01", status: "available", value: 0 },
  { day: "2026-11-02", status: "missing" },
  { day: "2026-11-03", status: "waiting" },
  { day: "2026-11-04", status: "withdrawn" },
  { day: "2026-11-05", status: "invalid" },
  { day: "2026-11-06", status: "available", value: 3200 },
  { day: "2026-11-07", status: "available", value: 4150 },
];
export const challenge = (): Challenge => ({
  nonce: "X".repeat(43),
  audience: site,
  expiresAt: after(56),
});
export function proof(view: View): ProofRequest {
  return {
    method: "GET",
    target:
      "/dashboard/api/v1/grants/" +
      view.grant.grantId +
      "/records?" +
      new URLSearchParams(view.scope),
    challenge: challenge(),
  };
}
export const marker = "H".repeat(43);
export function fresh(overrides: Partial<Freshness> = {}): Freshness {
  return {
    checkedAt: new Date().toISOString(),
    recheckBy: new Date(Date.now() + 60000).toISOString(),
    lastChangedAt: new Date(Date.now() - 480000).toISOString(),
    latestCoveredDay: days.to,
    marker,
    ...overrides,
  };
}
