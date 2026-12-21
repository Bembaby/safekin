import { useEffect, useId, useState } from "react";
import {
  ArrowLeft,
  Eye,
  KeyRound,
  LockKeyhole,
  MonitorSmartphone,
  Server,
  UsersRound,
} from "lucide-react";
import { type Grant, publish, read, withdraw, tabOnly } from "./api";
import { type Days, type Metric, format, labels, sample } from "./health";
import { Strip } from "./Art";
import { Trend } from "./Trend";

const series = {
  steps: "Daily step totals, Nov 3 to Dec 7",
  sleep: "Sleep sessions by end date, Nov 3 to Dec 7",
};

export function Sharing({
  grant,
  setGrant,
  scenario,
}: {
  grant?: Grant;
  setGrant: (g?: Grant) => void;
  scenario: number;
}) {
  const [metric, select] = useState<Metric>("steps");
  const [pending, busy] = useState(false);
  const [message, say] = useState("");
  const [view, open] = useState(false);
  const id = useId();
  async function change() {
    busy(true);
    say("");
    try {
      if (grant) {
        await withdraw(grant);
        setGrant(undefined);
        say(
          tabOnly
            ? "Access withdrawn. The encrypted example was removed from this tab."
            : "Access withdrawn. Spring confirmed removal of the encrypted example.",
        );
      } else {
        setGrant(await publish(metric, sample(metric, scenario)));
        say("Access granted to Alex in this tab.");
      }
    } catch {
      say(
        tabOnly
          ? "Unable to change the example. Reload to reset this tab."
          : grant
            ? "Pending. Your caregiver may still have access. Retry when connected."
            : "Unable to confirm sharing. Check the local server and try again.",
      );
    } finally {
      busy(false);
    }
  }
  if (view && grant) return <Reader grant={grant} close={() => open(false)} />;
  return (
    <div className="share">
      <section className="panel consent">
        <h2>
          <UsersRound /> Share with Alex
        </h2>
        <p>
          Try both sides of a family invitation in this tab. Alex is a fictional caregiver. No
          invitations are sent.
        </p>
        <div className={"parties" + (grant ? " linked" : "")} aria-hidden="true">
          <span className="person">
            <span className="avatar">S</span>
            Sam
          </span>
          <span className="link">
            <LockKeyhole />
          </span>
          <span className="person">
            <span className="avatar alex">A</span>
            Alex
          </span>
        </div>
        {grant ? (
          <>
            <div className="pass">
              <div className="notice">
                <LockKeyhole />
                <span>
                  Alex can view {labels[grant.metric].toLowerCase()} for Nov 3 to Dec 7, 2026 until{" "}
                  {new Date(grant.expires).toLocaleTimeString()} on this computer.
                </span>
              </div>
              <Remaining grant={grant} />
            </div>
            <div className="row">
              <button disabled={pending} onClick={() => open(true)}>
                Open caregiver view
              </button>
              <button className="danger" disabled={pending} onClick={change}>
                Withdraw access
              </button>
            </div>
          </>
        ) : (
          <>
            <fieldset className="series">
              <legend>Choose one synthetic series</legend>
              {(["steps", "sleep"] as const).map((m) => (
                <label className="option" key={m}>
                  <input
                    type="radio"
                    name="consent"
                    checked={metric === m}
                    onChange={() => select(m)}
                    aria-labelledby={id + m}
                    aria-describedby={id + m + "-scope"}
                  />
                  <span className="optionText">
                    <span className="optionName" id={id + m}>
                      {labels[m]}
                    </span>
                    <span className="optionScope" id={id + m + "-scope"}>
                      {series[m]}
                    </span>
                  </span>
                  <Strip days={sample(m, scenario)} />
                </label>
              ))}
            </fieldset>
            <p>
              {tabOnly
                ? "Try sharing 35 days of fictional records inside this tab. Nothing is uploaded."
                : "Send 35 days from Nov 3 to Dec 7, 2026 to Spring Boot on this computer."}{" "}
              Access lasts up to 15 minutes. Journal entries stay out. Withdrawal stops new reads.
              It cannot undo anything already seen.
            </p>
            <button disabled={pending} onClick={change}>
              <KeyRound />
              Grant {metric} access
            </button>
          </>
        )}
        <p role="status" className="status">
          {pending
            ? tabOnly
              ? "Updating this example…"
              : "Contacting the local server…"
            : message}
        </p>
      </section>
      <section className="panel route">
        <h2>How this exercise works</h2>
        <ol>
          <li>
            <span className="symbol">
              <MonitorSmartphone />
            </span>
            <span>
              <strong>This browser</strong>
              Encrypts a snapshot and keeps the key in memory.
            </span>
          </li>
          <li>
            <span className="symbol">
              <Server />
            </span>
            <span>
              <strong>{tabOnly ? "Temporary access" : "Spring on this computer"}</strong>
              {tabOnly
                ? "The encrypted example stays in memory until you withdraw access or reload."
                : "Can see the metric, time, identifiers and encrypted size."}
            </span>
          </li>
          <li>
            <span className="symbol">
              <Eye />
            </span>
            <span>
              <strong>Alex, in this tab</strong>
              Reads the same snapshot with the key held here. Read only.
            </span>
          </li>
        </ol>
        <p className="minor">
          Reloading loses the key and controls.{" "}
          {!tabOnly && "Restarting the server resets the database."} This exercise skips real
          pairing and sign-in.
        </p>
      </section>
    </div>
  );
}

/** A quiet bar for the remaining access window. The printed time stays authoritative. */
function Remaining({ grant }: { grant: Grant }) {
  const [timing] = useState(() => {
    const total = Math.max(1, grant.expires - grant.published.getTime());
    const left = Math.min(total, Math.max(0, grant.expires - Date.now()));
    return { duration: left + "ms", scale: left / total };
  });
  return (
    <div className="remaining" aria-hidden="true">
      <span style={{ animationDuration: timing.duration, transform: `scaleX(${timing.scale})` }} />
    </div>
  );
}

function Reader({ grant, close }: { grant: Grant; close: () => void }) {
  const [result, setResult] = useState<{ days: Days; checked: Date }>();
  const [error, fail] = useState(false);
  useEffect(() => {
    let version = 0;
    function clear() {
      version++;
      setResult(undefined);
    }
    async function refresh() {
      const request = ++version;
      if (document.hidden || Date.now() >= grant.expires) {
        clear();
        fail(true);
        return;
      }
      try {
        const days = await read(grant);
        if (request !== version) return;
        if (Date.now() >= grant.expires || document.hidden) throw Error();
        setResult({ days, checked: new Date() });
        fail(false);
      } catch {
        if (request === version) {
          clear();
          fail(true);
        }
      }
    }
    const denied = () => {
      clear();
      fail(true);
    };
    const visibility = () => (document.hidden ? clear() : void refresh());
    visibility();
    const expiry = setTimeout(denied, Math.max(0, grant.expires - Date.now()));
    const timer = setInterval(refresh, 15000);
    document.addEventListener("visibilitychange", visibility);
    window.addEventListener("offline", denied);
    window.addEventListener("pagehide", denied);
    return () => {
      version++;
      clearTimeout(expiry);
      clearInterval(timer);
      document.removeEventListener("visibilitychange", visibility);
      window.removeEventListener("offline", denied);
      window.removeEventListener("pagehide", denied);
    };
  }, [grant]);
  return (
    <div className="reader">
      <button className="outline" autoFocus onClick={close}>
        <ArrowLeft />
        Back to owner controls
      </button>
      <div className="viewer">
        <div className="viewerBar">
          <span className="avatar alex" aria-hidden="true">
            A
          </span>
          <span>
            <strong>Alex</strong> Read-only view in this tab
          </span>
          <LockKeyhole />
        </div>
        {!result ? (
          <p role="status" className="viewerState">
            {error ? "Unable to verify access. Protected view cleared." : "Checking access…"}
          </p>
        ) : (
          <>
            <section className="panel glance">
              <h2>Sam · Caregiver view</h2>
              <p>Read only as Alex. {labels[grant.metric]} on Dec 7, 2026</p>
              <strong className="number">
                {format(result.days[34], grant.metric)}{" "}
                {grant.metric === "steps" ? <small>steps</small> : ""}
              </strong>
              <dl className="times">
                <div>
                  <dt>Latest covered day</dt>
                  <dd>Dec 7, 2026</dd>
                </div>
                <div>
                  <dt>Last change received</dt>
                  <dd>{grant.published.toLocaleTimeString()}</dd>
                </div>
                <div>
                  <dt>Browser last checked</dt>
                  <dd>{result.checked.toLocaleTimeString()}</dd>
                </div>
              </dl>
            </section>
            <Trend metric={grant.metric} days={result.days} />
          </>
        )}
      </div>
    </div>
  );
}
