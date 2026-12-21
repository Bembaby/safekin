import {
  useId,
  useLayoutEffect,
  useRef,
  useState,
  type KeyboardEvent,
  type MouseEvent,
} from "react";
import { ChevronDown, TableProperties } from "lucide-react";
import type { DisplayDay, Metric } from "../../core/api/schema";
import { label, reportDay, calendar, metricName, number, units } from "../ui/format";
import { DayGlyph, Marks, keyName, kindOf, type DayKind } from "../ui/DayStatus";
import p from "../ui/Panels.module.css";
import c from "./Daily.module.css";

const shortDay = new Intl.DateTimeFormat("en-US", { weekday: "short", timeZone: "UTC" });
const longDay = new Intl.DateTimeFormat("en-US", { weekday: "long", timeZone: "UTC" });
const keyOrder: DayKind[] = ["total", "zero", "missing", "waiting", "withdrawn", "invalid"];

type Box = { width: number; scale: number };

/** Positions for one chart. Every selected day keeps its own column, including days without a total. */
function geometry(rows: DisplayDay[], metric: Metric, box: Box) {
  const count = Math.max(1, rows.length);
  const unit = metric === "steps" ? 1000 : 3600;
  const top = Math.max(0, ...rows.map((r) => (r.status === "available" ? r.value : 0)));
  const max = Math.max(unit, Math.ceil(top / (2 * unit)) * 2 * unit);
  const tick = (value: number) => (metric === "steps" ? number(value, metric) : value / 3600 + "h");
  const ticks = [max, max / 2, 0];
  const font = 14 * box.scale;
  const left = Math.ceil(18 + Math.max(...ticks.map((t) => tick(t).length)) * font * 0.62);
  const right = 14;
  const width = Math.max(240, box.width, left + right + count * 15);
  const step = (width - left - right) / count;
  const every = Math.max(1, Math.ceil((font * 5.4) / step));
  const twoLine = every === 1 && count <= 14;
  const head = Math.ceil(font) + 8;
  const plot = box.width < 480 ? 168 : 208;
  const base = head + plot;
  const line = Math.ceil(font * 1.35);
  return {
    max,
    tick,
    ticks,
    font,
    left,
    right,
    width,
    step,
    every,
    twoLine,
    base,
    line,
    height: base + 14 + line * (twoLine ? 2 : 1) + 4,
    bar: Math.max(3, Math.min(24, step * 0.56)),
    x: (i: number) => left + step * (i + 0.5),
    y: (value: number) => base - (plot * value) / max,
    band: (i: number) => {
      const from = left + step * i + 1;
      return `M${from} ${head - 6}H${from + Math.max(1, step - 2)}V${base}H${from}Z`;
    },
  };
}

export function Daily({
  rows,
  metric,
  expanded,
  zone = "America/New_York",
}: {
  rows: DisplayDay[];
  metric: Metric;
  expanded: boolean;
  zone?: string;
}) {
  const id = useId();
  const clip = "sk-plot" + id.replace(/[^\w-]/g, "");
  const viewport = useRef<HTMLDivElement>(null);
  const announcement = useRef<HTMLSpanElement>(null);
  const [box, measure] = useState<Box>({ width: 570, scale: 1 });
  const [hover, point] = useState<number>();
  const [active, choose] = useState<number>();
  const [focused, setFocused] = useState(false);
  const g = geometry(rows, metric, box);
  // Only a deliberate selection should speak a value. Clear the old announcement
  // before paint on refresh, including a correction or withdrawal of this day.
  useLayoutEffect(() => {
    if (announcement.current) announcement.current.textContent = "";
  }, [rows, metric]);
  useLayoutEffect(() => {
    const node = viewport.current;
    if (!node) return;
    const read = () => {
      const root = Number.parseFloat(getComputedStyle(document.documentElement).fontSize);
      const scale = root > 0 ? Math.min(2.5, Math.max(1, root / 16)) : 1;
      const width = Math.floor(node.clientWidth);
      measure((old) => (old.width === width && old.scale === scale ? old : { width, scale }));
    };
    const resize = new ResizeObserver(read);
    resize.observe(node);
    read();
    return () => resize.disconnect();
  }, []);
  useLayoutEffect(() => {
    // Open long periods at the newest days. Older days remain one scroll away.
    const node = viewport.current;
    if (node && node.scrollWidth > node.clientWidth) node.scrollLeft = node.scrollWidth;
  }, [g.width]);

  const title = metric === "steps" ? "Daily steps" : "Recorded session time";
  if (!rows.length)
    return (
      <section className={p.panel}>
        <h2 className={p.title}>{title}</h2>
        <p className={p.small}>No days are in this selection.</p>
      </section>
    );
  const first = calendar(rows[0].day);
  const last = calendar(rows[rows.length - 1].day);
  const shown = hover ?? active;
  const inspected = shown === undefined ? undefined : rows[shown];
  const present = keyOrder.filter((kind) => rows.some((row) => kindOf(row) === kind));
  const column = (event: MouseEvent<SVGSVGElement>) => {
    const x = event.clientX - event.currentTarget.getBoundingClientRect().left;
    if (x < g.left || x > g.width - g.right) return undefined;
    return Math.min(rows.length - 1, Math.max(0, Math.floor((x - g.left) / g.step)));
  };
  const reveal = (i: number) => {
    const node = viewport.current;
    if (!node) return;
    const x = g.x(i);
    const margin = g.step / 2 + 24;
    if (x - margin < node.scrollLeft) node.scrollLeft = Math.max(0, x - margin);
    else if (x + margin > node.scrollLeft + node.clientWidth)
      node.scrollLeft = x + margin - node.clientWidth;
  };
  const inspect = (index?: number) => {
    point(undefined);
    choose(index);
    const row = index === undefined ? undefined : rows[index];
    if (announcement.current) {
      announcement.current.textContent = row ? reportDay(row.day) + ", " + label(row, metric) : "";
    }
  };
  const move = (event: KeyboardEvent<HTMLDivElement>) => {
    const from = active ?? hover;
    const end = rows.length - 1;
    let next: number | undefined;
    if (event.key === "ArrowLeft") next = from === undefined ? end : Math.max(0, from - 1);
    else if (event.key === "ArrowRight") next = from === undefined ? end : Math.min(end, from + 1);
    else if (event.key === "Home") next = 0;
    else if (event.key === "End") next = end;
    else if (event.key === "Escape" && shown !== undefined) {
      event.preventDefault();
      inspect();
      return;
    }
    if (next === undefined) return;
    event.preventDefault();
    inspect(next);
    reveal(next);
  };
  const labelAt = (i: number) => {
    const half = g.font * 1.9;
    return Math.min(Math.max(g.x(i), g.left + half), g.width - half);
  };

  return (
    <section className={p.panel}>
      <div className={c.head}>
        <h2 className={p.title}>{title}</h2>
        <p className={c.range}>
          {first} to {last}
        </p>
      </div>
      <p className={p.small}>
        Fictional{" "}
        {metric === "steps"
          ? "combined totals. Phone steps can contribute."
          : "session durations. Naps and awake time may be included."}
      </p>
      <div className={c.readout}>
        {!inspected && (
          <p className={c.hint}>
            {focused
              ? "Use the left and right arrow keys to move between days."
              : "Select a day on the chart to see it here."}
          </p>
        )}
        <span className={c.announcement} ref={announcement} aria-live="polite" aria-atomic="true" />
        <p className={c.reading} aria-hidden="true">
          {inspected && (
            <>
              <span className={c.readDay}>
                {longDay.format(new Date(inspected.day))}, {reportDay(inspected.day)}
              </span>
              {inspected.status === "available" ? (
                <span className={c.readValue}>
                  <strong>{number(inspected.value, metric)}</strong> {units(metric)}
                </span>
              ) : (
                <span className={c.readValue}>
                  <DayGlyph kind={kindOf(inspected)} />
                  {label(inspected, metric)}
                </span>
              )}
            </>
          )}
        </p>
      </div>
      <div
        ref={viewport}
        tabIndex={0}
        role="region"
        aria-label={`${title} chart, ${first} to ${last}. Use the left and right arrow keys to inspect each day. Exact values are in the table below.`}
        className={c.plot}
        onKeyDown={move}
        onFocus={() => setFocused(true)}
        onBlur={() => {
          setFocused(false);
          inspect();
        }}
      >
        <svg
          width={g.width}
          height={g.height}
          viewBox={`0 0 ${g.width} ${g.height}`}
          aria-hidden="true"
          onPointerMove={(event) => {
            if (event.pointerType !== "touch") point(column(event));
          }}
          onPointerLeave={() => point(undefined)}
          onClick={(event) => {
            const i = column(event);
            if (i !== undefined) inspect(i);
          }}
        >
          <defs>
            <clipPath id={clip}>
              <path d={`M0 0H${g.width}V${g.base}H0Z`} />
            </clipPath>
          </defs>
          {rows.map(
            (row, i) =>
              row.status !== "available" && (
                <path key={"gap" + row.day} className={c.band} d={g.band(i)} />
              ),
          )}
          {shown !== undefined && (
            <path
              className={c.focus}
              d={g.band(0)}
              style={{ transform: `translateX(${g.step * shown}px)` }}
            />
          )}
          {g.ticks.map((value) => (
            <g key={value}>
              <line
                className={value === 0 ? c.baseline : c.grid}
                x1={g.left}
                x2={g.width - g.right}
                y1={g.y(value)}
                y2={g.y(value)}
              />
              <text
                className={c.axis}
                x={g.left - 10}
                y={g.y(value) + g.font * 0.35}
                textAnchor="end"
              >
                {g.tick(value)}
              </text>
            </g>
          ))}
          {rows.map((row, i) => {
            const x = g.x(i);
            if (row.status === "available" && row.value > 0) {
              const top = Math.min(g.y(row.value), g.base - 2);
              return (
                <rect
                  key={row.day}
                  className={c.bar}
                  x={x - g.bar / 2}
                  y={top}
                  width={g.bar}
                  height={g.base - top + 4}
                  rx={Math.min(4, g.bar / 2)}
                  clipPath={`url(#${clip})`}
                />
              );
            }
            return (
              <Marks
                key={row.day}
                kind={kindOf(row)}
                x={x}
                y={row.status === "available" ? g.base : g.base - 13}
              />
            );
          })}
          {rows.map((row, i) => {
            if (!g.twoLine && (rows.length - 1 - i) % g.every !== 0) return null;
            const x = labelAt(i);
            return (
              <text
                key={"label" + row.day}
                className={i === shown ? c.axis + " " + c.strong : c.axis}
                x={x}
                y={g.base + 14 + g.font}
                textAnchor="middle"
              >
                {g.twoLine ? (
                  <>
                    <tspan x={x} className={c.weekday}>
                      {shortDay.format(new Date(row.day))}
                    </tspan>
                    <tspan x={x} dy={g.line}>
                      {calendar(row.day)}
                    </tspan>
                  </>
                ) : (
                  calendar(row.day)
                )}
              </text>
            );
          })}
        </svg>
      </div>
      {present.some((kind) => kind !== "total") && (
        <ul className={c.legend} aria-label="Chart key">
          {present.map((kind) => (
            <li key={kind}>
              <DayGlyph kind={kind} />
              {keyName[kind]}
            </li>
          ))}
        </ul>
      )}
      <details className={c.details} open={expanded}>
        <summary aria-controls={id}>
          <TableProperties aria-hidden size={20} />
          Daily values and gaps <ChevronDown aria-hidden size={18} className={c.chevron} />
        </summary>
        <table id={id} className={c.table}>
          <caption>
            {metricName(metric)}, daily fictional summaries in {zone}
          </caption>
          <thead>
            <tr>
              <th scope="col">Reporting day</th>
              <th scope="col">Value or status</th>
            </tr>
          </thead>
          <tbody>
            {[...rows].reverse().map((r) => {
              const kind = kindOf(r);
              return (
                <tr key={r.day} data-kind={kind}>
                  <th scope="row">{reportDay(r.day)}</th>
                  <td>
                    {kind !== "total" && <DayGlyph kind={kind} />}
                    {label(r, metric)}
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </details>
    </section>
  );
}
