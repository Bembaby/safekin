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
    <div className={p.split}>
      <section className={p.panel}>
        <h2>What you can see</h2>
        {requests.length === 0 && <p>No active or pending requests.</p>}
        {requests.length > 0 && (
          <ul className={p.rows}>
            {requests.map(({ grant: g, paired }) => {
              const readable = paired && g.state === "active";
              return (
                <li key={g.grantId} className={a.request}>
                  <div>
                    <h3>{profile(g.ownerId)}</h3>
                    <p className={p.status} data-tone={readable ? "ok" : undefined}>
                      {readable
                        ? "Paired · Read only"
                        : g.state === "pending"
                          ? "Waiting for approval"
                          : "Unavailable on this browser"}
                    </p>
                  </div>
                  <dl className={p.terms}>
                    {g.scopes.map((v) => (
                      <div key={v.metric}>
                        <dt>{metricName(v.metric)}</dt>
                        <dd>
                          {reportDay(v.from)} to {reportDay(v.to)}
                        </dd>
                      </div>
                    ))}
                  </dl>
                  <p className={a.expiry}>
                    Expires {timeLabel(g.expiresAt)}. Older days leave the view as the wearer’s
                    retention window advances.
                  </p>
                </li>
              );
            })}
          </ul>
        )}
      </section>
      <section className={p.panel}>
        <h2>Device security</h2>
        <ul className={a.facts}>
          <li>
            Test account {shortId(account)}. The sender approves a particular browser and a
            particular set of dates.
          </li>
          <li>
            Only daily summaries are available here. Detailed readings, notes, check-ins, and visit
            exports stay on the phone.
          </li>
          <li>
            Switching profiles or clearing browser storage requires a new pairing. Use Account to
            disable a lost device or end your own outgoing access.
          </li>
        </ul>
      </section>
    </div>
  );
}
