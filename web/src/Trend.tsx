import { useState, type CSSProperties, type PointerEvent, type ReactNode } from "react";
import { type Days, type Metric, compare, dateAt, format, labels, source } from "./health";
import { Weeks } from "./Weeks";

type Vars = CSSProperties & Record<`--${string}`, number | string>;

/** Rounded axis steps: 1, 2, 2.5 or 5 times a power of ten for steps, whole hours for sleep. */
function axis(max: number, metric: Metric) {
  const peak = Math.max(max, metric === "steps" ? 1000 : 60);
  const third = peak / 3;
  const power = 10 ** Math.floor(Math.log10(third));
  const unit =
    metric === "steps"
      ? [1, 2, 2.5, 5, 10].map((m) => m * power).find((u) => u >= third)!
      : ([60, 120, 180, 240, 360].find((u) => u >= third) ?? 480);
  const top = Math.ceil(peak / unit) * unit;
  return { top, ticks: Array.from({ length: Math.round(top / unit) + 1 }, (_, i) => i * unit) };
}

export function Trend({
  days,
  metric,
  defaultRange = 7,
  lead,
}: {
  days: Days;
  metric: Metric;
  defaultRange?: number;
  /** Readings shown beside the chart, such as the latest day on Home. */
  lead?: ReactNode;
}) {
  const [table, showTable] = useState(false);
  const [range, setRange] = useState(defaultRange);
  const [pick, setPick] = useState(34);
  const [hover, setHover] = useState<number>();
  const { recent, earlier, diff, percent } = compare(days);
  const start = 35 - range;
  const items = days.slice(-range).map((v, i) => ({ v, i: i + start }));
  const n = items.filter((o) => o.v !== null).length;
  const missing = items.filter((o) => o.v === null);
  const unit = metric === "steps" ? "steps" : "minutes";
  const name = labels[metric].toLowerCase();
  const { top, ticks } = axis(
    Math.max(earlier.median ?? 0, recent.median ?? 0, ...items.map((o) => o.v ?? 0)),
    metric,
  );
  // The inspected day: a hovered column first, then the chosen one, then the latest day.
  const chosen = pick >= start ? pick : 34;
  const shown = hover !== undefined && hover >= start ? hover : chosen;
  const day = days[shown];
  const height = (value: number) => (value / top) * 100 + "%";
  // Columns before index 28 belong to the prior 28 days, the rest to the latest 7.
  const cut = (Math.max(0, 28 - start) / range) * 100;
  const spoken = (v: number | null) =>
    v === null ? "No record" : format(v, metric) + (metric === "steps" ? " steps" : "");
  const locate = (e: PointerEvent<HTMLDivElement>) => {
    const box = e.currentTarget.getBoundingClientRect();
    const column = Math.floor(((e.clientX - box.left) / box.width) * range);
    return start + Math.min(range - 1, Math.max(0, column));
  };
  function axisLabel(i: number) {
    if (range === 7) {
      const [weekday, date] = dateAt(i, true).split(", ");
      return (
        <>
          <span>{weekday}</span>
          <span>{date}</span>
        </>
      );
    }
    if (range === 14) {
      // The month sits under the first day and under the 1st, so labels never collide.
      const [month, date] = dateAt(i).split(" ");
      return (
        <>
          <span>{date}</span>
          {(i === start || date === "1") && <span>{month}</span>}
        </>
      );
    }
    return i % 7 === 0 ? dateAt(i) : "";
  }
  const inspect = (index: number) => {
    // A day outside the plotted range opens all five weeks first.
    if (index < start) setRange(35);
    setHover(undefined);
    setPick(index);
  };
  return (
    <section className={"trend" + (lead ? " led" : "")}>
      {lead && <div className="lead">{lead}</div>}
      <div className="daily">
        <div className="trendHead">
          <h2>Daily {name}</h2>
          <div className="tools">
            <select
              aria-label="Date range"
              value={range}
              onChange={(e) => setRange(+e.target.value)}
            >
              {[7, 14, 30, 35].map((r) => (
                <option key={r} value={r}>
                  Last {r} days
                </option>
              ))}
            </select>
            <button className="outline" onClick={() => showTable(!table)}>
              {table ? "Chart" : "Table"}
            </button>
          </div>
        </div>
        {table ? (
          <div
            className="tableWrap"
            tabIndex={0}
            role="region"
            aria-label={labels[metric] + " table"}
          >
            <table>
              <caption>
                {labels[metric]} by date · {source(metric)}
              </caption>
              <thead>
                <tr>
                  <th scope="col">Date</th>
                  <th scope="col">{metric === "steps" ? "Steps" : "Duration"}</th>
                </tr>
              </thead>
              <tbody>
                {items.map(({ v, i }) => (
                  <tr key={i} className={v === null ? "open" : undefined}>
                    <th scope="row">{dateAt(i, true)}</th>
                    <td>{format(v, metric)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <div className={"chart span" + range}>
            <p className="readout" aria-hidden="true">
              <span className="when">{dateAt(shown, true)}</span>
              <strong>{day === null ? "No record" : format(day, metric)}</strong>
              {day !== null && metric === "steps" && <span className="unit">steps</span>}
            </p>
            <div className="frame">
              <div className="yaxis" aria-hidden="true">
                {ticks.map((t) => (
                  <span key={t} style={{ bottom: height(t) }}>
                    {metric === "steps" ? t.toLocaleString("en-US") : t / 60 + "h"}
                  </span>
                ))}
              </div>
              <div
                className="plot"
                aria-hidden="true"
                onPointerMove={(e) => setHover(locate(e))}
                onPointerLeave={() => setHover(undefined)}
                onPointerDown={(e) => setPick(locate(e))}
              >
                {cut > 0 && <span className="band" style={{ left: cut + "%" }} />}
                {ticks.map((t) => (
                  <span key={t} className="grid" style={{ bottom: height(t) }} />
                ))}
                <div className="cols">
                  {items.map(({ v, i }, k) => (
                    <div
                      key={i}
                      className={
                        "col " + (i < 28 ? "prior" : "recent") + (i === shown ? " shown" : "")
                      }
                    >
                      {v === null ? (
                        <span className="slot" />
                      ) : v === 0 ? (
                        <span className="zero" />
                      ) : (
                        <span className="bar" style={{ height: height(v), "--n": k } as Vars} />
                      )}
                      {range === 7 && (
                        <b style={{ bottom: v === null ? 0 : height(v) }}>
                          {v === null ? "No record" : format(v, metric)}
                        </b>
                      )}
                    </div>
                  ))}
                </div>
                {earlier.median !== null && (
                  <span
                    className="median prior"
                    style={{
                      bottom: height(earlier.median),
                      right: cut > 0 ? 100 - cut + "%" : 0,
                    }}
                  />
                )}
                {recent.median !== null && (
                  <span
                    className="median recent"
                    style={{ bottom: height(recent.median), left: cut + "%" }}
                  />
                )}
              </div>
              <div className="xaxis" aria-hidden="true">
                {items.map(({ i }) => (
                  <span key={i}>{axisLabel(i)}</span>
                ))}
              </div>
              <input
                className="scrub"
                type="range"
                min={start}
                max={34}
                step={1}
                value={chosen}
                onKeyDown={() => setHover(undefined)}
                onChange={(e) => {
                  setHover(undefined);
                  setPick(+e.target.value);
                }}
                aria-label={"Inspect daily " + name}
                aria-valuetext={dateAt(chosen, true) + ", " + spoken(days[chosen])}
              />
            </div>
          </div>
        )}
        <p className="minor coverage">
          {dateAt(start)} to Dec 7, 2026 · {n} of {range} days recorded.{" "}
          {missing.length > 0 && (
            <>No record on {missing.map((o) => dateAt(o.i)).join(", ")}. Gaps are excluded.</>
          )}
        </p>
        <p className="minor">
          {source(metric)} · America/
          <wbr />
          New_York
        </p>
      </div>
      <dl className="compare">
        <div className="recent">
          <dt>7-day median</dt>
          <dd>
            <strong>
              {recent.median === null ? "Unavailable" : format(recent.median, metric)}
            </strong>
            <span>{recent.count} of 7 days</span>
          </dd>
        </div>
        <div className="prior">
          <dt>Prior 28 days</dt>
          <dd>
            <strong>
              {earlier.median === null ? "Unavailable" : format(earlier.median, metric)}
            </strong>
            <span>{earlier.count} of 28 days</span>
          </dd>
        </div>
        <div>
          <dt>Change</dt>
          <dd>
            <strong>
              {diff === null ? "Withheld" : percent === null ? diff + " " + unit : percent + "%"}
            </strong>
            <span>
              {diff !== null
                ? Math.abs(diff).toLocaleString("en-US") +
                  " " +
                  unit +
                  (diff < 0 ? " lower" : diff > 0 ? " higher" : " difference")
                : "Too few days"}
            </span>
          </dd>
        </div>
      </dl>
      <Weeks days={days} metric={metric} shown={shown} inspect={inspect} />
    </section>
  );
}
