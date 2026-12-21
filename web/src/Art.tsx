import type { Days } from "./health";

// Original geometric art for the anonymous walkthrough only. Every piece is decorative and
// hidden from assistive technology; the surrounding text carries the meaning.

/** A flat, round watch body. The screen content is real HTML layered above it. */
export function WatchCase() {
  return (
    <svg className="watchArt" viewBox="0 0 240 300" aria-hidden="true" focusable="false">
      <rect className="strap" x="70" y="0" width="100" height="84" rx="20" />
      <rect className="strap" x="70" y="216" width="100" height="84" rx="20" />
      <rect className="crown" x="214" y="132" width="13" height="36" rx="5" />
      <circle className="case" cx="120" cy="150" r="104" />
      <circle className="bezel" cx="120" cy="150" r="95" />
      <g className="ticks">
        {Array.from({ length: 60 }, (_, i) => (
          <line
            key={i}
            x1="120"
            y1="58"
            x2="120"
            y2={i % 5 ? 62.5 : 66}
            transform={"rotate(" + i * 6 + " 120 150)"}
          />
        ))}
      </g>
      <circle className="glass" cx="120" cy="150" r="81" />
    </svg>
  );
}

/** The shape of a median change: level, then a step down, up or none. */
export function Step({ change }: { change: number | null }) {
  const [from, to] =
    change === null ? [8, 8] : change < 0 ? [4, 12] : change > 0 ? [12, 4] : [8, 8];
  return (
    <svg className="stepGlyph" viewBox="0 0 28 16" aria-hidden="true" focusable="false">
      {change === null ? (
        <path d="M2 8h7m3 0h4m3 0h7" />
      ) : (
        <path d={"M2 " + from + "h11v" + (to - from) + "h13"} />
      )}
    </svg>
  );
}

/** A compact strip of the exact days a consent would share, gaps left open. */
export function Strip({ days }: { days: Days }) {
  const top = Math.max(1, ...days.map((v) => v ?? 0));
  return (
    <svg className="preview" viewBox="0 0 140 28" preserveAspectRatio="none" aria-hidden="true">
      {days.map((v, i) =>
        v === null ? (
          <rect key={i} className="open" x={i * 4 + 0.75} y="1" width="2.5" height="26" rx="1" />
        ) : (
          <rect
            key={i}
            className={i < 28 ? "prior" : "recent"}
            x={i * 4 + 0.5}
            y={27 - Math.max(1.5, (v / top) * 25)}
            width="3"
            height={Math.max(1.5, (v / top) * 25)}
            rx="1"
          />
        ),
      )}
    </svg>
  );
}
