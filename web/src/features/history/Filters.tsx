import { useMemo, useState, type ReactNode } from "react";
import {
  CalendarRange,
  CalendarX2,
  Eye,
  Footprints,
  Globe,
  Moon,
  Timer,
  UserRound,
} from "lucide-react";
import type { Grant, Metric, View } from "../../core/api/schema";
import { profile, reportDay, metricName, timeLabel } from "../../shared/ui/format";
import { bounds, periods, range, type Period } from "./range";
import p from "../../shared/ui/Panels.module.css";
import f from "./Filters.module.css";

export function Filters({
  grant,
  giveView,
  history,
}: {
  grant: Grant;
  giveView: (view: View, key: string) => ReactNode;
  history: boolean;
}) {
  const [metric, setMetric] = useState<Metric>(
    grant.scopes.some((x) => x.metric === "steps") ? "steps" : "sleep",
  );
  const [period, change] = useState<Period>(history ? "30 days" : "7 days");
  const allowed = useMemo(() => bounds(grant, metric), [grant, metric]);
  const [custom, edit] = useState<{ from: string; to: string }>();
  const scope = useMemo(
    () => (allowed ? range(allowed, period, custom) : undefined),
    [allowed, period, custom],
  );
  const view = useMemo(() => (scope ? { grant, scope } : null), [grant, scope]);
  return (
    <div className={`${f.root} ${p.surface}`}>
      <div className={f.person}>
        <div className={f.identity}>
          <span className={`${p.avatar} ${f.avatar}`} aria-hidden="true">
            <UserRound size={26} />
          </span>
          <div className={f.who}>
            <h2>{profile(grant.ownerId)}</h2>
            <ul className={f.facts}>
              <li>
                <Eye aria-hidden size={16} />
                Read only
              </li>
              <li>
                <Globe aria-hidden size={16} />
                {grant.zone}
              </li>
              <li>
                <Timer aria-hidden size={16} />
                Access until {timeLabel(grant.expiresAt)}
              </li>
            </ul>
          </div>
        </div>
        <div className={f.switches} role="group" aria-label="Measurement">
          {[...grant.scopes]
            .sort((a, b) => b.metric.localeCompare(a.metric))
            .map(({ metric: item }) => {
              const Icon = item === "steps" ? Footprints : Moon;
              return (
                <button
                  key={item}
                  aria-pressed={metric === item}
                  onClick={() => {
                    if (item === metric) return;
                    setMetric(item);
                    const next = bounds(grant, item);
                    edit(
                      period === "Custom" && next ? { from: next.from, to: next.to } : undefined,
                    );
                  }}
                >
                  <Icon size={19} aria-hidden />
                  {metricName(item)}
                </button>
              );
            })}
        </div>
      </div>
      {allowed ? (
        <div className={f.filters} data-custom={period === "Custom" || undefined}>
          <label className={f.field}>
            <span>Period</span>
            <select
              value={period}
              onChange={(e) => {
                const next = e.target.value as Period;
                if (next === "Custom") edit({ from: allowed.from, to: allowed.to });
                change(next);
              }}
            >
              {periods.map((item) => (
                <option key={item}>{item}</option>
              ))}
            </select>
          </label>
          {period === "Custom" && (
            <>
              <label className={f.field}>
                <span>From</span>
                <input
                  type="date"
                  value={custom?.from ?? allowed.from}
                  min={allowed.from}
                  max={allowed.to}
                  onChange={(e) => edit({ from: e.target.value, to: custom?.to ?? allowed.to })}
                />
              </label>
              <label className={f.field}>
                <span>To</span>
                <input
                  type="date"
                  value={custom?.to ?? allowed.to}
                  min={allowed.from}
                  max={allowed.to}
                  onChange={(e) => edit({ from: custom?.from ?? allowed.from, to: e.target.value })}
                />
              </label>
            </>
          )}
          <p className={f.available}>
            <CalendarRange aria-hidden size={17} />
            Available from {reportDay(allowed.from)} through {reportDay(allowed.to)}
          </p>
        </div>
      ) : (
        <div className={`${p.panel} ${p.empty}`}>
          <span className={p.tile} data-tone="quiet">
            <CalendarX2 aria-hidden size={26} />
          </span>
          <p>No closed days are available within this approval.</p>
        </div>
      )}
      {view ? (
        giveView(view, [grant.grantId, grant.version, metric, scope?.from, scope?.to].join("/"))
      ) : allowed ? (
        <p role="status" className={p.notice}>
          <CalendarX2 aria-hidden size={20} />
          <span className={p.body}>
            Choose dates inside the approved range, with the first date on or before the last.
          </span>
        </p>
      ) : null}
    </div>
  );
}
