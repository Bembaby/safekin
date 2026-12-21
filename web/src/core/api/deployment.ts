import { loopback, origins } from "./origins";

/** Fixed when the bundle is built. Nothing at run time can change where proofs are bound. */
export const deployment = origins(
  import.meta.env.VITE_SAFEKIN_WEB_ORIGIN,
  import.meta.env.VITE_SAFEKIN_PUBLISHER_ORIGIN,
);
export const hosted = deployment !== loopback;
