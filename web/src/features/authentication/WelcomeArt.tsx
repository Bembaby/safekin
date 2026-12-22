import s from "../../shared/ui/Family.module.css";

// Five made-up weeks. Null is a day nobody recorded, which stays blank. Decorative only.
const weeks = [
  [0.72, 0.84, 0.78, 0.92, 0.76, 0.96, 0.7],
  [0.88, 0.7, null, 0.82, 0.75, 0.86, 0.74],
  [0.94, 0.66, 0.9, 0.77, 0.85, null, 0.68],
  [0.74, 0.91, 0.65, 0.83, 0.77, 0.93, 0.88],
  [0.63, 0.55, 0.61, null, 0.79, 0.49, 0.58],
];
const [wide, tall] = [70, 46];

export function WelcomeArt() {
  return (
    <svg className={s.art} viewBox="0 0 492 232" aria-hidden="true" focusable="false">
      {weeks.map((week, row) =>
        week.map((share, column) => {
          const x = 1 + column * wide;
          const y = 1 + row * tall;
          const last = row === weeks.length - 1;
          return (
            <g key={x + "," + y}>
              <rect className={s.artCell} x={x} y={y} width={wide} height={tall} />
              {last && (
                <rect
                  className={column === 6 ? s.artToday : s.artWeek}
                  x={x + 0.5}
                  y={y + 0.5}
                  width={wide - 1}
                  height={tall - 1}
                />
              )}
              {share !== null && (
                <rect
                  className={last ? s.artRecent : s.artPrior}
                  x={x + 8}
                  y={y + tall / 2 - 5}
                  width={(wide - 16) * share}
                  height="10"
                />
              )}
            </g>
          );
        }),
      )}
    </svg>
  );
}
