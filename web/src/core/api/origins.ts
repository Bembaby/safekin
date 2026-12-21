/**
 * The two origins that every pairing digest, record check and proof names. The service refuses
 * anything else, so a build for the wrong place fails closed instead of verifying nothing.
 */
export type Origins = { readonly web: string; readonly publisher: string };

export const loopback: Origins = {
  web: "http://127.0.0.1:4173",
  publisher: "http://127.0.0.1:18766",
};

const label = "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?";
// The same shape the service requires in staging: https, at least two lowercase labels, a last
// label that starts with a letter, no port, path or user information.
const origin = new RegExp(`^https://((?:${label}\\.)+[a-z](?:[a-z0-9-]{0,61}[a-z0-9]))$`);

function host(value: string) {
  const name = origin.exec(value)?.[1];
  if (!name || name.length > 253) return null;
  if (name.split(".").includes("localhost") || name.endsWith(".localdomain")) return null;
  return name;
}

/** Neither value means the loopback trial. One alone, or any other shape, stops the build. */
export function origins(web: string | undefined, publisher: string | undefined): Origins {
  if (web === undefined && publisher === undefined) return loopback;
  const names = [host(web ?? ""), host(publisher ?? "")];
  if (!names[0] || !names[1] || names[0] === names[1])
    throw new Error("Staging needs two different https DNS origins without a port");
  return { web: web!, publisher: publisher! };
}
