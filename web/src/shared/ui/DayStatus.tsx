import type { DisplayDay } from "../../core/api/schema";
import g from "./DayStatus.module.css";

/** Presentation classes for one reporting day. Each class has its own shape, so color is never the only cue. */
export type DayKind = "total" | "zero" | "missing" | "waiting" | "withdrawn" | "invalid";
export const gapKinds = ["missing", "waiting", "withdrawn", "invalid"] as const;

export function kindOf(row: DisplayDay): DayKind {
  if (row.status !== "available") return row.status;
  return row.value === 0 ? "zero" : "total";
}

/** Names for the chart key. The table keeps the full status wording for each day. */
export const keyName: Record<DayKind, string> = {
  total: "Daily total",
  zero: "Zero recorded",
  missing: "No recorded data",
  waiting: "Waiting for access key",
  withdrawn: "Withdrawn",
  invalid: "Unable to verify",
};

export function tally(rows: DisplayDay[]) {
  const counts: Record<DayKind, number> = {
    total: 0,
    zero: 0,
    missing: 0,
    waiting: 0,
    withdrawn: 0,
    invalid: 0,
  };
  for (const row of rows) counts[kindOf(row)]++;
  return counts;
}

/** Draws one status mark centered on x and y. Shapes stay within 6 units of the center. */
export function Marks({ kind, x, y }: { kind: DayKind; x: number; y: number }) {
  switch (kind) {
    case "total":
      return (
        <path
          className={g.total}
          d={`M${x - 3} ${y + 5.5}V${y - 3.5}a2 2 0 0 1 2-2h2a2 2 0 0 1 2 2v9z`}
        />
      );
    case "zero":
      return <circle className={g.zero} cx={x} cy={y} r={4.5} />;
    case "missing":
      return <path className={g.missing} d={`M${x - 4} ${y - 4}l8 8m0-8l-8 8`} />;
    case "waiting":
      return <path className={g.waiting} d={`M${x - 4} ${y - 5}h8l-8 10h8z`} />;
    case "withdrawn":
      return (
        <g className={g.withdrawn}>
          <circle cx={x} cy={y} r={4.5} />
          <path d={`M${x - 3.2} ${y + 3.2}l6.4-6.4`} />
        </g>
      );
    case "invalid":
      return (
        <g className={g.invalid}>
          <path className={g.plate} d={`M${x} ${y - 5.5}l5.6 10H${x - 5.6}z`} />
          <path d={`M${x} ${y - 1.6}v2.4m0 2.6v.01`} />
        </g>
      );
  }
}

/** Inline glyph sized to the surrounding text. Decorative: the adjacent text names the status. */
export function DayGlyph({ kind }: { kind: DayKind }) {
  return (
    <svg className={g.glyph} viewBox="0 0 16 16" width="16" height="16" aria-hidden="true">
      <Marks kind={kind} x={8} y={8} />
    </svg>
  );
}
