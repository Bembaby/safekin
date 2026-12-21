import { FamilyApi, RequestFailure, serviceReference, Unverifiable } from "../api/client";
import type { EncryptedDay, DisplayDay, Freshness, View } from "../api/schema";
import { Reader, Vault } from "../security/keys";
import { listen } from "../updates/hints";
import { lease, tick, type Tick } from "./deadline";

type Feed = "stream" | "polling" | "interrupted";
export type ViewState =
  | { kind: "loading" }
  | { kind: "ready"; rows: DisplayDay[]; info: Freshness; feed: Feed; reference?: string }
  | {
      kind: "closed";
      reason: "access" | "expired" | "verification" | "network" | "session";
      reference?: string;
    };

export type ClosedView = Extract<ViewState, { kind: "closed" }>;
export type CloseReason = ClosedView["reason"];

/** One subscription and one serial queue per authorized view. Stopping is synchronous and irreversible. */
export class ActiveView {
  private readonly reader = new Reader();
  private readonly abort = new AbortController();
  private readonly api: ReturnType<FamilyApi["view"]>;
  private readonly keys: Vault;
  private readonly view: View;
  private readonly update: (state: ViewState) => void;
  private readonly signal = this.abort.signal;
  private remaining?: (now: Tick) => number;
  private last?: Extract<ViewState, { kind: "ready" }>;
  private refreshing = false;
  private again = false;
  private streaming = false;
  private ready = false;
  private blockedUntil = 0;
  private lastSequence = 0;
  private lastCheck = 0;
  private changedDuringRead = 0;
  private proofTimer?: ReturnType<typeof setTimeout>;
  private pollTimer?: ReturnType<typeof setTimeout>;
  private retryTimer?: ReturnType<typeof setTimeout>;
  private reconnects = 0;

  constructor(api: FamilyApi, keys: Vault, view: View, update: (state: ViewState) => void) {
    this.api = api.view(view, this.reader);
    this.keys = keys;
    this.view = view;
    this.update = update;
  }
  async start() {
    try {
      await this.keys.bind(this.view, this.reader);
      if (this.signal.aborted) return;
      await this.subscribe();
      this.ready = true;
      this.refresh();
    } catch (e) {
      this.failure(e);
    }
  }
  private async subscribe() {
    if (this.signal.aborted) return;
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 6500);
    try {
      const response = await this.api.updates(AbortSignal.any([controller.signal, this.signal]));
      if (this.signal.aborted) return;
      this.streaming = true;
      this.reconnects = 0;
      void listen(response, () => {
        this.lastSequence++;
        this.erase();
        this.refresh();
      }).then(
        () => this.disconnected(),
        (e) => this.disconnected(e),
      );
    } catch (e) {
      this.disconnected(e);
    } finally {
      clearTimeout(timer);
    }
  }
  private disconnected(error?: unknown) {
    if (this.signal.aborted) return;
    this.streaming = false;
    if (this.terminal(error)) return;
    // The stream and REST endpoints have separate concurrency budgets.
    const delay = Math.max(
      error instanceof RequestFailure ? error.retry : 0,
      Math.min(60000, 2500 * 2 ** Math.min(5, this.reconnects++)) * (1 + Math.random() / 4),
    );
    clearTimeout(this.retryTimer);
    if (delay < 2147483647)
      this.retryTimer = setTimeout(() => {
        void this.subscribe().then(() => this.refresh());
      }, delay);
    if (this.ready) this.refresh();
  }
  private terminal(error: unknown) {
    if (error instanceof RequestFailure && error.denied) {
      this.fail(error.status === 401 ? "session" : "access");
      return true;
    }
    if (
      error instanceof Unverifiable ||
      (error instanceof RequestFailure &&
        error.status >= 400 &&
        error.status < 500 &&
        error.status !== 429)
    ) {
      this.fail("verification");
      return true;
    }
    return false;
  }
  private respectRetry(e: unknown) {
    if (e instanceof RequestFailure)
      this.blockedUntil = Math.max(this.blockedUntil, Date.now() + e.retry);
  }
  private failure(e: unknown) {
    if (this.signal.aborted || this.terminal(e)) return;
    this.respectRetry(e);
    if (this.last && this.valid()) {
      this.last = { ...this.last, feed: "interrupted", reference: serviceReference(e) };
      this.update(this.last);
      this.poll(30000);
    } else this.fail("network", serviceReference(e));
  }
  private poll(after: number) {
    clearTimeout(this.pollTimer);
    const delay = Math.max(after, this.blockedUntil - Date.now());
    if (delay < 2147483647) this.pollTimer = setTimeout(() => this.refresh(), delay);
  }
  private valid() {
    if (this.signal.aborted || document.visibilityState !== "visible") return false;
    if (this.remaining && this.remaining(tick()) <= 0) {
      this.fail("expired");
      return false;
    }
    return true;
  }
  private confirm(remaining: (now: Tick) => number) {
    if (!this.valid()) return false;
    this.remaining = remaining;
    clearTimeout(this.proofTimer);
    const time = remaining(tick());
    if (time <= 0) {
      this.fail("expired");
      return false;
    }
    this.proofTimer = setTimeout(() => this.fail("expired"), Math.max(0, time - 50));
    this.poll(Math.min(30000, Math.max(1000, time * 0.65)));
    return true;
  }
  private erase() {
    if (this.signal.aborted) return;
    this.last = undefined;
    this.update({ kind: "loading" });
  }
  private async authorize() {
    const start = tick();
    const info = await this.api.freshness(this.signal);
    const checkedAt = Date.parse(info.checkedAt);
    if (checkedAt < this.lastCheck) throw new Unverifiable();
    this.lastCheck = checkedAt;
    const remaining = lease(
      start,
      info,
      this.view.grant.expiresAt,
      this.view.scope,
      this.api.offset(),
    );
    if (remaining(tick()) <= 0) throw new Unverifiable();
    return { info, remaining };
  }
  private changed() {
    if (++this.changedDuringRead > 3) throw new Unverifiable();
    this.again = true;
  }
  private async load() {
    const generation = this.lastSequence;
    let { info, remaining } = await this.authorize();
    if (!this.valid()) return;
    let rows = this.last?.rows;
    if (this.last?.info.marker !== info.marker || !rows) {
      this.erase();
      const records: EncryptedDay[] = [];
      let cursor: string | undefined;
      for (let i = 0; i < 3; i++) {
        const page = await this.api.records(this.signal, cursor);
        if (!this.valid()) return;
        if (page.marker !== info.marker) {
          this.changed();
          return;
        }
        records.push(...page.items);
        cursor = page.nextCursor;
        if (!cursor) break;
      }
      if (cursor || records.length > 90) throw new Unverifiable();
      rows = await this.reader.display(records);
      if (!this.valid()) return;
      const latest = await this.authorize();
      if (latest.info.marker !== info.marker) {
        this.changed();
        return;
      }
      info = latest.info;
      remaining = latest.remaining;
    }
    if (generation !== this.lastSequence) {
      this.changed();
      return;
    }
    if (!this.confirm(remaining)) return;
    this.changedDuringRead = 0;
    this.last = { kind: "ready", rows, info, feed: this.streaming ? "stream" : "polling" };
    this.update(this.last);
  }
  refresh() {
    if (!this.ready || !this.valid()) return;
    if (this.refreshing) {
      this.again = true;
      return;
    }
    if (this.blockedUntil > Date.now()) {
      this.poll(0);
      return;
    }
    this.refreshing = true;
    void this.load()
      .catch((e) => this.failure(e))
      .finally(() => {
        this.refreshing = false;
        if (this.again && !this.signal.aborted) {
          this.again = false;
          this.poll(125);
        }
      });
  }
  private fail(reason: CloseReason, reference?: string) {
    if (this.signal.aborted) return;
    this.close();
    this.update({ kind: "closed", reason, reference });
  }
  close() {
    if (this.signal.aborted) return;
    this.abort.abort();
    this.reader.close();
    this.last = undefined;
    this.remaining = undefined;
    clearTimeout(this.proofTimer);
    clearTimeout(this.pollTimer);
    clearTimeout(this.retryTimer);
  }
}
