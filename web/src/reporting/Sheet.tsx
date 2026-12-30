import { useEffect, useRef, useState, type FormEvent } from "react";
import { dates, type Report, type Selection } from "./client";

const dayName = (day: string, options: Intl.DateTimeFormatOptions) =>
  new Date(day + "T12:00:00Z").toLocaleDateString("en-US", {
    timeZone: "America/New_York",
    ...options,
  });
const short = (day: string) => dayName(day, { month: "short", day: "numeric" });
const number = (value: number) => value.toLocaleString("en-US");

type Props = { report: Report; selection: Selection; choose: (s: Selection) => void };

function Range({ selection, choose }: Omit<Props, "report">) {
  const [editing, edit] = useState(false);
  const [error, setError] = useState(false);
  const change = useRef<HTMLButtonElement>(null);
  function apply(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const fields = new FormData(event.currentTarget);
    const start = String(fields.get("start"));
    const end = String(fields.get("end"));
    if (start > end) {
      setError(true);
      return;
    }
    edit(false);
    change.current?.focus();
    choose({ ...selection, start, end, check: false });
  }
  const label =
    dayName(selection.start, { month: "long", day: "numeric" }) +
    (selection.end === selection.start ? "" : " to " + Number(selection.end.slice(8))) +
    ", 2026";
  const options = dates.map((day) => (
    <option key={day} value={day}>
      {short(day)}
    </option>
  ));
  return (
    <>
      <div className="dateRow">
        <h2>{label}</h2>
        <button
          ref={change}
          aria-expanded={editing}
          onClick={() => {
            edit(!editing);
            setError(false);
          }}
        >
          {editing ? "Cancel" : "Change dates"}
        </button>
      </div>
      {editing && (
        <form onSubmit={apply} className="range tray">
          <label>
            First day
            <select name="start" defaultValue={selection.start}>
              {options}
            </select>
          </label>
          <label>
            Last day
            <select name="end" defaultValue={selection.end}>
              {options}
            </select>
          </label>
          <button className="primary">Show days</button>
          {error && (
            <p role="alert" className="error">
              Choose a last day on or after the first day.
            </p>
          )}
        </form>
      )}
    </>
  );
}

function Week({ days }: Pick<Report, "days">) {
  const max = Math.max(6000, ...days.map((d) => d.steps ?? 0));
  return (
    <ol className="week" aria-label="Steps by day">
      {days.map(({ date, steps }) => {
        const height = ((steps ?? 0) * 160) / max;
        return (
          <li key={date} className={steps === null ? "gap" : steps === 0 ? "zero" : ""}>
            <time dateTime={date}>
              {dayName(date, { weekday: "short" })} <span>{short(date)}</span>
            </time>
            <div className="plot" aria-hidden="true">
              {steps === null ? (
                <span className="cross">×</span>
              ) : steps === 0 ? (
                <span className="ring" />
              ) : (
                <>
                  <svg viewBox="0 0 42 160" preserveAspectRatio="none">
                    <rect x="0" y={160 - height} width="42" height={height} rx="3" />
                  </svg>
                  <svg className="across" viewBox="0 0 160 20" preserveAspectRatio="none">
                    <rect x="0" y="0" width={height} height="20" rx="3" />
                  </svg>
                </>
              )}
            </div>
            <span className="amount">{steps === null ? "Missing" : number(steps)}</span>
          </li>
        );
      })}
    </ol>
  );
}

function explain(report: Report) {
  const full = (day: string) => dayName(day, { month: "long", day: "numeric" });
  if (!report.recordedDays) return "No totals were reported for the selected dates.";
  const zero = report.days.find((d) => d.steps === 0);
  if (zero) return full(zero.date) + " has a recorded zero. It counts as a day with data.";
  if (report.missingDates.length === 1)
    return full(report.missingDates[0]) + " has no reading. Missing days stay out of the median.";
  if (report.missingDates.length) return "Missing days stay out of the median.";
  return "Every selected day has a recorded total.";
}

const outcomes = {
  off: "Compare the dates, source and totals with a simulated AI reply.",
  verified: "The simulated AI reply matched the counts, dates, source and median.",
  refused: "The provider declined. The original summary is unchanged.",
  timeout: "The check timed out. The original summary is unchanged.",
  invalid: "The reply failed validation. The original summary is unchanged.",
  unavailable: "The check is unavailable. The original summary is unchanged.",
};

export function Sheet({ report, selection, choose }: Props) {
  const { days, medianSteps, recordedDays, check } = report;
  const result = useRef<HTMLDivElement>(null);
  const figures = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (document.activeElement === document.body)
      (check === "off" ? figures : result).current?.focus();
  }, [check]);
  return (
    <>
      <Range selection={selection} choose={choose} />
      <div className="figures" aria-live="polite" tabIndex={-1} ref={figures}>
        <div>
          <span>Median daily steps</span>
          <strong>{medianSteps === null ? "Withheld" : number(medianSteps)}</strong>
        </div>
        <div>
          <span>Days recorded</span>
          <strong>
            {recordedDays} <small>of</small> {days.length}
          </strong>
        </div>
      </div>
      <Week days={days} />
      <p className="explanation">
        {explain(report)}
        {medianSteps === null &&
          " A median needs at least two readings and 70% of the selected days."}
      </p>
      <dl className="source">
        <div>
          <dt>Source</dt>
          <dd>Fictional combined steps</dd>
        </div>
        <div>
          <dt>Effective date</dt>
          <dd>
            {dayName(report.effectiveDate, { month: "short", day: "numeric", year: "numeric" })}
          </dd>
        </div>
        <div>
          <dt>Time zone</dt>
          <dd>New York</dd>
        </div>
      </dl>
      <div className="summary">
        <h3>Visit note</h3>
        <p>{report.summary}</p>
        <div className="validation" tabIndex={-1} ref={result}>
          {check === "verified" ? (
            <strong>Facts match</strong>
          ) : (
            <button onClick={() => choose({ ...selection, check: true })}>
              {check === "off" ? "Check summary" : "Check again"}
            </button>
          )}
          <p role="status">{outcomes[check]}</p>
        </div>
      </div>
    </>
  );
}
