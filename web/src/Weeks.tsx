import { type CSSProperties } from "react";
import { type Days, type Metric, dateAt, format, labels } from "./health";

/** Compact cell text. The spoken text beside it carries the full wording. */
const short = (value: number, metric: Metric) =>
  metric === "steps"
    ? value.toLocaleString("en-US")
    : Math.floor(value / 60) + ":" + String(value % 60).padStart(2, "0");

/**
 * The 35 days as five written-in weeks, the last one highlighted. A day without a record stays
 * blank, so it can never be read as a zero. Selecting a cell moves the chart to that day. The
 * chart's own slider offers the same selection to a keyboard.
 */
export function Weeks({
  days,
  metric,
  shown,
  inspect,
}: {
  days: Days;
  metric: Metric;
  shown: number;
  inspect: (index: number) => void;
}) {
  const top = Math.max(1, ...days.map((v) => v ?? 0));
  const spoken = (v: number | null) =>
    v === null ? "no record" : format(v, metric) + (metric === "steps" ? " steps" : "");
  return (
    <div className="weeks">
      <h3>
        Five weeks{" "}
        <span className="minor">{metric === "steps" ? "steps a day" : "hours and minutes"}</span>
      </h3>
      <div className="weekdays" aria-hidden="true">
        {days.slice(0, 7).map((_, i) => (
          <span key={i}>{dateAt(i, true).slice(0, 3)}</span>
        ))}
      </div>
      <ol className="sheetDays" aria-label={labels[metric] + ", five weeks by day"}>
        {days.map((v, i) => (
          <li
            key={i}
            className={
              (i < 28 ? "prior" : "recent") +
              (v === null ? " blank" : "") +
              (i === shown ? " shown" : "")
            }
            onClick={() => inspect(i)}
          >
            <span className="sr">{dateAt(i, true) + ", " + spoken(v)}</span>
            <span className="date" aria-hidden="true">
              {(i === 0 || dateAt(i).endsWith(" 1")) && (
                <span className="month">{dateAt(i).split(" ")[0]} </span>
              )}
              {dateAt(i).split(" ")[1]}
            </span>
            <span className="entry" aria-hidden="true">
              {v !== null && short(v, metric)}
            </span>
            {v !== null && (
              <span
                className="stroke"
                aria-hidden="true"
                style={{ "--share": v / top } as CSSProperties & Record<"--share", number>}
              />
            )}
          </li>
        ))}
      </ol>
    </div>
  );
}
