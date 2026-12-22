import styles from "./Family.module.css";
import { SheetMark } from "./Identity";

export function Brand({ area }: { area?: string }) {
  return (
    <div className={styles.brand}>
      <SheetMark className={styles.brandMark} />
      <span className={styles.brandName}>SafeKin</span>{" "}
      {area && <span className={styles.brandArea}>{area}</span>}
    </div>
  );
}

export function Footnote() {
  return (
    <p className={styles.footnote}>
      Fictional records only. No diagnosis, emergency alerts, or continuous monitoring.
    </p>
  );
}
