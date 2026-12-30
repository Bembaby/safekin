import { useLayoutEffect, useReducer, useRef } from "react";
import type { FamilyApi } from "../../core/api/client";
import type { View } from "../../core/api/schema";
import { ActiveView, type ClosedView, type ViewState } from "../../core/session/view";
import type { Vault } from "../../core/security/keys";
import { RequestReference } from "../../shared/ui/RequestReference";
import { Daily } from "../../shared/charts/Daily";
import { DayGlyph, gapKinds, tally } from "../../shared/ui/DayStatus";
import { number, reportDay, timeLabel, units } from "../../shared/ui/format";
import s from "../../shared/ui/Family.module.css";
import p from "../../shared/ui/Panels.module.css";
import o from "./Overview.module.css";

export function Closed({ reason, reference, leave }: ClosedView & { leave: () => void }) {
  const neutral = useRef<HTMLHeadingElement>(null);
  useLayoutEffect(() => neutral.current?.focus(), []);
  return (
    <section className={`${p.panel} ${p.empty}`}>
      <h2 tabIndex={-1} ref={neutral}>
        This view is closed
      </h2>
      <p>
        {reason === "verification"
          ? "Unable to verify the shared records. Check the pairing with the wearer."
          : reason === "network"
            ? "Connection interrupted. Check the family service before trying again."
            : reason === "expired"
              ? "The access check expired. Reopen the view to check again."
              : reason === "session"
                ? "Your session ended. Sign in again."
                : "Access is unavailable. Review your current family connections."}
        <RequestReference value={reference} />
      </p>
      <div className={p.actions}>
        <button className={s.secondary} onClick={leave}>
          Back to family
        </button>
      </div>
    </section>
  );
}

const gapPhrase = {
  missing: "with no recorded data",
  waiting: "waiting for an access key",
  withdrawn: "withdrawn",
  invalid: "could not be verified",
} as const;
const dayCount = (count: number) => count + (count === 1 ? " day " : " days ");

type Props = {
  api: FamilyApi;
  keys: Vault;
  view: View;
  history: boolean;
  close: (state: ClosedView) => void;
};
export function Overview({ api, keys, view, history, close }: Props) {
  const [state, dispatch] = useReducer((_: ViewState, next: ViewState) => next, {
    kind: "loading",
  } as ViewState);
  const active = useRef<ActiveView | null>(null);
  useLayoutEffect(() => {
    const controller = new ActiveView(api, keys, view, (next) => {
      if (next.kind === "closed") close(next);
      else dispatch(next);
    });
    active.current = controller;
    void controller.start();
    return () => {
      active.current = null;
      controller.close();
    };
  }, [api, keys, view, close]);
  if (state.kind !== "ready")
    return (
      <section className={o.pending} role="status">
        <p>Checking access and verifying records…</p>
        <div className={o.pendingShape} aria-hidden="true">
          <span className={p.skeleton} />
          <span className={p.skeleton} />
          <span className={p.skeleton} />
        </div>
      </section>
    );
  const { rows, info, feed } = state;
  const metric = view.scope.metric;
  const values = rows.filter((row) => row.status === "available");
  const latest = values.at(-1);
  const last = rows.at(-1);
  const invalid = rows.some((r) => r.status === "invalid");
  const waiting = rows.some((r) => r.status === "waiting");
  const counts = tally(rows);
  const complete = values.length > 0 && values.length === rows.length;

  const summary = (
    <div className={`${o.summary} ${history ? o.history : ""}`}>
      <section className={o.latest}>
        <h2>{metric === "steps" ? "Latest step total" : "Latest daily session time"}</h2>
        {latest ? (
          <>
            <p className={o.figure}>
              {number(latest.value, metric)} <span>{units(metric)}</span>
            </p>
            <p className={o.on}>{reportDay(latest.day)}</p>
          </>
        ) : (
          <p className={o.none}>
            {waiting
              ? "Waiting for access key"
              : invalid
                ? "Unable to verify"
                : counts.missing === rows.length
                  ? "No recorded data"
                  : "No readable total"}
          </p>
        )}
        {latest && last && latest.day !== last.day && (
          <p className={o.note}>
            No readable total for {reportDay(last.day)}, the latest selected day.
          </p>
        )}
      </section>
      <section className={`${p.panel} ${o.coverage}`}>
        <h2>
          {values.length} of {rows.length} days
        </h2>
        <p className={p.small}>with a daily total in this period</p>
        {rows.length > 1 && rows.length <= 31 && (
          <div className={o.days} aria-hidden="true">
            {rows.map((row) => (
              <span key={row.day} data-recorded={row.status === "available"}>
                {Number(row.day.slice(8, 10))}
              </span>
            ))}
          </div>
        )}
        <p className={p.status}>
          {complete
            ? "Every selected day has a total"
            : values.length
              ? "Partial coverage"
              : "No readable days"}
        </p>
        {(counts.zero > 0 || gapKinds.some((kind) => counts[kind] > 0)) && (
          <ul className={o.breakdown}>
            {gapKinds
              .filter((kind) => counts[kind] > 0)
              .map((kind) => (
                <li key={kind}>
                  <DayGlyph kind={kind} />
                  {dayCount(counts[kind]) + gapPhrase[kind]}
                </li>
              ))}
            {counts.zero > 0 && (
              <li>
                <DayGlyph kind="zero" />
                {dayCount(counts.zero) + "with a total of zero"}
              </li>
            )}
          </ul>
        )}
      </section>
    </div>
  );

  const freshness = (
    <section className={`${p.panel} ${o.freshness}`}>
      <div className={o.feed}>
        <div className={o.feedText}>
          <h2>
            {feed === "stream"
              ? "Checking for changes"
              : feed === "polling"
                ? "Checking periodically"
                : "Connection interrupted"}
          </h2>
          <p className={p.small}>
            {feed === "stream"
              ? "Listening for change signals from the host."
              : feed === "polling"
                ? "The live connection is unavailable, so this browser checks on a schedule."
                : "The latest check did not complete. Use Check now when connected."}
          </p>
        </div>
        <button type="button" className={s.secondary} onClick={() => active.current?.refresh()}>
          Check now
        </button>
      </div>
      <dl className={`${p.terms} ${o.path}`}>
        <div>
          <dt>Latest covered day</dt>
          <dd className={o.when}>{reportDay(info.latestCoveredDay)}</dd>
          <dd className={o.why}>Newest reporting day the shared records cover</dd>
        </div>
        <div>
          <dt>Last change received</dt>
          <dd className={o.when}>{timeLabel(info.lastChangedAt)}</dd>
          <dd className={o.why}>When the host last accepted an update for this view</dd>
        </div>
        <div>
          <dt>Browser last checked</dt>
          <dd className={o.when}>{timeLabel(info.checkedAt)}</dd>
          <dd className={o.why}>Last completed access check in this browser</dd>
        </div>
      </dl>
    </section>
  );

  const chart = <Daily rows={rows} metric={metric} expanded={history} zone={view.grant.zone} />;

  return (
    <div className={o.overview}>
      {feed === "interrupted" && (
        <p className={p.notice} role="status">
          <span className={p.body}>
            Connection interrupted. Records hide when the current check expires.
            <RequestReference value={state.reference} />
          </span>
        </p>
      )}
      {(invalid || waiting) && (
        <p role="status" className={p.notice} data-tone={invalid ? "error" : undefined}>
          <span className={p.body}>
            {invalid
              ? "Unable to verify one or more days. Their values are hidden."
              : "Waiting for access keys for some days."}
          </span>
        </p>
      )}
      {history ? (
        <>
          {chart}
          {summary}
        </>
      ) : (
        <div className={o.daily}>
          {summary}
          {chart}
        </div>
      )}
      {freshness}
    </div>
  );
}
