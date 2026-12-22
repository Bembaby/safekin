import { signInPath } from "../../core/api/client";
import { hosted } from "../../core/api/deployment";
import { RequestReference } from "../../shared/ui/RequestReference";
import { Brand, Footnote } from "../../shared/ui/Brand";
import s from "../../shared/ui/Family.module.css";
import { WelcomeArt } from "./WelcomeArt";

export function Welcome({
  state,
  retry,
  reference,
}: {
  reference?: string;
  state: "busy" | "offline" | "signedout" | "failed";
  retry: () => void;
}) {
  const offline = state === "offline";
  return (
    <>
      <p className={s.strip}>
        <strong>{hosted ? "Hosted test environment" : "Local test environment"}</strong>
      </p>
      <main id="main" className={s.welcome}>
        <div className={s.intro}>
          <Brand area="Family view" />
          <div className={s.pitch}>
            <h1>
              Shared with you, <br />
              one day at a time.
            </h1>
            <p className={s.lead}>
              See the steps and sleep sessions a family member chooses to share. Only a browser they
              approve can open the records.
            </p>
            {state === "busy" ? (
              <p role="status" className={s.pending}>
                Checking your session…
              </p>
            ) : offline ? (
              <div className={s.message}>
                <h2>
                  {reference || hosted
                    ? "Family service unavailable"
                    : "Start the local family trial"}
                </h2>
                {reference || hosted ? (
                  <p role="alert">
                    We could not check your session. Try reconnecting in a minute.
                    <RequestReference value={reference} />
                  </p>
                ) : (
                  <p>
                    Open <strong>Test-Family.cmd</strong> from the SafeKin folder. Once the sender
                    is ready, reconnect here.
                  </p>
                )}
                <button className={s.primary} onClick={retry}>
                  Reconnect
                </button>
              </div>
            ) : (
              <>
                {state === "failed" && (
                  <p role="alert" className={s.error}>
                    {hosted
                      ? "Sign-in could not be verified. Try again with your test account and a fresh code."
                      : "The sign-in could not be verified. Check the local trial and try again."}
                  </p>
                )}
                <a className={s.primary} href={signInPath}>
                  Sign in as a caregiver
                </a>
              </>
            )}
            {hosted && (
              <p>
                <a href="https://safekin-demo.vercel.app/" rel="noreferrer">
                  Explore the fictional demo without signing in
                </a>
              </p>
            )}
          </div>
          <Footnote />
        </div>
        <section className={s.instructions} aria-labelledby="test-title">
          <WelcomeArt />
          <p className={s.caption}>
            Each square is one day. A blank square means nothing was recorded, which is different
            from zero.
          </p>
          <h2 id="test-title">{hosted ? "For invited testers" : "Try sharing on this computer"}</h2>
          <ol>
            <li>
              {hosted ? (
                "Open the staging sender and sign in with the wearer test account."
              ) : (
                <>
                  Use the <strong>wearer</strong> test account in the SafeKin sender.
                </>
              )}{" "}
              Choose summaries and create an invitation.
            </li>
            <li>
              {hosted ? (
                "Sign in here with your caregiver test password and one-time code."
              ) : (
                <>
                  Sign in here with <strong>caregiver</strong>. Use the temporary password and code
                  from <strong>Test-Accounts.cmd</strong>.
                </>
              )}
            </li>
            <li>Compare the pairing details on both screens. Approve sharing from the sender.</li>
          </ol>
          <p className={s.tip}>Use test credentials only. Your phone records stay separate.</p>
        </section>
      </main>
    </>
  );
}
