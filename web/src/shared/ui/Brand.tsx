import { ShieldCheck } from "lucide-react";
import styles from "./Family.module.css";
import { WindowMark } from "./Identity";

export function Brand({ area }: { area?: string }) {
  return (
    <div className={styles.brand}>
      <WindowMark className={styles.brandMark} />
      <span className={styles.brandName}>SafeKin</span>{" "}
      {area && <span className={styles.brandArea}>{area}</span>}
    </div>
  );
}

export function Footnote() {
  return (
    <div className={styles.footnote}>
      <ShieldCheck aria-hidden size={19} />
      <span>Fictional records only. No diagnosis, emergency alerts, or continuous monitoring.</span>
    </div>
  );
}
