import { useLayoutEffect, useReducer, useRef } from "react";
import {
  CalendarDays,
  CircleCheck,
  CircleDashed,
  Footprints,
  KeyRound,
  LockKeyhole,
  MonitorCheck,
  Moon,
  Radio,
  RefreshCw,
  Server,
  ShieldAlert,
  ShieldCheck,
  Timer,
  WifiOff,
} from "lucide-react";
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

function DayWindow({ night }: { night: boolean }) {
  return (
    <svg
      className={o.window}
      viewBox="0 0 168 188"
      fill="none"
      aria-hidden="true"
      focusable="false"
    >
      <path d="M14 188V87a70 70 0 1 1 140 0v101" fill="#063f40" stroke="#98dbca" />
      {night ? (
        <>
          <path d="M109 44a21 21 0 1 0 20 28 19 19 0 0 1-20-28Z" fill="#ffe5b4" />
          <path
            d="m56 60 1 5 5 1-5 1-1 5-1-5-5-1 5-1Zm28-23 1 3 3 1-3 1-1 3-1-3-3-1 3-1Z"
            fill="#fff7df"
          />
        </>
      ) : (
        <>
          <circle cx="105" cy="70" r="31" fill="#ffc395" opacity=".22" />
          <circle cx="105" cy="70" r="19" fill="#ffc395" />
        </>
      )}
      <path d="M14 104c36-18 61-13 86-1 20 9 34 11 54 5v80H14Z" fill="#4f9d89" />
      <path d="M14 141c43-3 94-48 140-41v88H14Z" fill="#277a69" />
      <path d="M14 125c46-3 65 31 140 29v34H14Z" fill="#0a504d" />
      <path d="M40 188c13-34 90-37 73-76 28 42-42 50-51 76Z" fill="#abe1ca" />
      <path d="M14 188V87a70 70 0 1 1 140 0v101M3 176h162" stroke="#a9e6d4" strokeWidth="3" />
    </svg>
  );
}

export function Closed({ reason, reference, leave }: ClosedView & { leave: () => void }) {
  const neutral = useRef<HTMLHeadingElement>(null);
  useLayoutEffect(() => neutral.current?.focus(), []);
  return (
    <section className={`${p.panel} ${p.empty} ${p.surface}`}>
      <span className={p.tile} data-tone="quiet">
        <LockKeyhole aria-hidden size={26} />
      </span>
      <h2 tabIndex={-1} ref={neutral} className={p.title}>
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
        <p className={o.pendingText}>
          <ShieldCheck aria-hidden size={19} />
          Checking access and verifying records…
        </p>
        <div className={o.pendingShape} data-history={history || undefined} aria-hidden="true">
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
  const Measure = metric === "steps" ? Footprints : Moon;
  const FeedIcon = feed === "stream" ? Radio : feed === "polling" ? Timer : WifiOff;

  const summary = (
    <div className={o.summary}>
      <section className={o.latest} data-quiet={history || undefined}>
        {!history && <DayWindow night={metric === "sleep"} />}
        <h2 className={o.latestTitle}>
          <Measure aria-hidden size={20} />
          {metric === "steps" ? "Latest step total" : "Latest daily session time"}
        </h2>
        {latest ? (
          <div className={o.reading}>
            <p className={o.figure}>
              {number(latest.value, metric)} <span>{units(metric)}</span>
            </p>
            <p className={o.on}>
              <CalendarDays aria-hidden size={18} />
              {reportDay(latest.day)}
            </p>
          </div>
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
        <div className={o.coverHead}>
          <h2 className={o.coverFigure}>
            {values.length} of {rows.length} days
          </h2>
          <p className={p.small}>with a daily total in this period</p>
          {rows.length > 1 && rows.length <= 31 && (
            <div className={o.days} aria-hidden="true">
              {rows.map((row) => (
                <span key={row.day} data-recorded={row.status === "available"} />
              ))}
            </div>
          )}
        </div>
        <p className={p.badge} data-tone={complete ? "main" : "wait"}>
          {complete ? (
            <CircleCheck aria-hidden size={16} />
          ) : (
            <CircleDashed aria-hidden size={16} />
          )}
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
        <span
          className={p.tile}
          data-tone={feed === "interrupted" ? "wait" : feed === "polling" ? "quiet" : undefined}
        >
          <FeedIcon aria-hidden size={22} />
        </span>
        <div className={o.feedText}>
          <h2 className={p.title}>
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
          <RefreshCw size={17} aria-hidden />
          Check now
        </button>
      </div>
      <dl className={o.path}>
        <div className={o.stop}>
          <dt>
            <span className={o.node}>
              <CalendarDays aria-hidden size={17} />
            </span>
            Latest covered day
          </dt>
          <dd className={o.when}>{reportDay(info.latestCoveredDay)}</dd>
          <dd className={o.why}>Newest reporting day the shared records cover</dd>
        </div>
        <div className={o.stop}>
          <dt>
            <span className={o.node}>
              <Server aria-hidden size={17} />
            </span>
            Last change received
          </dt>
          <dd className={o.when}>{timeLabel(info.lastChangedAt)}</dd>
          <dd className={o.why}>When the host last accepted an update for this view</dd>
        </div>
        <div className={o.stop}>
          <dt>
            <span className={o.node}>
              <MonitorCheck aria-hidden size={17} />
            </span>
            Browser last checked
          </dt>
          <dd className={o.when}>{timeLabel(info.checkedAt)}</dd>
          <dd className={o.why}>Last completed access check in this browser</dd>
        </div>
      </dl>
    </section>
  );

  const chart = <Daily rows={rows} metric={metric} expanded={history} zone={view.grant.zone} />;

  return (
    <div className={`${o.overview} ${p.surface}`}>
      {feed === "interrupted" && (
        <p className={p.notice} role="status">
          <WifiOff aria-hidden size={20} />
          <span className={p.body}>
            Connection interrupted. Records hide when the current check expires.
            <RequestReference value={state.reference} />
          </span>
        </p>
      )}
      {(invalid || waiting) && (
        <p role="status" className={p.notice} data-tone={invalid ? "error" : undefined}>
          {invalid ? <ShieldAlert aria-hidden size={20} /> : <KeyRound aria-hidden size={20} />}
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
