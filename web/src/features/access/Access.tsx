import {
  Clock3,
  EyeOff,
  Footprints,
  KeyRound,
  MonitorSmartphone,
  Moon,
  ShieldAlert,
  ShieldCheck,
  Timer,
  UserRound,
  UserRoundCheck,
} from "lucide-react";
import type { Grant } from "../../core/api/schema";
import { metricName, profile, reportDay, shortId, timeLabel } from "../../shared/ui/format";
import p from "../../shared/ui/Panels.module.css";
import a from "./Access.module.css";

export function Access({
  requests,
  account,
}: {
  requests: { grant: Grant; paired: boolean }[];
  account: string;
}) {
  return (
    <div className={`${p.split} ${p.surface}`}>
      <section className={`${p.panel} ${a.access}`}>
        <div className={p.heading}>
          <span className={p.tile}>
            <ShieldCheck size={24} aria-hidden />
          </span>
          <h2 className={p.title}>What you can see</h2>
        </div>
        {requests.length === 0 && <p className={p.small}>No active or pending requests.</p>}
        {requests.length > 0 && (
          <ul className={p.rows}>
            {requests.map(({ grant: g, paired }) => {
              const readable = paired && g.state === "active";
              const pending = g.state === "pending";
              return (
                <li key={g.grantId} className={a.request}>
                  <div className={a.who}>
                    <span className={p.avatar} aria-hidden="true">
                      <UserRound size={22} />
                    </span>
                    <div className={a.name}>
                      <h3>{profile(g.ownerId)}</h3>
                      <p
                        className={p.badge}
                        data-tone={readable ? "main" : pending ? undefined : "wait"}
                      >
                        {readable ? (
                          <ShieldCheck aria-hidden size={16} />
                        ) : pending ? (
                          <Clock3 aria-hidden size={16} />
                        ) : (
                          <ShieldAlert aria-hidden size={16} />
                        )}
                        {readable
                          ? "Paired · Read only"
                          : pending
                            ? "Waiting for approval"
                            : "Unavailable on this browser"}
                      </p>
                    </div>
                  </div>
                  <dl className={a.scopes}>
                    {g.scopes.map((v) => (
                      <div key={v.metric}>
                        <dt>
                          {v.metric === "steps" ? (
                            <Footprints aria-hidden size={18} />
                          ) : (
                            <Moon aria-hidden size={18} />
                          )}
                          {metricName(v.metric)}
                        </dt>
                        <dd>
                          {reportDay(v.from)} to {reportDay(v.to)}
                        </dd>
                      </div>
                    ))}
                  </dl>
                  <p className={a.expiry}>
                    <Timer aria-hidden size={17} />
                    <span>
                      Expires {timeLabel(g.expiresAt)}. Older days leave the view as the wearer’s
                      retention window advances.
                    </span>
                  </p>
                </li>
              );
            })}
          </ul>
        )}
      </section>
      <section className={`${p.panel} ${p.quiet}`}>
        <div className={p.heading}>
          <span className={p.tile}>
            <MonitorSmartphone size={24} aria-hidden />
          </span>
          <h2 className={p.title}>Device security</h2>
        </div>
        <ul className={a.facts}>
          <li>
            <UserRoundCheck aria-hidden size={20} />
            <p>
              Test account {shortId(account)}. The sender approves a particular browser and a
              particular set of dates.
            </p>
          </li>
          <li>
            <EyeOff aria-hidden size={20} />
            <p>
              Only daily summaries are available here. Detailed readings, notes, check-ins, and
              visit exports stay on the phone.
            </p>
          </li>
          <li>
            <KeyRound aria-hidden size={20} />
            <p>
              Switching profiles or clearing browser storage requires a new pairing. Use Account to
              disable a lost device or end your own outgoing access.
            </p>
          </li>
        </ul>
      </section>
    </div>
  );
}
