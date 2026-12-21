import type { ZodType } from "zod";
import { boundedJson, media, uncached } from "./response";
import {
  account,
  challenge,
  devices,
  erasure,
  freshness,
  grant,
  grants,
  page,
  problem,
  type Account,
  type ProofRequest,
  type PublicDevice,
  type Redeem,
  type View,
} from "./schema";
const prefix = "/dashboard/api/v1";
export class RequestFailure extends Error {
  constructor(
    readonly status: number,
    readonly retry = 0,
    readonly requestId?: string,
    readonly reason?: string,
  ) {
    super("Family request rejected");
  }
  get denied() {
    return [401, 403, 404].includes(this.status);
  }
}
// Only two fixed error responses have a corresponding service event. Keep the
// validated reference in the active view and discard the server's free text.
export function serviceReference(error: unknown) {
  if (!(error instanceof RequestFailure) || !error.requestId) return undefined;
  const known =
    (error.status === 500 && error.reason === "request_failed") ||
    (error.status === 503 && error.reason === "temporarily_unavailable");
  return known &&
    /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(error.requestId)
    ? error.requestId
    : undefined;
}

export class Unverifiable extends Error {
  constructor() {
    super("Unable to verify this view.");
  }
}
export interface ProofSource {
  sign(request: ProofRequest): Promise<string>;
}

async function requireSuccess(r: Response) {
  if (r.ok) return r;
  const retry = r.headers.get("Retry-After");
  const delay = retry
    ? /^\d+$/.test(retry)
      ? Number(retry) * 1000
      : Date.parse(retry) - Date.now()
    : 0;
  const info = problem.safeParse(
    uncached(r) && media(r, "application/problem+json") ? await boundedJson(r, 8192) : null,
  );
  const safe =
    info.success &&
    info.data.status === r.status &&
    info.data.type === "urn:safekin:" + info.data.code
      ? info.data
      : undefined;
  throw new RequestFailure(r.status, Math.max(0, delay || 0), safe?.requestId, safe?.code);
}
async function send(target: string, init: RequestInit = {}, stream = false) {
  const timeout = stream ? undefined : AbortSignal.timeout(12000);
  const signal =
    init.signal && timeout ? AbortSignal.any([init.signal, timeout]) : (init.signal ?? timeout);
  const r = await fetch(target, {
    ...init,
    signal,
    cache: "no-store",
    credentials: "same-origin",
    redirect: "error",
    referrerPolicy: "no-referrer",
  });
  return requireSuccess(r);
}
// The service clock minus this browser's clock. The Date header has whole seconds, so the middle of
// that second stands for the moment the service answered, and the middle of the exchange for ours.
function clockOffset(r: Response, sent: number, received: number) {
  const served = Date.parse(r.headers.get("Date") ?? "");
  return Number.isFinite(served) ? Math.round(served + 500 - (sent + received) / 2) : 0;
}
async function expected(response: Promise<Response>, status: number) {
  const r = await response;
  if (r.status !== status || !uncached(r)) throw new Unverifiable();
  return r;
}
async function read<T>(schema: ZodType<T>, response: Promise<Response>, status = 200) {
  const r = await expected(response, status);
  if (!media(r, "application/json")) throw new Unverifiable();
  const parsed = schema.safeParse(await boundedJson(r));
  if (!parsed.success) throw new Unverifiable();
  return parsed.data;
}
export const signInPath = "/dashboard/oidc/authorization/keycloak";
export const whoAmI = (signal: AbortSignal) => read(account, send(prefix + "/me", { signal }));

export class FamilyApi {
  private readonly streamId = crypto.randomUUID();
  private offset = 0;
  constructor(private readonly session: Account) {}
  private mutation(path: string, method: "POST" | "DELETE", signal?: AbortSignal) {
    return send(prefix + path, {
      method,
      signal,
      headers: { "X-CSRF-TOKEN": this.session.csrfToken },
    });
  }
  active = () => expected(this.mutation("/activity", "POST"), 204);
  logout = () => expected(this.mutation("/logout", "POST"), 204);
  grants = (signal: AbortSignal) => read(grants, send(prefix + "/grants", { signal }));
  outgoing = (signal: AbortSignal) => read(grants, send(prefix + "/owner/grants", { signal }));
  devices = (signal: AbortSignal) => read(devices, send(prefix + "/owner/devices", { signal }));
  disable = (kind: "grants" | "devices", id: string) =>
    expected(this.mutation("/owner/" + kind + "/" + encodeURIComponent(id), "DELETE"), 204);
  stop = async (target: "account" | "upload-policy") => {
    const receipt = await read(erasure, this.mutation("/owner/" + target, "DELETE"), 202);
    if (!receipt.liveDataRemoved) throw new Unverifiable();
    return receipt;
  };
  private async protectedRequest(
    path: string,
    keys: ProofSource,
    signal: AbortSignal,
    body?: string,
    stream = false,
  ) {
    const target = prefix + path;
    const method = body ? "POST" : "GET";
    const sent = Date.now();
    const issued = await send(prefix + "/challenge", { signal });
    const offset = clockOffset(issued, sent, Date.now());
    const nonce = await read(challenge, Promise.resolve(issued));
    this.offset = offset;
    const proof = await keys.sign({
      challenge: nonce,
      offset,
      method,
      target,
      body,
      streamId: stream ? this.streamId : undefined,
    });
    signal.throwIfAborted();
    const headers: Record<string, string> = {
      "X-Device-Proof": proof,
      Accept: stream ? "text/event-stream" : "application/json",
    };
    if (body) {
      headers["Content-Type"] = "application/json";
      headers["X-CSRF-TOKEN"] = this.session.csrfToken;
    }
    return send(target, { method, headers, body, signal }, stream);
  }
  redeem = (code: string, device: PublicDevice, keys: ProofSource, signal: AbortSignal) => {
    const request: Redeem = { code, notice: "family-trial-v1", ...device };
    return read(
      grant,
      this.protectedRequest("/invitations/redeem", keys, signal, JSON.stringify(request)),
      201,
    );
  };
  view(view: View, keys: ProofSource) {
    const path = "/grants/" + view.grant.grantId + "/";
    const query = new URLSearchParams(view.scope).toString();
    return {
      freshness: (signal: AbortSignal) =>
        read(freshness, this.protectedRequest(path + "freshness?" + query, keys, signal)),
      records: (signal: AbortSignal, cursor?: string) =>
        read(
          page,
          this.protectedRequest(
            path + "records?" + query + (cursor ? "&cursor=" + encodeURIComponent(cursor) : ""),
            keys,
            signal,
          ),
        ),
      updates: (signal: AbortSignal) =>
        this.protectedRequest(path + "events?" + query, keys, signal, undefined, true),
      // Measured on the latest challenge, so a computer whose clock is off can still keep a view.
      offset: () => this.offset,
    };
  }
}
