import type { Freshness, Scope } from "../api/schema";
import { Unverifiable } from "../api/client";

export type Tick = { wall: number; steady: number };
export const tick = (): Tick => ({ wall: Date.now(), steady: performance.now() });
// `offset` is the service clock minus this browser's clock, measured on the request's challenge.
// Times from the service are compared with this computer's clock moved by that amount.
export function lease(start: Tick, info: Freshness, expires: string, scope: Scope, offset = 0) {
  const begun = start.wall + offset;
  const checked = Date.parse(info.checkedAt);
  const expiresAt = Date.parse(expires);
  const deadline = Date.parse(info.recheckBy);
  const limit = deadline - checked;
  // A previous response cannot renew a view.
  if (
    !Number.isFinite(offset) ||
    !Number.isFinite(limit) ||
    !Number.isFinite(expiresAt) ||
    limit <= 0 ||
    limit > 60000 ||
    checked < begun - 2000 ||
    deadline > expiresAt ||
    (info.latestCoveredDay &&
      (info.latestCoveredDay < scope.from || info.latestCoveredDay > scope.to)) ||
    (info.lastChangedAt && Date.parse(info.lastChangedAt) > checked + 1000)
  )
    throw new Unverifiable();
  return (now: Tick) => {
    const wall = now.wall - start.wall,
      steady = now.steady - start.steady;
    if (!Number.isFinite(wall + steady) || wall < 0 || steady < 0 || Math.abs(wall - steady) > 2000)
      return 0;
    const service = now.wall + offset;
    if (checked > service + 2000) return 0;
    return Math.max(0, Math.min(deadline - service, limit - Math.max(wall, steady)));
  };
}
