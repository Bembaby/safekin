import { useEffect, useRef, useState, type FormEvent } from "react";
import { SheetMark, syncThemeColor } from "../shared/ui/Identity";
import {
  getReport,
  listFiles,
  original,
  ReadError,
  type FileStatus,
  type Report,
  type Selection,
} from "./client";
import { Sheet } from "./Sheet";

type Session = { code: string; files: FileStatus[] };
const names = {
  week: "Original week",
  zero: "Recorded zero",
  empty: "No readings",
  invalid: "Duplicate day",
};
const outcomes = { ready: "Ready", failed: "Failed", pending: "Pending" };

function Unlock({ open }: { open: (s: Session) => void }) {
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const pending = useRef<AbortController | null>(null);
  useEffect(() => () => pending.current?.abort(), []);
  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const field = e.currentTarget.elements.namedItem("code") as HTMLInputElement;
    const code = field.value.trim();
    field.value = "";
    setBusy(true);
    setError("");
    const controller = new AbortController();
    pending.current = controller;
    try {
      const files = await listFiles(code, controller.signal);
      if (!controller.signal.aborted) open({ code, files });
    } catch (reason) {
      setError(
        reason instanceof ReadError && reason.status === 401
          ? "That code didn’t match. Copy the current code from your terminal."
          : "The file list is unavailable. Check the local service and try again.",
      );
      setBusy(false);
      field.focus();
    }
  }
  return (
    <main className="unlock">
      <h1>Review a fictional week</h1>
      <p>
        See how one missing day changes a visit summary. This lab only reads the examples that came
        with it.
      </p>
      <form onSubmit={submit} className="tray">
        <label htmlFor="code">Local access code</label>
        <div className="row">
          <input
            id="code"
            name="code"
            required
            type="password"
            autoComplete="off"
            spellCheck={false}
            maxLength={64}
            aria-describedby="instructions"
          />
          <button className="primary" disabled={busy}>
            {busy ? "Opening…" : "Open examples"}
          </button>
        </div>
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
      </form>
      <p id="instructions">
        In the <code>reporting</code> directory, run this command and paste the temporary code
        above.
      </p>
      <code className="command">docker compose exec api python -m safekin_reporting code</code>
    </main>
  );
}

function Reading({
  session,
  selection,
  choose,
}: {
  session: Session;
  selection: Selection;
  choose: (s: Selection) => void;
}) {
  const [result, setResult] = useState<Report | ReadError>();
  const [attempt, retry] = useState(0);
  useEffect(() => {
    const request = new AbortController();
    getReport(session.code, selection, request.signal).then(
      (data) => {
        if (!request.signal.aborted) setResult(data);
      },
      (error: unknown) => {
        if (!request.signal.aborted)
          setResult(error instanceof ReadError ? error : new ReadError(503));
      },
    );
    return () => request.abort();
  }, [session, selection, attempt]);
  if (!result) return <p role="status">Reading the selected days…</p>;
  if (result instanceof ReadError) {
    const denied = result.status === 401 || result.status === 403;
    return (
      <div role="alert" className="notice">
        <h2>{denied ? "Report access is restricted" : "Couldn’t verify this report"}</h2>
        <p>
          {denied
            ? "Close these examples and enter a reviewer code to read the daily totals."
            : "The readings are hidden. Check the local service and try again."}
        </p>
        {result.reference && (
          <p>
            Request <code>{result.reference}</code>
          </p>
        )}
        {!denied && (
          <button
            onClick={() => {
              setResult(undefined);
              retry(attempt + 1);
            }}
          >
            Try again
          </button>
        )}
      </div>
    );
  }
  return <Sheet report={result} selection={selection} choose={choose} />;
}

function Review({ session }: { session: Session }) {
  const [{ selection, revision }, select] = useState({ selection: original, revision: 0 });
  function choose(next: Selection) {
    select({ selection: next, revision: revision + 1 });
  }
  const current = session.files.find((f) => f.id === selection.id)!;
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => {
    heading.current?.focus();
  }, []);
  return (
    <main className="frame">
      <div className="title">
        <h1 tabIndex={-1} ref={heading}>
          Visit summary
        </h1>
        <p>Sam’s fictional step records</p>
      </div>
      <div className="workspace">
        <aside aria-labelledby="files">
          <h2 id="files">Example files</h2>
          <ul>
            {session.files.map((file) => (
              <li key={file.id}>
                <button
                  aria-pressed={file.id === current.id}
                  onClick={() => choose({ ...selection, id: file.id, check: false })}
                >
                  <span>{names[file.id]}</span>
                  <span className={file.status === "failed" ? "error" : "outcome"}>
                    {outcomes[file.status]}
                  </span>
                </button>
              </li>
            ))}
          </ul>
          <p className="hint">
            Switch between the first two files to see what happens on December 4.
          </p>
        </aside>
        <section aria-label={names[current.id]} className="record">
          {current.status === "failed" ? (
            <div className="notice" role="status">
              <h2>Two totals for December 1</h2>
              <p>
                The file failed validation. Neither total was chosen, and no readings from this file
                were saved.
              </p>
              <p>Choose another example to see a report.</p>
            </div>
          ) : current.status === "pending" ? (
            <div className="notice" role="status">
              <h2>Waiting for this file</h2>
              <p>No result has been saved yet. Reopen the examples after processing finishes.</p>
            </div>
          ) : (
            <Reading key={revision} session={session} selection={selection} choose={choose} />
          )}
        </section>
      </div>
    </main>
  );
}

export function App() {
  const [session, setSession] = useState<Session>();
  const [theme, setTheme] = useState("System");
  useEffect(() => {
    document.documentElement.dataset.theme = theme;
    syncThemeColor(theme);
  }, [theme]);
  useEffect(() => {
    const close = () => setSession(undefined);
    window.addEventListener("pagehide", close);
    return () => window.removeEventListener("pagehide", close);
  }, []);
  return (
    <>
      <header>
        <div className="strip">
          Fictional data only. No connection to a phone or family account.
        </div>
        <div className="frame mast">
          <div className="brand">
            <SheetMark />
            SafeKin
          </div>
          <div className="row">
            <select
              aria-label="Color theme"
              value={theme}
              onChange={(e) => setTheme(e.target.value)}
            >
              <option value="System">System theme</option>
              <option>Light</option>
              <option>Dark</option>
            </select>
            {session && <button onClick={() => setSession(undefined)}>Close examples</button>}
          </div>
        </div>
      </header>
      {session ? <Review session={session} /> : <Unlock open={setSession} />}
    </>
  );
}
