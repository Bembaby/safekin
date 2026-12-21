import { useEffect, useRef, useState, type FormEvent } from "react";
import { QRCodeSVG } from "qrcode.react";
import { ArrowRight, BadgeCheck, Check, CircleAlert, KeyRound } from "lucide-react";
import { serviceReference } from "../../core/api/client";
import { RequestReference } from "../../shared/ui/RequestReference";
import type { Grant } from "../../core/api/schema";
import { group, metricName, profile, reportDay, shortId, timeLabel } from "../../shared/ui/format";
import s from "../../shared/ui/Family.module.css";
import p from "../../shared/ui/Panels.module.css";
import v from "./Pairing.module.css";

export function Invitation({
  redeem,
}: {
  redeem: (code: string, signal: AbortSignal) => Promise<void>;
}) {
  const [working, setWorking] = useState(false);
  const [error, fail] = useState(false);
  const [reference, remember] = useState<string>();
  const job = useRef<AbortController | null>(null);
  useEffect(() => () => job.current?.abort(), []);
  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    if (working) return;
    remember(undefined);
    const code = String(new FormData(form).get("invitation")).trim();
    if (!/^[A-Za-z0-9_-]{43}$/.test(code)) {
      fail(true);
      return;
    }
    setWorking(true);
    fail(false);
    const controller = new AbortController();
    job.current = controller;
    form.reset();
    try {
      await redeem(code, controller.signal);
    } catch (error) {
      if (!controller.signal.aborted) {
        remember(serviceReference(error));
        fail(true);
      }
    } finally {
      if (!controller.signal.aborted) setWorking(false);
    }
  }
  return (
    <section className={`${p.panel} ${v.invite}`}>
      <div className={p.heading}>
        <span className={p.tile}>
          <KeyRound size={24} aria-hidden />
        </span>
        <h2 className={p.title}>Join with an invitation</h2>
      </div>
      <p className={p.small}>
        Ask the wearer for a new code from the test sender. It works once and expires after 15
        minutes.
      </p>
      <form className={v.form} onSubmit={submit}>
        <div className={v.entry}>
          <label className={v.field}>
            <span>Invitation code</span>
            <input
              name="invitation"
              type="password"
              aria-describedby="invitation-help"
              required
              autoComplete="off"
              autoCapitalize="off"
              spellCheck={false}
              maxLength={60}
            />
          </label>
          <p id="invitation-help" className={p.meta}>
            Paste the full 43-character code. Only use a code from someone you know.
          </p>
        </div>
        {error && (
          <p role="alert" className={p.notice} data-tone="error">
            <CircleAlert aria-hidden size={20} />
            <span className={p.body}>
              Unable to use this code. Check the account and pending requests before trying again.
              If needed, sign in again for a fresh verification.
              <RequestReference value={reference} />
            </span>
          </p>
        )}
        <button className={s.primary} disabled={working}>
          {working ? "Checking invitation…" : "Review invitation"}
          <ArrowRight size={18} aria-hidden />
        </button>
      </form>
    </section>
  );
}

const stages = ["Compare codes", "Wearer approves", "Open summaries"];
const printed = "safekin:trial:v1:";
/** The code inside text a person typed, pasted or scanned from the sender. */
const typed = (text: string) => {
  const code = text.replace(/\s/g, "");
  return code.startsWith(printed) ? code.slice(printed.length) : code;
};

type ReviewProps = {
  request: Grant;
  hash: string;
  paired: boolean;
  confirm: (senderCode: string) => void;
  refresh: () => void;
  back: () => void;
  open: () => void;
};
export function Compare({ request: g, hash, paired, confirm, refresh, back, open }: ReviewProps) {
  const active = g.state === "active";
  const stage = !paired ? 0 : active ? 2 : 1;
  const [entered, enter] = useState("");
  const [incomplete, flag] = useState(false);
  function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const code = typed(entered);
    flag(code.length !== 43);
    // The browser pairs only when the sender's code equals the one it computed itself.
    if (code.length === 43) confirm(code);
  }
  return (
    <section className={`${p.panel} ${v.compare} ${p.surface}`}>
      <ol className={v.progress} aria-label="Pairing steps">
        {stages.map((name, i) => (
          <li
            key={name}
            data-state={i < stage ? "done" : i === stage ? "current" : undefined}
            aria-current={i === stage ? "step" : undefined}
          >
            <span className={v.stage}>
              {i < stage ? (
                <Check aria-hidden size={16} className={v.done} />
              ) : (
                <span className={v.number}>{i + 1}</span>
              )}
              {name}
              {i < stage && <span className={p.srOnly}>, done</span>}
            </span>
          </li>
        ))}
      </ol>
      <div className={v.intro}>
        <h2 className={v.title}>
          {!paired
            ? "Compare both screens"
            : active
              ? "This browser is paired"
              : "Waiting for wearer approval"}
        </h2>
        <p className={p.lead}>
          {!paired
            ? "In the sender, check for a request. Enter the sender's full code here, enter this code in the sender, and compare the details in person. If anything differs, stop here."
            : active
              ? "Open the summaries the wearer shared with this browser."
              : "Ask the wearer to enter this code and approve the dates on the sender. No records are available yet."}
        </p>
      </div>
      <div className={v.pair}>
        <div className={v.match}>
          <div className={v.qr}>
            <QRCodeSVG
              value={printed + hash}
              size={146}
              level="M"
              marginSize={4}
              aria-hidden="true"
            />
          </div>
          <div className={v.code}>
            <p className={v.caption}>This browser's pairing code</p>
            <code className={v.digits}>
              {group(hash)
                .split(" ")
                .map((part, i) => (
                  <span key={i}>{part} </span>
                ))}
            </code>
          </div>
        </div>
        <dl className={v.details}>
          <div>
            <dt>Wearer</dt>
            <dd>{profile(g.ownerId)}</dd>
          </div>
          <div>
            <dt>Caregiver</dt>
            <dd>
              {shortId(g.recipientId)} ·{" "}
              {import.meta.env.VITE_SAFEKIN_WEB_ORIGIN ? "Hosted trial" : "Local trial"}
            </dd>
          </div>
          {g.scopes.map((scope) => (
            <div key={scope.metric}>
              <dt>{metricName(scope.metric)}</dt>
              <dd>
                {reportDay(scope.from)} to {reportDay(scope.to)}
              </dd>
            </div>
          ))}
          <div>
            <dt>Access expires</dt>
            <dd>{timeLabel(g.expiresAt)}</dd>
          </div>
        </dl>
      </div>
      {!paired && (
        <form id="sender-code" className={v.form} onSubmit={submit}>
          <div className={v.entry}>
            <label className={v.field}>
              <span>Code on the sender</span>
              <input
                name="sender"
                value={entered}
                onChange={(e) => enter(e.target.value)}
                aria-describedby="sender-help"
                aria-invalid={incomplete || undefined}
                required
                autoComplete="off"
                autoCapitalize="off"
                spellCheck={false}
                maxLength={120}
              />
            </label>
            <p id="sender-help" className={p.meta}>
              Type or paste all 43 characters shown on the sender. Capital and small letters differ.
              This browser pairs only when that code equals its own.
            </p>
          </div>
          {incomplete && (
            <p role="alert" className={p.notice} data-tone="error">
              <CircleAlert aria-hidden size={20} />
              <span className={p.body}>
                That is not a full code. Enter all 43 characters from the sender.
              </span>
            </p>
          )}
        </form>
      )}
      <div className={p.actions}>
        {!paired ? (
          <button className={s.primary} form="sender-code">
            <BadgeCheck aria-hidden size={18} />
            Confirm pairing
          </button>
        ) : active ? (
          <button className={s.primary} onClick={open}>
            Open overview
            <ArrowRight aria-hidden size={18} />
          </button>
        ) : (
          <button className={s.secondary} onClick={refresh}>
            Check approval
          </button>
        )}
        <button className={s.linkButton} onClick={back}>
          {paired ? "Back to family" : "Cancel comparison"}
        </button>
      </div>
    </section>
  );
}
