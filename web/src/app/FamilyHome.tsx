import { useCallback, useEffect, useRef, useState } from "react";
import { Routes, Route, Navigate, useNavigate, useLocation } from "react-router";
import { CircleAlert, KeyRound, UsersRound } from "lucide-react";
import { Access } from "../features/access/Access";
import { Unlock } from "../features/authentication/Unlock";
import type { ClosedView } from "../core/session/view";
import { Closed, Overview } from "../features/dashboard/Overview";
import { Filters } from "../features/history/Filters";
import { Compare, Invitation } from "../features/pairing/Pairing";
import { People, type Member } from "../features/people/People";
import { Recovery } from "../features/recovery/Recovery";
import type { Grant, PublicDevice } from "../core/api/schema";
import { RequestFailure, serviceReference } from "../core/api/client";
import { RequestReference } from "../shared/ui/RequestReference";
import { Vault } from "../core/security/keys";
import { Shell } from "./Shell";
import { useSession } from "./session";
import s from "../shared/ui/Family.module.css";
import p from "../shared/ui/Panels.module.css";

function Workspace({ keys, device }: { keys: Vault; device: PublicDevice }) {
  const { api, user, recheck, end } = useSession();
  const [members, set] = useState<Member[]>();
  const [problem, notify] = useState("");
  const [reference, remember] = useState<string>();
  const [selection, select] = useState<string>();
  const [closed, markClosed] = useState<ClosedView>();
  const [pairId, review] = useState<string>();
  const nav = useNavigate();
  const location = useLocation();
  const current = members?.find((m) => m.grant.grantId === selection);
  const candidate = members?.find((m) => m.grant.grantId === pairId);
  const job = useRef<AbortController | null>(null);
  const closeView = useCallback(
    (result: ClosedView) => {
      job.current?.abort();
      select(undefined);
      review(undefined);
      set(undefined);
      notify("");
      remember(undefined);
      markClosed(result);
      if (result.reason === "session") recheck();
    },
    [recheck],
  );
  useEffect(() => {
    if (location.pathname === "/overview" || location.pathname === "/history") return;
    select(undefined);
    markClosed(undefined);
    if (location.pathname !== "/family") review(undefined);
  }, [location.pathname]);
  const describe = useCallback(
    async (g: Grant): Promise<Member> => {
      if (g.recipientId !== user.accountId) throw Error();
      if (g.deviceId !== device.deviceId) return { grant: g, local: false, paired: false };
      try {
        const local = await keys.pair(g);
        return { grant: g, local: true, ...local };
      } catch {
        return { grant: g, local: false, paired: false };
      }
    },
    [keys, user, device],
  );
  const reload = useCallback(async () => {
    job.current?.abort();
    const abort = new AbortController();
    job.current = abort;
    try {
      const list = await api.grants(abort.signal);
      const resolved = await Promise.all(list.map(describe));
      if (!abort.signal.aborted) {
        set(resolved);
        remember(undefined);
        notify("");
      }
    } catch (error) {
      if (abort.signal.aborted) return;
      if (error instanceof RequestFailure && error.status === 401) {
        recheck();
        return;
      }
      remember(serviceReference(error));
      notify("Unable to check family access. Try again when connected.");
    }
  }, [api, describe, recheck]);
  useEffect(() => {
    if (location.pathname === "/family" || location.pathname === "/access") void reload();
    return () => job.current?.abort();
  }, [reload, location.pathname]);
  useEffect(() => {
    if (
      location.pathname !== "/family" ||
      candidate?.grant.state !== "pending" ||
      !candidate.paired
    )
      return;
    const timer = setTimeout(() => void reload(), 5000);
    return () => clearTimeout(timer);
  }, [candidate, location.pathname, reload]);

  async function redeem(code: string, signal: AbortSignal) {
    const pending = await api.redeem(code, device, keys, signal);
    const member = await describe(pending);
    if (!member.local || signal.aborted) throw Error();
    job.current?.abort();
    set((old) => [member, ...(old ?? []).filter((m) => m.grant.grantId !== pending.grantId)]);
    review(pending.grantId);
    remember(undefined);
    notify("");
  }
  function choose(m: Member) {
    if (m.paired && m.grant.state === "active") {
      markClosed(undefined);
      review(undefined);
      select(m.grant.grantId);
      nav("/overview");
    } else {
      review(m.grant.grantId);
    }
  }
  /** The code comes from the sender's screen. The vault refuses one that differs from its own. */
  async function confirm(m: Member, senderCode: string) {
    try {
      await keys.pair(m.grant, senderCode);
      await reload();
    } catch {
      remember(undefined);
      notify(
        "The code entered does not equal this browser's code, or the pairing could not be saved. Check every character. If the two screens differ, stop and cancel.",
      );
    }
  }
  function board(history = false) {
    if (closed) return <Closed {...closed} leave={() => nav("/family")} />;
    if (!current?.paired || current.grant.state !== "active")
      return (
        <section className={`${p.panel} ${p.empty}`}>
          <span className={p.tile} data-tone="quiet">
            <UsersRound aria-hidden size={26} />
          </span>
          <h2 className={p.title}>Choose one family member</h2>
          <p>Choose an approved connection to see daily summaries.</p>
          <div className={p.actions}>
            <button className={s.primary} onClick={() => nav("/family")}>
              Go to family
            </button>
          </div>
        </section>
      );
    return (
      <Filters
        key={current.grant.grantId + String(history)}
        grant={current.grant}
        history={history}
        giveView={(view, key) => (
          <Overview
            key={key}
            view={view}
            api={api}
            keys={keys}
            history={history}
            close={closeView}
          />
        )}
      />
    );
  }
  return (
    <>
      {problem && (
        <div className={p.notice} data-tone="error" role="alert">
          <CircleAlert aria-hidden size={20} />
          <span className={p.body}>
            {problem} <RequestReference value={reference} />
          </span>
          <button className={s.linkButton} onClick={() => void reload()}>
            Retry
          </button>
        </div>
      )}
      <Routes>
        <Route
          path="/family"
          element={
            candidate?.local && candidate.hash ? (
              <Compare
                request={candidate.grant}
                hash={candidate.hash}
                paired={candidate.paired}
                confirm={(code) => void confirm(candidate, code)}
                refresh={() => void reload()}
                open={() => choose(candidate)}
                back={() => review(undefined)}
              />
            ) : (
              <div className={`${p.split} ${p.surface}`}>
                {members ? (
                  <People members={members} select={choose} />
                ) : (
                  <section className={p.panel}>
                    <p role="status" className={p.loading}>
                      <UsersRound aria-hidden size={20} />
                      Checking connections…
                    </p>
                    <div className={p.placeholder} aria-hidden="true">
                      <span className={p.skeleton} />
                      <span className={p.skeleton} />
                    </div>
                  </section>
                )}
                <Invitation redeem={redeem} />
              </div>
            )
          }
        />
        <Route
          path="/access"
          element={<Access account={user.accountId} requests={members ?? []} />}
        />
        <Route
          path="/account"
          element={
            <Recovery
              api={api}
              current={device.deviceId}
              account={user.accountId}
              close={() => end(true)}
            />
          }
        />
        <Route path="/overview" element={board()} />
        <Route path="/history" element={board(true)} />
        <Route path="*" element={<Navigate to="/family" replace />} />
      </Routes>
    </>
  );
}

export function FamilyHome() {
  const { user, api, end, recheck } = useSession();
  const nav = useNavigate();
  const [local, setLocal] = useState<{ keys: Vault; known: boolean }>();
  const [device, setDevice] = useState<PublicDevice>();
  const [unavailable, fail] = useState(false);
  useEffect(() => {
    const keys = new Vault();
    let live = true;
    void keys
      .known(user.accountId)
      .then((known) => {
        if (live) setLocal({ keys, known });
      })
      .catch(() => {
        if (live) fail(true);
      });
    return () => {
      live = false;
      keys.close();
    };
  }, [user.accountId]);
  return (
    <Shell locked={!device} lock={recheck}>
      {device && local ? (
        <Workspace keys={local.keys} device={device} />
      ) : (
        <Routes>
          <Route
            path="/account"
            element={<Recovery api={api} account={user.accountId} close={() => end(true)} />}
          />
          <Route
            path="/family"
            element={
              unavailable ? (
                <p role="alert" className={p.notice} data-tone="error">
                  <CircleAlert aria-hidden size={20} />
                  <span className={p.body}>
                    This browser cannot protect pairing keys. Use a browser with local storage
                    available.
                  </span>
                </p>
              ) : local ? (
                <Unlock
                  known={local.known}
                  unlock={async (phrase) =>
                    setDevice(await local.keys.unlock(user.accountId, phrase, !local.known))
                  }
                  recover={() => nav("/account")}
                />
              ) : (
                <p role="status" className={p.loading}>
                  <KeyRound aria-hidden size={20} />
                  Checking local keys…
                </p>
              )
            }
          />
          <Route path="*" element={<Navigate to="/family" replace />} />
        </Routes>
      )}
    </Shell>
  );
}
