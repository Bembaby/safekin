import { randomUUID } from "node:crypto";
import type { IncomingHttpHeaders } from "node:http";
import { createLogger, type Connect, type Logger } from "vite";

type Session = "SAFEKIN_LAB" | "__Host-safekin";

// port 4173 serves two independent local services. A cookie path is not a security boundary.
export function selectSession(headers: IncomingHttpHeaders, expected: Session) {
  const cookies = (headers.cookie ?? "")
    .split(";")
    .map((pair) => pair.trim())
    .filter((pair) => pair.startsWith(expected + "="));
  delete headers.cookie;
  for (const key of Object.keys(headers)) {
    if (
      key === "forwarded" ||
      key.startsWith("x-forwarded-") ||
      key === "x-original-url" ||
      key === "x-rewrite-url" ||
      key === "proxy-authorization"
    ) {
      delete headers[key];
    }
  }
  if ("authorization" in headers || cookies.length > 1) return false;
  if (cookies.length === 1) {
    const id = cookies[0].slice(expected.length + 1);
    if (!/^[A-Za-z0-9_-]{16,128}$/.test(id)) return false;
    headers.cookie = cookies[0];
  }
  return true;
}

export const restrictCredentials: Connect.NextHandleFunction = (request, response, next) => {
  const path = request.url ?? "";
  const selected = path.startsWith("/lab/") ? "SAFEKIN_LAB" : "__Host-safekin";
  if (
    (path.startsWith("/lab/") || path.startsWith("/dashboard/")) &&
    (request.headers.host !== "127.0.0.1:4173" || !selectSession(request.headers, selected))
  ) {
    response.writeHead(403, {
      "Content-Type": "application/problem+json",
      "Cache-Control": "private, no-store",
      "Referrer-Policy": "no-referrer",
      "X-Content-Type-Options": "nosniff",
    });
    response.end(
      JSON.stringify({
        type: "urn:safekin:forbidden",
        title: "Forbidden",
        status: 403,
        code: "forbidden",
        requestId: randomUUID(),
      }),
    );
    return;
  }
  next();
};

// Vite's default proxy diagnostics include the whole URL, including OAuth callbacks.
// Keep compiler diagnostics in the build process. Never forward request metadata to a runtime logger.
export function runtimeLogger(logger = createLogger()): Logger {
  return {
    ...logger,
    warn: () => logger.warn("Local web service warning."),
    warnOnce: () => logger.warnOnce("Local web service warning."),
    error: () =>
      logger.error("Local web service error. Check whether the selected trial is running."),
  };
}
