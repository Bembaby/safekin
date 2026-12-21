import s from "./Family.module.css";

export function RequestReference({ value }: { value?: string }) {
  if (!value) return null;
  return (
    <span className={s.reference}>
      Request reference <code>{value}</code>
    </span>
  );
}
