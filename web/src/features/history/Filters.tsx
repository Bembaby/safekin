import { useMemo, useState, type ReactNode } from "react";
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
    <div className={f.root}>
      <div className={f.person}>
        <h2>{profile(grant.ownerId)}</h2>
        <ul className={f.facts}>
          <li>Read only</li>
          <li>{grant.zone}</li>
          <li>Access until {timeLabel(grant.expiresAt)}</li>
        </ul>
      </div>
      <div className={f.filters}>
        <div className={f.switches} role="group" aria-label="Measurement">
          {[...grant.scopes]
            .sort((a, b) => b.metric.localeCompare(a.metric))
            .map(({ metric: item }) => (
              <button
                key={item}
                aria-pressed={metric === item}
                onClick={() => {
                  if (item === metric) return;
                  setMetric(item);
                  const next = bounds(grant, item);
                  edit(period === "Custom" && next ? { from: next.from, to: next.to } : undefined);
                }}
              >
                {metricName(item)}
              </button>
            ))}
        </div>
        {allowed && (
          <>
            <label className={f.field}>
              Period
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
                  From
                  <input
                    type="date"
                    value={custom?.from ?? allowed.from}
                    min={allowed.from}
                    max={allowed.to}
                    onChange={(e) => edit({ from: e.target.value, to: custom?.to ?? allowed.to })}
                  />
                </label>
                <label className={f.field}>
                  To
                  <input
                    type="date"
                    value={custom?.to ?? allowed.to}
                    min={allowed.from}
                    max={allowed.to}
                    onChange={(e) =>
                      edit({ from: custom?.from ?? allowed.from, to: e.target.value })
                    }
                  />
                </label>
              </>
            )}
            <p className={f.available}>
              Available from {reportDay(allowed.from)} through {reportDay(allowed.to)}
            </p>
          </>
        )}
      </div>
      {!allowed && (
        <div className={`${p.panel} ${p.empty}`}>
          <p>No closed days are available within this approval.</p>
        </div>
      )}
      {view ? (
        giveView(view, [grant.grantId, grant.version, metric, scope?.from, scope?.to].join("/"))
      ) : allowed ? (
        <p role="status" className={p.notice}>
          <span className={p.body}>
            Choose dates inside the approved range, with the first date on or before the last.
          </span>
        </p>
      ) : null}
    </div>
  );
}
