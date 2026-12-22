import type { Grant } from "../../core/api/schema";
import { metricName, profile, timeLabel } from "../../shared/ui/format";
import s from "../../shared/ui/Family.module.css";
import p from "../../shared/ui/Panels.module.css";
import m from "./People.module.css";

export type Member = { grant: Grant; local: boolean; paired: boolean; hash?: string };

/** How one connection stands on this browser, in words. */
function standing({ grant, local, paired }: Member) {
  if (!local) return "Needs a new pairing";
  if (!paired) return "Compare keys";
  return grant.state === "active" ? "Approved on this browser" : "Waiting for approval";
}

export function People({
  members,
  select,
}: {
  members: Member[];
  select: (member: Member) => void;
}) {
  return (
    <section className={p.panel}>
      <div className={p.headRow}>
        <h2>Shared with this account</h2>
        {members.length > 0 && (
          <p className={p.meta}>
            {members.length === 1 ? "1 connection" : members.length + " connections"}
          </p>
        )}
      </div>
      {!members.length ? (
        <div className={m.empty}>
          <p>No family members have shared records with this account yet.</p>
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
            return (
              <li key={g.grantId} className={m.member}>
                <div className={m.about}>
                  <h3>{profile(g.ownerId)}</h3>
                  <p className={p.status} data-tone={ready ? "ok" : undefined}>
                    {standing(member)}
                  </p>
                  <p>{g.scopes.map(({ metric }) => metricName(metric)).join(", ")}</p>
                  <p className={p.meta}>Expires {timeLabel(g.expiresAt)}</p>
                </div>
                <div className={m.next}>
                  {local ? (
                    <button className={s.secondary} onClick={() => select(member)}>
                      {ready ? "View summaries" : "Review pairing"}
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
