import { useRef, useState, type FormEvent } from "react";
import { Fingerprint, LockKeyhole } from "lucide-react";
import s from "../../shared/ui/Family.module.css";

type Props = { known: boolean; unlock: (value: string) => Promise<void>; recover: () => void };
export function Unlock({ known, unlock, recover }: Props) {
  const [busy, setBusy] = useState(false);
  const [show, setShow] = useState(false);
  const [error, setError] = useState("");
  const field = useRef<HTMLInputElement>(null);
  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const phrase = field.current?.value ?? "";
    if (busy) return;
    if (!known && phrase !== new FormData(form).get("confirm")) {
      setError("The phrases differ. Enter the same phrase twice.");
      return;
    }
    setBusy(true);
    setError("");
    form.reset();
    try {
      await unlock(phrase);
    } catch {
      setBusy(false);
      setShow(false);
      setError("Unable to unlock this browser. Check your phrase and browser storage.");
      field.current?.focus();
    }
  }
  return (
    <section className={s.lockBox}>
      <div className={s.bigIcon}>
        <Fingerprint size={36} aria-hidden />
      </div>
      <p className={s.kicker}>Private on this browser</p>
      <h1>{known ? "Unlock family view" : "Protect this browser"}</h1>
      <p>
        {known
          ? "Enter this browser’s unlock phrase to use its pairing keys and check for older revisions."
          : "Create a test phrase of at least 12 characters. It stays on this computer and protects your pairing keys and checks for older revisions."}
      </p>
      <form onSubmit={submit} className={s.form}>
        <label>
          Unlock phrase
          <input
            type={show ? "text" : "password"}
            autoComplete="off"
            ref={field}
            minLength={12}
            maxLength={128}
            required
            readOnly={busy}
          />
        </label>
        {!known && (
          <label>
            Confirm phrase
            <input
              type={show ? "text" : "password"}
              name="confirm"
              autoComplete="off"
              minLength={12}
              maxLength={128}
              required
              readOnly={busy}
            />
          </label>
        )}
        <label className={s.check}>
          <input type="checkbox" checked={show} onChange={(e) => setShow(e.target.checked)} />
          Show phrase
        </label>
        {error && (
          <p role="alert" className={s.error}>
            {error}
          </p>
        )}
        <button className={s.primary} disabled={busy}>
          <LockKeyhole size={18} aria-hidden />
          {busy ? "Unlocking…" : known ? "Unlock browser" : "Create unlock phrase"}
        </button>
      </form>
      <p className={s.small}>
        Use a new fictional phrase. Losing it requires a new browser pairing. Your test sign-in
        password is separate.
      </p>
      <button className={s.linkButton} onClick={recover}>
        Open account recovery
      </button>
    </section>
  );
}
