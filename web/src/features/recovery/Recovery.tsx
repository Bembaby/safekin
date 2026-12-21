import { useEffect, useState } from "react";
import {
  CircleAlert,
  CircleCheck,
  LogIn,
  Monitor,
  MonitorSmartphone,
  ShieldOff,
  Smartphone,
  TriangleAlert,
  UserRound,
  UsersRound,
} from "lucide-react";
import { FamilyApi, RequestFailure, serviceReference, signInPath } from "../../core/api/client";
import type { Device, Grant } from "../../core/api/schema";
import { RequestReference } from "../../shared/ui/RequestReference";
import { shortId, timeLabel } from "../../shared/ui/format";
import s from "../../shared/ui/Family.module.css";
import p from "../../shared/ui/Panels.module.css";
import r from "./Recovery.module.css";

type Action = {
  kind: "devices" | "grants" | "account" | "upload-policy";
  id?: string;
  label: string;
  explain: string;
};
const stopPublishing: Action = {
  kind: "upload-policy",
  label: "Stop publishing",
  explain:
    "This removes your published records and ends all outgoing approvals. Incoming access is preserved.",
};
const deleteAccount: Action = {
  kind: "account",
  label: "Delete trial account",
  explain:
    "This disables your SafeKin account in this trial and ends sharing in both directions. Minimal audit references and the separate test sign-in remain until the trial resets.",
};
type Props = { api: FamilyApi; close: () => void; account: string; current?: string };
export function Recovery({ api, close, account, current }: Props) {
  const [state, set] = useState<{ outgoing: Grant[]; devices: Device[] }>();
  const [loading, load] = useState(0);
  const [status, show] = useState<"pending" | "error" | "fresh" | "done" | "failed" | "">("");
  const [action, choose] = useState<Action>();
  const [reference, remember] = useState<string>();
  useEffect(() => {
    const abort = new AbortController();
    Promise.all([api.outgoing(abort.signal), api.devices(abort.signal)])
      .then(([outgoing, devices]) => {
        if (outgoing.some((g) => g.ownerId !== account)) throw new Error("Unknown account");
        if (!abort.signal.aborted) set({ outgoing, devices });
      })
      .catch((e) => {
        if (!abort.signal.aborted) {
          remember(serviceReference(e));
          show(e instanceof RequestFailure && e.status === 401 ? "fresh" : "error");
        }
      });
    return () => abort.abort();
  }, [account, api, loading]);
  async function apply(request: Action) {
    remember(undefined);
    show("pending");
    try {
      if (request.kind === "account" || request.kind === "upload-policy")
        await api.stop(request.kind);
      else if (request.id) await api.disable(request.kind, request.id);
      else throw new Error("Missing selection");
      if (request.kind === "account" || request.kind === "devices") {
        close();
        return;
      }
      choose(undefined);
      show("done");
      load((v) => v + 1);
    } catch (e) {
      remember(serviceReference(e));
      show(e instanceof RequestFailure && e.status === 401 ? "fresh" : "failed");
    }
  }
  const control = (a: Action) => (
    <button
      className={s.danger}
      disabled={status === "pending"}
      onClick={() => {
        show("");
        choose(a);
      }}
    >
      {a.label}
    </button>
  );
  // Placeholder rows only while the first lists load. They never stand in for a result.
  const waiting = !state && status === "";
  const placeholder = (
    <div className={p.placeholder} aria-hidden="true">
      <span className={p.skeleton} />
      <span className={p.skeleton} />
    </div>
  );
  return (
    <div className={`${r.recovery} ${p.surface}`}>
      <p className={p.lead}>
        Manage your own test account {shortId(account)}. Incoming health records are hidden here.
      </p>
      {status === "fresh" && (
        <div className={p.notice} role="alert">
          <LogIn aria-hidden size={20} />
          <span className={p.body}>
            Sign in again for this action and review the request.{" "}
            <a href={signInPath}>Sign in again</a>
          </span>
        </div>
      )}
      {status === "error" && (
        <p className={p.notice} data-tone="error" role="alert">
          <CircleAlert aria-hidden size={20} />
          <span className={p.body}>
            Account controls could not load. <RequestReference value={reference} />
          </span>
          <button
            className={s.linkButton}
            onClick={() => {
              show("");
              load((v) => v + 1);
            }}
          >
            Try again
          </button>
        </p>
      )}
      {status === "done" && (
        <p className={p.notice} data-tone="ok" role="status">
          <CircleCheck aria-hidden size={20} />
          The server confirmed the change.
        </p>
      )}
      {action ? (
        <section className={`${p.panel} ${r.confirm}`}>
          <div className={p.heading}>
            <span className={p.tile} data-tone="alert">
              <TriangleAlert aria-hidden size={24} />
            </span>
            <h2
              tabIndex={-1}
              className={p.title}
              ref={(node) => {
                if (node) node.focus();
              }}
            >
              {action.label}?
            </h2>
          </div>
          <p className={r.explain}>{action.explain}</p>
          <p className={p.small}>
            Copies someone has already seen or saved cannot be recalled. Data on the phone stays
            separate.
          </p>
          {(status === "pending" || status === "failed") && (
            <p role="alert" className={p.notice} data-tone="error">
              <CircleAlert aria-hidden size={20} />
              <span className={p.body}>
                Pending. Your caregiver may still have access.
                <RequestReference value={reference} />
              </span>
            </p>
          )}
          <div className={p.actions}>
            <button
              className={s.danger}
              onClick={() => apply(action)}
              disabled={status === "pending" || status === "fresh"}
            >
              Confirm {action.label.toLowerCase()}
            </button>
            <button
              className={s.secondary}
              disabled={status === "pending"}
              onClick={() => {
                choose(undefined);
                show("");
                load((v) => v + 1);
              }}
            >
              Cancel
            </button>
          </div>
        </section>
      ) : (
        <>
          <div className={p.split}>
            <section className={`${p.panel} ${r.list}`}>
              <div className={p.heading}>
                <span className={p.tile}>
                  <MonitorSmartphone aria-hidden size={24} />
                </span>
                <h2 className={p.title}>Your devices</h2>
              </div>
              <p className={p.small}>
                Disabling a device signs this test account out across browsers. A replacement
                requires a new approval.
              </p>
              {waiting && placeholder}
              {state?.devices.length === 0 && <p>No registered devices.</p>}
              {state && state.devices.length > 0 && (
                <ul className={p.rows}>
                  {state.devices.map((d) => (
                    <li key={d.deviceId} className={r.item}>
                      <span className={p.tile} data-tone="quiet">
                        {d.type === "phone" ? (
                          <Smartphone aria-hidden size={22} />
                        ) : (
                          <Monitor aria-hidden size={22} />
                        )}
                      </span>
                      <div className={r.text}>
                        <h3>
                          {current === d.deviceId
                            ? "This browser"
                            : d.type === "phone"
                              ? "Phone"
                              : "Browser"}{" "}
                          {shortId(d.deviceId)}
                        </h3>
                        <p className={p.meta}>Added {timeLabel(d.registeredAt)}</p>
                      </div>
                      <div className={r.act}>
                        {control({
                          kind: "devices",
                          id: d.deviceId,
                          label: "Disable " + d.type,
                          explain:
                            d.type === "phone"
                              ? "This removes your published summaries, approvals and phone registration."
                              : "This ends access granted to this browser across all shared profiles.",
                        })}
                      </div>
                    </li>
                  ))}
                </ul>
              )}
            </section>
            <section className={`${p.panel} ${r.list}`}>
              <div className={p.heading}>
                <span className={p.tile}>
                  <UsersRound aria-hidden size={24} />
                </span>
                <h2 className={p.title}>What you share</h2>
              </div>
              {waiting && placeholder}
              {state?.outgoing.length === 0 && <p>You have no outgoing grants.</p>}
              {state && state.outgoing.length > 0 && (
                <ul className={p.rows}>
                  {state.outgoing.map((g) => (
                    <li key={g.grantId} className={r.item}>
                      <span className={p.avatar} aria-hidden="true">
                        <UserRound size={22} />
                      </span>
                      <div className={r.text}>
                        <h3>Caregiver {shortId(g.recipientId)}</h3>
                        <p className={p.meta}>Expires {timeLabel(g.expiresAt)}</p>
                      </div>
                      <div className={r.act}>
                        {control({
                          kind: "grants",
                          id: g.grantId,
                          label: "Revoke access",
                          explain:
                            "This ends sharing with caregiver " + shortId(g.recipientId) + " only.",
                        })}
                      </div>
                    </li>
                  ))}
                </ul>
              )}
            </section>
          </div>
          <section className={`${p.panel} ${r.danger}`}>
            <div className={p.heading}>
              <span className={p.tile} data-tone="alert">
                <ShieldOff aria-hidden size={24} />
              </span>
              <h2 className={p.title}>Recovery options</h2>
            </div>
            <p className={p.small}>These controls are independent of your phone.</p>
            <ul className={p.rows}>
              {[stopPublishing, deleteAccount].map((option) => (
                <li key={option.kind} className={r.option}>
                  <p className={r.effect}>{option.explain}</p>
                  {control(option)}
                </li>
              ))}
            </ul>
          </section>
        </>
      )}
    </div>
  );
}
