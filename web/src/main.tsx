import { useState, useRef, useEffect, useId } from "react";
import {
  House,
  ChartNoAxesColumn,
  NotebookPen,
  FileText,
  Settings,
  UsersRound,
  Watch,
  Footprints,
  Moon,
  ChevronRight,
  ArrowLeft,
  Plus,
  ShieldCheck,
  Trash2,
  ArrowUpRight,
  Check,
  FlaskConical,
  CalendarDays,
  Gauge,
  StickyNote,
  Hourglass,
  Smartphone,
  EyeOff,
  Server,
  type LucideIcon,
} from "lucide-react";
import { type Metric, sample, format, scenarios, labels } from "./health";
import { type Grant, tabOnly } from "./api";
import { WatchCase } from "./Art";
import { WindowMark, syncThemeColor } from "./shared/ui/Identity";
import { Sharing } from "./Sharing";
import { Trend } from "./Trend";
import "./style.css";

const phone = {
  Home: House,
  History: ChartNoAxesColumn,
  Journal: NotebookPen,
  Reports: FileText,
  Settings,
};
const simulators = { Watch, Family: UsersRound };
const nav = { ...phone, ...simulators };
type Page = keyof typeof nav;
const headings = {
  Home: "Your overview",
  History: "Measurement history",
  Journal: "Your journal",
  Reports: "Visit report",
  Settings: "Lab settings",
  Watch: "Watch check-in",
  Family: "Family sharing",
};
const ledes = {
  Home: "Fictional readings for Sam, recorded through Dec 7. Compare recent days with the four weeks before them.",
  History: "One measurement at a time. Missing days stay visible and never count as zero.",
  Journal: "Fictional readings and notes you add here can join a visit summary.",
  Reports: "Choose what the summary shows, then present it read-only.",
  Settings: "Display choices for this tab. Nothing is kept after you reload.",
  Watch:
    "A browser stand-in for the watch companion. Marks wait on the watch until the phone receives them.",
  Family: "Rehearse a temporary, encrypted grant to a fictional caregiver, then withdraw it.",
};
const examples = [
  "Cuff · 122/76 mmHg, seated",
  "Cuff · 118/74 mmHg, seated",
  "Note · Walked after lunch",
  "Note · Woke twice overnight",
];
const mark = "Watch · Moment marked";
const metrics = ["steps", "sleep"] as const;
const notes = [
  "One missing day this week.",
  "Dec 2 is now 5,600 steps.",
  "Dec 4 has a recorded zero.",
  "Dec 2, 4 and 6 have no record.",
];
const kinds: Record<string, LucideIcon> = { Cuff: Gauge, Note: StickyNote, Watch };

/** A journal line split into its kind and content. The hidden separator keeps the full name. */
function Entry({ text }: { text: string }) {
  const at = text.indexOf(" · ");
  const kind = at < 0 ? "Note" : text.slice(0, at);
  const Icon = kinds[kind] ?? StickyNote;
  return (
    <>
      <span className={"symbol " + kind.toLowerCase()}>
        <Icon />
      </span>
      <span className="entryText">
        <span className="kind">{kind}</span>
        <span className="sr"> · </span>
        <span className="what">{at < 0 ? text : text.slice(at + 3)}</span>
      </span>
    </>
  );
}

function Action({
  icon: Icon,
  label,
  note,
  onClick,
}: {
  icon: LucideIcon;
  label: string;
  note: string;
  onClick: () => void;
}) {
  const id = useId();
  return (
    <button className="act" onClick={onClick} aria-labelledby={id} aria-describedby={id + "note"}>
      <span className="symbol">
        <Icon />
      </span>
      <span className="actText">
        <span id={id}>{label}</span>
        <small id={id + "note"}>{note}</small>
      </span>
      <ChevronRight className="go" />
    </button>
  );
}

export function Walkthrough() {
  const [page, setPage] = useState<Page>("Home");
  const [metric, select] = useState<Metric>("steps");
  const [scenario, setScenario] = useState(0);
  const [journal, update] = useState<string[]>([]);
  const [marks, queue] = useState(0);
  const [delivered, deliver] = useState(0);
  const [grant, setGrant] = useState<Grant>();
  const [include, includeNotes] = useState(false);
  const [visit, enter] = useState(false);
  const [large, larger] = useState(false);
  const [calm, settle] = useState(false);
  const [theme, change] = useState("System");
  const [message, say] = useState("");
  const main = useRef<HTMLElement>(null);
  const previous = useRef({ page, visit });
  const id = useId();
  const active = sample(metric, scenario);
  useEffect(() => syncThemeColor(theme), [theme]);
  const go = (dest: Page) => {
    say("");
    setPage(dest);
  };
  useEffect(() => {
    const content = main.current;
    const navigated = previous.current.page !== page || previous.current.visit !== visit;
    previous.current = { page, visit };
    window.scrollTo(0, 0);
    content?.focus({ preventScroll: true });
    // With large text the navigation can fill the phone display above the new page.
    if (navigated && content && content.getBoundingClientRect().top > window.innerHeight / 3)
      content.scrollIntoView({ block: "start" });
  }, [page, visit]);
  useEffect(() => {
    if (!grant) return;
    const t = setTimeout(() => setGrant(undefined), Math.max(0, grant.expires - Date.now()));
    return () => clearTimeout(t);
  }, [grant]);
  function add(text: string) {
    includeNotes(false);
    update([text, ...journal]);
    say("Sample entry added to your journal.");
  }
  const item = (p: Page) => {
    const Icon = nav[p];
    return (
      <div className="item" key={p}>
        <button aria-current={page === p ? "page" : undefined} onClick={() => go(p)}>
          <Icon />
          <span>{p}</span>
          {p === "Family" && grant && (
            <>
              {" "}
              <span className="badge">On</span>
            </>
          )}
        </button>
      </div>
    );
  };
  const controls = (
    <div className="segmented" role="group" aria-label="Measurement">
      {metrics.map((m) => (
        <button className="outline" key={m} onClick={() => select(m)} aria-pressed={m === metric}>
          {m === "steps" ? <Footprints /> : <Moon />}
          {labels[m]}
        </button>
      ))}
    </div>
  );
  const list = (
    <ul className="entries">
      {journal.map((item, i) => (
        <li key={i}>
          <Entry text={item} />
          <small className="stamp">Dec 8, 2026 · Sample entry</small>
          {!visit && page === "Journal" && (
            <button
              className="outline remove"
              aria-label={"Remove " + item}
              onClick={() => {
                includeNotes(false);
                update(journal.filter((_, j) => j !== i));
                say("Entry removed.");
              }}
            >
              <Trash2 />
            </button>
          )}
        </li>
      ))}
    </ul>
  );
  return (
    <div
      className={
        "app " + theme + (large ? " large" : "") + (visit ? " visit" : "") + (calm ? " calm" : "")
      }
    >
      <a className="skip" href="#main">
        Skip to content
      </a>
      <div className="shell">
        {!visit && (
          <aside className="rail">
            <div className="brand">
              <span className="logo">
                <WindowMark />
              </span>
              <span className="wordmark">
                SafeKin
                <small>Walkthrough</small>
              </span>
            </div>
            <div className="persona">
              <span className="avatar" aria-hidden="true">
                S
              </span>
              <span>
                <strong>Sam</strong>
                <small>Fictional wearer</small>
              </span>
            </div>
            <nav aria-label="Walkthrough">
              <p className="navLabel" id={id + "phone"}>
                Phone app
              </p>
              <div className="group" role="group" aria-labelledby={id + "phone"}>
                {(Object.keys(phone) as Page[]).map(item)}
              </div>
              <p className="navLabel" id={id + "sim"}>
                Simulators
              </p>
              <div className="group" role="group" aria-labelledby={id + "sim"}>
                {(Object.keys(simulators) as Page[]).map(item)}
              </div>
            </nav>
            <div className="sandbox">
              <ShieldCheck />
              <strong>{tabOnly ? "Browser demo" : "Local sandbox"}</strong>
              <p>Synthetic data only. Reload to reset this tab.</p>
            </div>
          </aside>
        )}
        <main ref={main} id="main" tabIndex={-1}>
          <header className="strip">
            <span className="specimen">
              <FlaskConical />
              <strong>Synthetic example</strong>
              <span>Sam and Alex are fictional</span>
            </span>
            {tabOnly && !visit && (
              <a
                className="familyLink"
                href="https://safekin-staging.vercel.app/family"
                rel="noreferrer"
              >
                Caregiver sign-in
              </a>
            )}
            <span className="today">
              <CalendarDays />
              Dec 8, 2026
            </span>
          </header>
          <div className="masthead">
            <div className="title">
              <h1>{visit ? "Visit Mode" : headings[page]}</h1>
              <p className="lede">
                {visit
                  ? "A read-only summary for an appointment. Editing and navigation return when you exit."
                  : ledes[page]}
              </p>
            </div>
            {page === "Home" && (
              <button onClick={() => go("Reports")}>
                <FileText />
                Prepare report
              </button>
            )}
            {visit && (
              <button className="leave" onClick={() => enter(false)}>
                <ArrowLeft />
                Exit Visit Mode
              </button>
            )}
          </div>
          {page === "Home" && (
            <div className="home">
              <div className="board">
                <div className="tiles">
                  {metrics.map((m) => (
                    <button
                      key={m}
                      className="tile"
                      aria-pressed={metric === m}
                      onClick={() => select(m)}
                    >
                      <span className="tileHead">
                        <span className={"symbol " + m}>
                          {m === "steps" ? <Footprints /> : <Moon />}
                        </span>
                        {labels[m]}
                        {metric === m ? (
                          <Check className="state" />
                        ) : (
                          <ChevronRight className="state" />
                        )}
                      </span>
                      <strong className="number">
                        {format(sample(m, scenario)[34], m)}{" "}
                        <small>{m === "steps" ? "steps" : "in recorded sessions"}</small>
                      </strong>
                      <small>Dec 7 · Latest recorded day</small>
                    </button>
                  ))}
                </div>
                <Trend days={active} metric={metric} />
              </div>
              <div className="side">
                <section className="actions">
                  <h2>Quick actions</h2>
                  <Action
                    icon={Plus}
                    label="Add journal entry"
                    note="Fictional cuff readings and notes"
                    onClick={() => go("Journal")}
                  />
                  <Action
                    icon={Watch}
                    label="Try watch mark"
                    note="Queue marks offline, then send them to the phone"
                    onClick={() => go("Watch")}
                  />
                  <Action
                    icon={UsersRound}
                    label={grant ? "Manage access" : "Try family sharing"}
                    note={
                      grant
                        ? "Alex has access until " + new Date(grant.expires).toLocaleTimeString()
                        : "Give Alex temporary, encrypted access"
                    }
                    onClick={() => go("Family")}
                  />
                </section>
                <section className="explore">
                  <h2>Explore the data</h2>
                  <label className="field">
                    Step example
                    <select
                      value={scenario}
                      onChange={(e) => {
                        setScenario(+e.target.value);
                        select("steps");
                      }}
                    >
                      {scenarios.map((s, i) => (
                        <option key={s} value={i}>
                          {s}
                        </option>
                      ))}
                    </select>
                  </label>
                  <p className="scenario">{notes[scenario]}</p>
                  <p className="minor">
                    Each example edits the same 35 days, so the chart, table and medians change
                    together.
                  </p>
                </section>
              </div>
            </div>
          )}
          {page === "History" && (
            <>
              <div className="toolbar">{controls}</div>
              <Trend days={active} metric={metric} defaultRange={35} />
            </>
          )}
          {page === "Journal" && (
            <div className="journal">
              <section className="panel compose">
                <h2>Add a sample entry</h2>
                <p>
                  Choose a fictional reading or note. Entries stay in this tab until you reload.
                </p>
                <div className="samples">
                  {examples.map((text) => (
                    <button className="outline sample" key={text} onClick={() => add(text)}>
                      <Entry text={text} />
                      <Plus className="plus" />
                    </button>
                  ))}
                </div>
                <p role="status">{message}</p>
              </section>
              <section className="panel log">
                <h2>Entries ({journal.length})</h2>
                {!journal.length && (
                  <p className="empty">
                    <NotebookPen />
                    No entries yet. Choose a sample to add one.
                  </p>
                )}
                {list}
                <button onClick={() => go("Reports")}>
                  Review for visit
                  <ArrowUpRight />
                </button>
              </section>
            </div>
          )}
          {page === "Watch" && (
            <section className="panel watchPanel">
              <div className="stage">
                <div className="device">
                  <WatchCase />
                  <div className="face">
                    <strong>{marks ? marks + " pending" : "Ready"}</strong>
                    <button
                      className="press"
                      onClick={() => {
                        queue(marks + 1);
                        deliver(0);
                        say("Queued in this tab.");
                      }}
                    >
                      Mark this moment
                    </button>
                    <span className="note">
                      {marks
                        ? "Saved. Waiting for phone"
                        : delivered
                          ? "Saved on phone"
                          : "No marks waiting"}
                    </span>
                    <span className="queue" aria-hidden="true">
                      {Array.from({ length: Math.min(marks, 8) }, (_, i) => (
                        <span key={i} />
                      ))}
                    </span>
                  </div>
                </div>
              </div>
              <div className="watchCopy">
                <h2>Offline rehearsal</h2>
                <p>
                  This watch simulator runs in your browser. Queue a mark, then simulate the phone
                  receiving it.
                </p>
                <ol className="delivery">
                  <li className={marks || delivered ? "done" : undefined}>
                    <span className="symbol">
                      <Watch />
                    </span>
                    <span>
                      <strong>Saved on watch</strong>
                      Each press stores one mark.
                    </span>
                  </li>
                  <li
                    className={marks ? "now" : delivered ? "done" : undefined}
                    aria-current={marks ? "step" : undefined}
                  >
                    <span className="symbol">
                      <Hourglass />
                    </span>
                    <span>
                      <strong>Waiting for phone</strong>
                      Marks stay queued until the phone confirms them.
                    </span>
                  </li>
                  <li
                    className={!marks && delivered ? "done now" : undefined}
                    aria-current={!marks && delivered ? "step" : undefined}
                  >
                    <span className="symbol">
                      <Smartphone />
                    </span>
                    <span>
                      <strong>Saved on phone</strong>
                      Received marks appear in your journal.
                    </span>
                  </li>
                </ol>
                <div className="row">
                  <button
                    disabled={!marks}
                    onClick={() => {
                      includeNotes(false);
                      update([...Array<string>(marks).fill(mark), ...journal]);
                      deliver(marks);
                      queue(0);
                      say("Demo phone received the marks.");
                    }}
                  >
                    Simulate receipt
                  </button>
                  <button
                    className="outline"
                    disabled={!marks}
                    onClick={() => {
                      queue(marks - 1);
                      say("Last pending mark removed.");
                    }}
                  >
                    Undo mark
                  </button>
                </div>
                <p role="status">{message}</p>
                <button className="outline" onClick={() => go("Journal")}>
                  Open journal
                  <ChevronRight />
                </button>
              </div>
            </section>
          )}
          {page === "Reports" && (
            <div className={visit ? "presenting" : "reports"}>
              {!visit && (
                <section className="panel choose">
                  <h2>Choose what to show</h2>
                  <p>
                    Include one measurement and its 35-day comparison. The summary stays in this
                    tab.
                  </p>
                  {controls}
                  <label className="choice">
                    <input
                      type="checkbox"
                      checked={include}
                      onChange={(e) => includeNotes(e.target.checked)}
                    />
                    Include all {journal.length} sample journal entries for Dec 8
                  </label>
                  <button onClick={() => enter(true)}>
                    Enter Visit Mode
                    <ArrowUpRight />
                  </button>
                </section>
              )}
              <article className="sheet">
                <div className="letterhead" aria-hidden="true">
                  <WindowMark />
                  <span>SafeKin visit summary</span>
                  <span className="seal">{visit ? "Read only" : "Preview"}</span>
                </div>
                <section className="summary">
                  <h2>{labels[metric]} · Nov 3 to Dec 7, 2026</h2>
                  <p>
                    Sam · Fictional example ·{" "}
                    {metric === "steps" ? scenarios[scenario] : "Sleep sessions"}
                  </p>
                  <p className="minor">
                    Prepared Dec 8 · Fixed test data, no device import · Calculation v1. Missing
                    days remain unknown. This summary cannot diagnose a condition or detect
                    emergencies.
                  </p>
                  {include && (
                    <>
                      <h3>Journal · Dec 8 ({journal.length})</h3>
                      {list}
                    </>
                  )}
                </section>
                <Trend key={String(visit)} days={active} metric={metric} />
              </article>
            </div>
          )}
          {page === "Family" && <Sharing grant={grant} setGrant={setGrant} scenario={scenario} />}
          {page === "Settings" && (
            <section className="panel settings">
              <h2>Display</h2>
              <div className="setting">
                <label className="field">
                  Theme
                  <select
                    value={theme}
                    onChange={(e) => change(e.target.value)}
                    aria-describedby={id + "theme"}
                  >
                    {["System", "Light", "Dark"].map((t) => (
                      <option key={t}>{t}</option>
                    ))}
                  </select>
                </label>
                <p className="hint" id={id + "theme"}>
                  System follows this device. Light and Dark override it until you reload.
                </p>
              </div>
              <div className="setting">
                <label className="choice">
                  <input
                    type="checkbox"
                    checked={large}
                    onChange={(e) => larger(e.target.checked)}
                    aria-describedby={id + "large"}
                  />
                  Larger text
                </label>
                <p className="hint" id={id + "large"}>
                  Enlarges text, measurements and controls in this tab.
                </p>
              </div>
              <div className="setting">
                <label className="choice">
                  <input
                    type="checkbox"
                    checked={calm}
                    onChange={(e) => settle(e.target.checked)}
                    aria-describedby={id + "calm"}
                  />
                  Reduce motion
                </label>
                <p className="hint" id={id + "calm"}>
                  Stops chart and simulator animation. Your device setting also applies.
                </p>
              </div>
              <h2>Privacy</h2>
              <ul className="facts">
                <li>
                  <FlaskConical />
                  All examples are synthetic.
                </li>
                <li>
                  <EyeOff />
                  No connection to a real watch, health service or family account.
                </li>
                <li>
                  <Server />
                  {tabOnly
                    ? "The sharing exercise stays inside this tab."
                    : "Only Family sends an encrypted sample to Spring on this computer."}
                </li>
              </ul>
              <button onClick={() => go("Family")}>
                Family access{grant ? " · On" : " · Off"}
              </button>
            </section>
          )}
          <footer>
            SafeKin Lab · US adults 18+ · No diagnosis, monitoring or emergency alerts.
          </footer>
        </main>
      </div>
    </div>
  );
}
