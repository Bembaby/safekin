import {
  ArrowRight,
  Clock3,
  Footprints,
  KeyRound,
  MonitorCheck,
  Moon,
  ShieldAlert,
  Timer,
  UserRound,
  UsersRound,
} from "lucide-react";
import type { Grant } from "../../core/api/schema";
import { metricName, profile, timeLabel } from "../../shared/ui/format";
import s from "../../shared/ui/Family.module.css";
import p from "../../shared/ui/Panels.module.css";
import m from "./People.module.css";

export type Member = { grant: Grant; local: boolean; paired: boolean; hash?: string };

/** The status of one connection on this browser, with a shape and tone that never stand alone. */
function standing({ grant, local, paired }: Member) {
  const active = grant.state === "active";
  if (!local) return { text: "Needs a new pairing", tone: "wait", Icon: ShieldAlert } as const;
  if (!paired) return { text: "Compare keys", tone: "info", Icon: KeyRound } as const;
  if (active)
    return { text: "Approved on this browser", tone: "main", Icon: MonitorCheck } as const;
  return { text: "Waiting for approval", tone: undefined, Icon: Clock3 } as const;
}

export function People({
  members,
  select,
}: {
  members: Member[];
  select: (member: Member) => void;
}) {
  return (
    <section className={`${p.panel} ${m.people}`}>
      <div className={p.headRow}>
        <div className={p.heading}>
          <span className={p.tile}>
            <UsersRound size={24} aria-hidden />
          </span>
          <h2 className={p.title}>Shared with this account</h2>
        </div>
        {members.length > 0 && (
          <p className={p.meta}>
            {members.length === 1 ? "1 connection" : members.length + " connections"}
          </p>
        )}
      </div>
      {!members.length ? (
        <div className={m.empty}>
          <p className={m.emptyText}>
            No family members have shared records with this account yet.
          </p>
          <ol className={s.steps}>
            <li>Use a test invitation on this browser.</li>
            <li>Check the pairing code together.</li>
            <li>Wait for approval on the sender.</li>
          </ol>
        </div>
      ) : (
        <ul className={p.rows}>
          {members.map((member) => {
            const { grant: g, local, paired } = member;
            const ready = paired && g.state === "active";
            const { text, tone, Icon } = standing(member);
            return (
              <li key={g.grantId} className={m.member}>
                <span className={p.avatar} aria-hidden="true">
                  <UserRound size={22} />
                </span>
                <div className={m.about}>
                  <h3>{profile(g.ownerId)}</h3>
                  <p className={p.badge} data-tone={tone}>
                    <Icon aria-hidden size={16} />
                    {text}
                  </p>
                  <ul className={m.scopes}>
                    {g.scopes.map(({ metric }) => (
                      <li key={metric}>
                        {metric === "steps" ? (
                          <Footprints aria-hidden size={17} />
                        ) : (
                          <Moon aria-hidden size={17} />
                        )}
                        {metricName(metric)}
                      </li>
                    ))}
                  </ul>
                  <p className={m.expiry}>
                    <Timer aria-hidden size={16} />
                    Expires {timeLabel(g.expiresAt)}
                  </p>
                </div>
                <div className={m.next}>
                  {local ? (
                    <button className={s.secondary} onClick={() => select(member)}>
                      {ready ? "View summaries" : "Review pairing"}
                      <ArrowRight size={18} aria-hidden />
                    </button>
                  ) : (
                    <p className={p.small}>
                      Use the original paired browser or ask the wearer to revoke this invitation
                      and pair again.
                    </p>
                  )}
                </div>
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}
