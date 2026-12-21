import { Component, useCallback, useEffect, useMemo, useState, type ReactNode } from "react";
import { flushSync } from "react-dom";
import { MemoryRouter } from "react-router";
import { FamilyApi, RequestFailure, serviceReference, whoAmI } from "../core/api/client";
import type { Account } from "../core/api/schema";
import { RequestReference } from "../shared/ui/RequestReference";
import { Welcome } from "../features/authentication/Welcome";
import { FamilyHome } from "./FamilyHome";
import { SessionContext } from "./session";
import s from "../shared/ui/Family.module.css";

type Stage = "busy" | "offline" | "signedout" | "failed" | "hidden" | "ending" | "unconfirmed";
class Boundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false };
  static getDerivedStateFromError() {
    return { failed: true };
  }
  render() {
    return this.state.failed ? (
      <main className={s.lockBox}>
        <h1>Family view is closed</h1>
        <p>Unable to open this view safely. Check the family service and reload.</p>
        <a href="/family" className={s.primary}>
          Reload
        </a>
      </main>
    ) : (
      this.props.children
    );
  }
}
function Root() {
  const [session, set] = useState<Account>();
  const [reference, remember] = useState<string>();
  const [phase, show] = useState<Stage>(document.hidden ? "hidden" : "busy");
  const [epoch, rotate] = useState(0);
  const [logoutTarget, save] = useState<FamilyApi>();
  const api = useMemo(() => (session ? new FamilyApi(session) : null), [session]);
  const recheck = useCallback(() => {
    remember(undefined);
    set(undefined);
    show(document.hidden ? "hidden" : "busy");
    rotate((v) => v + 1);
  }, []);
  const end = useCallback(
    (logout: boolean) => {
      const target = api ?? logoutTarget;
      remember(undefined);
      set(undefined);
      if (!logout || !target) {
        show("signedout");
        return;
      }
      save(target);
      show("ending");
      const channel = new BroadcastChannel("sk-family");
      channel.postMessage("lock");
      channel.close();
      void target
        .logout()
        .then(() => {
          save(undefined);
          show("signedout");
        })
        .catch((e) => {
          if (e instanceof RequestFailure && e.status === 401) {
            save(undefined);
            show("signedout");
          } else {
            remember(serviceReference(e));
            show("unconfirmed");
          }
        });
    },
    [api, logoutTarget],
  );

  useEffect(() => {
    const channel = new BroadcastChannel("sk-family");
    const hide = () => {
      flushSync(() => {
        set(undefined);
        remember(undefined);
        show((old) => (["ending", "unconfirmed"].includes(old) ? old : "hidden"));
      });
    };
    const visible = () => {
      if (document.hidden) hide();
      else show((old) => (old === "hidden" ? "busy" : old));
    };
    const lock = () => {
      flushSync(() => {
        set(undefined);
        remember(undefined);
        show("signedout");
      });
    };
    channel.onmessage = (event) => {
      if (event.data === "lock") lock();
    };
    document.addEventListener("visibilitychange", visible);
    window.addEventListener("pagehide", hide);
    window.addEventListener("pageshow", visible);
    return () => {
      document.removeEventListener("visibilitychange", visible);
      window.removeEventListener("pagehide", hide);
      window.removeEventListener("pageshow", visible);
      channel.close();
    };
  }, []);
  useEffect(() => {
    if (phase !== "busy" || session || document.hidden) return;
    const abort = new AbortController();
    const failed = new URLSearchParams(location.search).get("signin") === "failed";
    if (failed) {
      window.history.replaceState(null, "", "/family");
      show("failed");
      return;
    }
    void whoAmI(abort.signal)
      .then((profile) => {
        if (!abort.signal.aborted && !document.hidden) set(profile);
      })
      .catch((e) => {
        if (!abort.signal.aborted && !document.hidden) {
          remember(serviceReference(e));
          show(e instanceof RequestFailure && e.status === 401 ? "signedout" : "offline");
        }
      });
    return () => abort.abort();
  }, [epoch, phase, session]);
  useEffect(() => {
    if (!api || !session) return;
    let sent = 0;
    const ping = (event: Event) => {
      if (!event.isTrusted || document.hidden || Date.now() - sent < 30000) return;
      sent = Date.now();
      void api.active().catch((e) => {
        if (e instanceof RequestFailure && e.denied) recheck();
      });
    };
    document.addEventListener("pointerdown", ping, { passive: true });
    document.addEventListener("keydown", ping);
    return () => {
      document.removeEventListener("pointerdown", ping);
      document.removeEventListener("keydown", ping);
    };
  }, [api, session, recheck]);
  if (phase === "hidden")
    return (
      <main className={s.lockBox}>
        <h1>Family view locked</h1>
      </main>
    );
  if (phase === "ending" || phase === "unconfirmed")
    return (
      <main className={s.lockBox}>
        <h1>Family view locked</h1>
        <p role="status">
          {phase === "ending"
            ? "Signing out…"
            : "Sign-out is unconfirmed. Reconnect and try again."}
          <RequestReference value={reference} />
        </p>
        {phase === "unconfirmed" && (
          <button className={s.primary} onClick={() => end(true)}>
            Retry sign-out
          </button>
        )}
      </main>
    );
  if (!session || !api) return <Welcome state={phase} retry={recheck} reference={reference} />;
  return (
    <SessionContext.Provider value={{ user: session, api, end, recheck }}>
      <MemoryRouter initialEntries={["/family"]}>
        <FamilyHome />
      </MemoryRouter>
    </SessionContext.Provider>
  );
}
export function FamilyApp() {
  return (
    <Boundary>
      <Root />
    </Boundary>
  );
}
