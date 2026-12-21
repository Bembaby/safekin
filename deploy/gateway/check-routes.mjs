// Local check of the gateway routes without Docker.
//
//   node deploy/gateway/check-routes.mjs <path to the nginx binary> [work folder]
//
// The script renders the templates the way the container entrypoint does, starts the given Nginx
// binary on a free loopback port in front of two stub services and sends raw requests. Every value
// is synthetic. It proves the route rules of this folder. It does not prove the image, the platform
// network or the real services.

import { spawn, spawnSync } from "node:child_process";
import { randomBytes } from "node:crypto";
import dgram from "node:dgram";
import fs from "node:fs";
import http from "node:http";
import net from "node:net";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url));
const binary = process.argv[2];
if (!binary || !fs.existsSync(binary)) {
  console.error("Usage: node check-routes.mjs <path to the nginx binary> [work folder]");
  process.exit(2);
}
const work = path.resolve(process.argv[3] ?? fs.mkdtempSync(path.join(os.tmpdir(), "safekin-gateway-")));

const API = "api.example.test";
const WEB = "app.example.test";
const EDGE = "edge.example.test";
const AUTH = "auth.example.test";
// Fresh values for each run keep secret-shaped text out of the source scan. The lowercase prefix
// keeps the case check below meaningful.
const GATEWAY_SECRET = synthetic("gateway");
const EDGE_SECRET = synthetic("edge");

function synthetic(name) {
  return `synthetic-${name}-${randomBytes(20).toString("hex")}`;
}

let failures = 0;
let checks = 0;
function check(condition, label) {
  checks += 1;
  if (!condition) {
    failures += 1;
    console.error("FAILED: " + label);
  }
}

function freePort() {
  return new Promise((resolve, reject) => {
    const server = net.createServer();
    server.once("error", reject);
    server.listen(0, "127.0.0.1", () => {
      const { port } = server.address();
      server.close(() => resolve(port));
    });
  });
}

// The stub answers with what it received, so a test can see exactly what crossed the gateway.
function stub(name) {
  const seen = [];
  const server = http.createServer((request, response) => {
    const chunks = [];
    request.on("data", (chunk) => chunks.push(chunk));
    request.on("end", () => {
      const record = {
        service: name,
        method: request.method,
        url: request.url,
        headers: request.rawHeaders,
        bytes: Buffer.concat(chunks).length,
      };
      seen.push(record);
      if (request.url.endsWith("/events") || request.url.endsWith("/slow")) {
        response.writeHead(200, { "Content-Type": "text/event-stream", "Cache-Control": "private, no-store" });
        let sent = 0;
        const timer = setInterval(() => {
          sent += 1;
          response.write(": heartbeat " + sent + "\n\n");
          if (sent === 4) {
            clearInterval(timer);
            response.end();
          }
        }, 400);
        return;
      }
      const body = JSON.stringify(record);
      response.writeHead(200, {
        "Content-Type": "application/json",
        "Cache-Control": "private, no-store",
        "Set-Cookie": "__Host-safekin=synthetic; Path=/; Secure; HttpOnly; SameSite=Lax",
      });
      response.end(body);
    });
  });
  return new Promise((resolve) => {
    server.listen(0, "127.0.0.1", () => resolve({ server, seen, port: server.address().port }));
  });
}

// A resolver that answers every address query with loopback, so a private name can be used here.
function resolverStub() {
  const queries = [];
  const socket = dgram.createSocket("udp4");
  socket.on("message", (message, peer) => {
    let end = 12;
    const labels = [];
    while (message[end] !== 0) {
      labels.push(message.subarray(end + 1, end + 1 + message[end]).toString("latin1"));
      end += message[end] + 1;
    }
    const type = message.readUInt16BE(end + 1);
    queries.push({ name: labels.join("."), type });
    const question = message.subarray(12, end + 5);
    const header = Buffer.from(message.subarray(0, 12));
    header.writeUInt16BE(0x8180, 2);
    header.writeUInt16BE(1, 4);
    header.writeUInt16BE(type === 1 ? 1 : 0, 6);
    header.writeUInt16BE(0, 8);
    header.writeUInt16BE(0, 10);
    const answer = Buffer.from([0xc0, 0x0c, 0, 1, 0, 1, 0, 0, 0, 5, 0, 4, 127, 0, 0, 1]);
    socket.send(Buffer.concat(type === 1 ? [header, question, answer] : [header, question]), peer.port, peer.address);
  });
  return new Promise((resolve) => {
    socket.bind(0, "127.0.0.1", () => resolve({ socket, queries, port: socket.address().port }));
  });
}

// Same result as envsubst with the filter of the image: only the named variables are replaced.
function render(text, variables) {
  return text.replace(/\$\{([A-Z_]+)\}|\$([A-Z_]+)\b/g, (match, braced, bare) => {
    const name = braced ?? bare;
    return Object.hasOwn(variables, name) ? variables[name] : match;
  });
}

function writeConfiguration(folder, variables) {
  const { SAFEKIN_API_HOST: api, SAFEKIN_EDGE_HOST: edge, SAFEKIN_AUTH_HOST: auth } = variables;
  const names = [...new Set([api, auth, edge])].join(" ");
  const rendered = path.join(folder, "conf.d");
  for (const dir of [rendered, path.join(folder, "logs"), path.join(folder, "temp")]) {
    fs.mkdirSync(dir, { recursive: true });
  }
  const slash = (value) => value.split(path.sep).join("/");
  const templates = path.join(here, "templates");
  for (const file of fs.readdirSync(templates)) {
    const text = render(fs.readFileSync(path.join(templates, file), "utf8"), {
      ...variables,
      SAFEKIN_PUBLIC_HOSTS: names,
    });
    // The container renders into /etc/nginx/conf.d. Only that folder name differs here.
    fs.writeFileSync(
      path.join(rendered, file.replace(/\.template$/, "")),
      text.replaceAll("/etc/nginx/conf.d/", slash(rendered) + "/"),
    );
  }
  const main = fs
    .readFileSync(path.join(here, "nginx.conf"), "utf8")
    .replaceAll("/etc/nginx/conf.d/", slash(rendered) + "/")
    .replaceAll("/dev/stdout", slash(path.join(folder, "logs", "access.log")))
    .replaceAll("/tmp/", slash(path.join(folder, "temp")) + "/");
  const file = path.join(folder, "nginx.conf");
  fs.writeFileSync(file, main);
  return file;
}

function send(port, { method = "GET", target, host, headers = [], body }) {
  return new Promise((resolve, reject) => {
    const socket = net.connect(port, "127.0.0.1");
    const started = Date.now();
    let first = null;
    const chunks = [];
    socket.setTimeout(20000, () => socket.destroy(new Error("timeout")));
    socket.on("error", reject);
    socket.on("data", (chunk) => {
      chunks.push(chunk);
      const text = Buffer.concat(chunks).toString("latin1");
      const split = text.indexOf("\r\n\r\n");
      if (first === null && split >= 0 && text.length > split + 4) first = Date.now() - started;
    });
    socket.on("close", () => {
      const text = Buffer.concat(chunks).toString("latin1");
      const split = text.indexOf("\r\n\r\n");
      const head = text.slice(0, split < 0 ? text.length : split).split("\r\n");
      const found = head.slice(1).map((line) => [line.slice(0, line.indexOf(":")).toLowerCase(), line.slice(line.indexOf(":") + 1).trim()]);
      let payload = split < 0 ? "" : text.slice(split + 4);
      if (found.some(([name, value]) => name === "transfer-encoding" && value === "chunked")) {
        let joined = "";
        for (let at = 0; ; ) {
          const end = payload.indexOf("\r\n", at);
          const size = parseInt(payload.slice(at, end), 16);
          if (!size) break;
          joined += payload.slice(end + 2, end + 2 + size);
          at = end + 2 + size + 2;
        }
        payload = joined;
      }
      let json = null;
      try {
        json = JSON.parse(payload);
      } catch {
        json = null;
      }
      resolve({
        status: Number((head[0] ?? "").split(" ")[1]),
        headers: found,
        header: (name) => found.filter(([key]) => key === name).map(([, value]) => value),
        body: payload,
        json,
        firstByte: first,
        total: Date.now() - started,
      });
    });
    const lines = [method + " " + target + " HTTP/1.1", "Host: " + host, ...headers];
    if (body !== undefined) lines.push("Content-Length: " + Buffer.byteLength(body));
    lines.push("Connection: close", "", "");
    socket.write(lines.join("\r\n"));
    if (body !== undefined) socket.write(body);
  });
}

// Header values as the stub received them, by lowercase name.
function received(json, name) {
  const values = [];
  for (let i = 0; i < json.headers.length; i += 2) {
    if (json.headers[i].toLowerCase() === name) values.push(json.headers[i + 1]);
  }
  return values;
}

async function withGateway(variables, folder, run) {
  const configuration = writeConfiguration(folder, variables);
  const prefix = folder.split(path.sep).join("/") + "/";
  const test = spawnSync(binary, ["-t", "-p", prefix, "-c", configuration], { encoding: "utf8" });
  check(test.status === 0, "nginx -t accepts the rendered configuration: " + (test.stderr ?? "").trim());
  if (test.status !== 0) return;
  const child = spawn(binary, ["-p", prefix, "-c", configuration, "-g", "daemon off;"], { stdio: "ignore" });
  try {
    for (let attempt = 0; attempt < 100; attempt++) {
      try {
        const probe = await send(Number(variables.PORT), { target: "/healthz", host: "healthcheck.railway.app" });
        if (probe.status === 200) break;
      } catch {
        await new Promise((resolve) => setTimeout(resolve, 100));
      }
    }
    await run(Number(variables.PORT), folder);
  } finally {
    spawnSync(binary, ["-p", prefix, "-c", configuration, "-s", "stop"]);
    child.kill();
    await new Promise((resolve) => setTimeout(resolve, 300));
  }
}

const api = await stub("api");
const identity = await stub("identity");
const calls = () => api.seen.length + identity.seen.length;

const base = {
  PORT: String(await freePort()),
  SAFEKIN_API_HOST: API,
  SAFEKIN_WEB_HOST: WEB,
  SAFEKIN_EDGE_HOST: EDGE,
  SAFEKIN_AUTH_HOST: AUTH,
  SAFEKIN_API_UPSTREAM: "127.0.0.1:" + api.port,
  SAFEKIN_IDENTITY_UPSTREAM: "127.0.0.1:" + identity.port,
  SAFEKIN_GATEWAY_SECRET: GATEWAY_SECRET,
  SAFEKIN_EDGE_SECRET: EDGE_SECRET,
  // Never queried here because both stub targets are address literals.
  NGINX_LOCAL_RESOLVERS: "127.0.0.1",
};
const edge = "X-SafeKin-Edge: " + EDGE_SECRET;

await withGateway(base, path.join(work, "separate"), async (port, folder) => {
  const concealed = async (request, label) => {
    const before = calls();
    const reply = await send(port, request);
    check(reply.status === 404, label + " is answered with 404, got " + reply.status);
    check(calls() === before, label + " does not reach a private service");
    check(reply.header("cache-control").join() === "no-store", label + " is not stored");
    check(reply.header("set-cookie").length === 0, label + " sets no cookie");
    return reply;
  };

  // Platform probe and unknown hosts.
  const probe = await send(port, { target: "/healthz", host: "healthcheck.railway.app" });
  check(probe.status === 200 && probe.body === "ok\n", "the probe path answers on any host");
  check(probe.header("server").join() === "nginx", "the server header carries no version");
  for (const target of ["/", "/api/v1/me", "/dashboard/api/v1/me", "/realms/safekin/protocol/openid-connect/certs"]) {
    await concealed({ target, host: "other.example.test", headers: [edge] }, "unknown host " + target);
    await concealed({ target, host: "127.0.0.1:" + port, headers: [edge] }, "address host " + target);
  }
  await concealed({ target: "/healthz", host: API }, "probe path on the API host");

  // Phone API.
  const phone = await send(port, {
    target: "/api/v1/me/grants/0f8fad5b-d9cb-469f-a165-70867728950e?limit=5",
    host: API,
    headers: [
      "Authorization: Bearer synthetic-token",
      "X-Device-Proof: synthetic-proof",
      "If-Match: \"7\"",
      "Accept: application/json",
      "X-SafeKin-Gateway: forged-by-client",
      "X-SafeKin-Edge: forged-by-client",
      "X-Forwarded-Host: evil.example.test",
      "X-Forwarded-For: 203.0.113.9",
      "X-Forwarded-Proto: http",
      "Forwarded: host=evil.example.test",
      "X-Real-IP: 203.0.113.9",
      "X-Unlisted: value",
    ],
  });
  check(phone.status === 200 && phone.json?.service === "api", "the phone API route reaches the API");
  check(phone.json?.url === "/api/v1/me/grants/0f8fad5b-d9cb-469f-a165-70867728950e?limit=5", "path and query are unchanged");
  check(received(phone.json, "host").join() === API, "the API receives the canonical API host");
  check(received(phone.json, "x-safekin-gateway").join("|") === GATEWAY_SECRET, "exactly one gateway secret, set by the gateway");
  for (const name of ["x-safekin-edge", "x-forwarded-host", "x-forwarded-for", "x-forwarded-proto", "forwarded", "x-real-ip", "x-unlisted"]) {
    check(received(phone.json, name).length === 0, "the client header " + name + " is dropped");
  }
  check(received(phone.json, "authorization").join() === "Bearer synthetic-token", "the bearer token passes");
  check(received(phone.json, "x-device-proof").join() === "synthetic-proof", "the device proof passes unchanged");
  check(received(phone.json, "if-match").join() === "\"7\"", "the revision header passes");
  check(phone.header("cache-control").join("|") === "private, no-store", "the API cache header is kept once");
  const lower = await send(port, { target: "/api/v1/me", host: API.toUpperCase() });
  check(lower.status === 200 && received(lower.json, "host").join() === API, "host matching ignores case and the API sees the canonical form");
  const posted = await send(port, {
    method: "POST",
    target: "/api/v1/me/devices",
    host: API,
    headers: ["Content-Type: application/json", "Content-Encoding: gzip", "X-HTTP-Method-Override: DELETE"],
    body: JSON.stringify({ synthetic: "x".repeat(1000) }),
  });
  check(posted.status === 200 && posted.json?.method === "POST" && posted.json?.bytes > 1000, "a request body passes");
  check(received(posted.json, "content-encoding").join() === "gzip", "an encoding header reaches the API so its own rule decides");
  check(received(posted.json, "x-http-method-override").join() === "DELETE", "an override header reaches the API so its own rule decides");
  const large = await send(port, { method: "POST", target: "/api/v1/me/devices", host: API, headers: ["Content-Type: application/json"], body: "x".repeat(262145) });
  check(large.status === 413, "a body over 262144 bytes is refused, got " + large.status);

  for (const target of [
    "/", "/api", "/api/v1", "/api/v2/me", "/livez", "/readyz", "/actuator/prometheus", "/actuator/health",
    "/dashboard/api/v1/me", "/dashboard/oidc/callback", "/family", "/realms/safekin/protocol/openid-connect/certs",
    "/api/v1/../actuator/prometheus", "/api/v1/%2e%2e/actuator", "/api/v1/me;extra=1", "//api/v1/me",
    "/api/v1//me", "/x/../api/v1/me", "/api/v1/me%2Fdevices", "/api/v1/me\\devices", "/API/v1/me",
  ]) {
    await concealed({ target, host: API, headers: [edge] }, "API host " + target);
  }

  // Dashboard through the edge host.
  const session = [edge, "Cookie: __Host-safekin=synthetic-session", "Origin: https://" + WEB, "X-CSRF-TOKEN: synthetic-csrf", "Sec-Fetch-Site: same-origin"];
  const viewer = await send(port, { target: "/dashboard/api/v1/grants/0f8fad5b-d9cb-469f-a165-70867728950e/records?metric=steps&from=2026-12-01", host: EDGE, headers: [...session, "X-Forwarded-Host: evil.example.test"] });
  check(viewer.status === 200 && viewer.json?.service === "api", "the dashboard route reaches the API with the edge secret");
  check(received(viewer.json, "host").join() === WEB, "the API receives the public web host for dashboard routes");
  check(received(viewer.json, "x-safekin-gateway").join("|") === GATEWAY_SECRET, "dashboard requests carry the gateway secret");
  check(received(viewer.json, "x-safekin-edge").length === 0, "the edge secret is not passed on");
  check(received(viewer.json, "x-forwarded-host").length === 0, "a forwarded host is not passed on");
  check(received(viewer.json, "cookie").join() === "__Host-safekin=synthetic-session", "the session cookie passes");
  check(received(viewer.json, "origin").join() === "https://" + WEB, "the origin passes");
  check(received(viewer.json, "x-csrf-token").join() === "synthetic-csrf", "the CSRF token passes");
  check(received(viewer.json, "sec-fetch-site").join() === "same-origin", "the fetch site passes");
  check(viewer.header("set-cookie").join().startsWith("__Host-safekin="), "the session cookie of the answer passes back");
  const callback = "/dashboard/oidc/callback?state=a%2Fb&code=synthetic-code&iss=https%3A%2F%2Fauth.example.test%2Frealms%2Fsafekin";
  const returned = await send(port, { target: callback, host: EDGE, headers: [edge] });
  check(returned.status === 200 && returned.json?.url === callback, "the callback query passes byte for byte");
  const start = await send(port, { target: "/dashboard/oidc/authorization/keycloak", host: EDGE, headers: [edge] });
  check(start.status === 200 && received(start.json, "host").join() === WEB, "the sign-in start passes");

  for (const [headers, label] of [
    [[], "no edge secret"],
    [["X-SafeKin-Edge: wrong-" + EDGE_SECRET], "wrong edge secret"],
    [["X-SafeKin-Edge: " + EDGE_SECRET.toUpperCase()], "edge secret in another case"],
    [["X-SafeKin-Edge: " + GATEWAY_SECRET], "gateway secret used as edge secret"],
    [[edge, edge], "repeated edge secret"],
    [["X-SafeKin-Edge: " + EDGE_SECRET + ", " + EDGE_SECRET], "joined edge secret"],
    [["X-SafeKin-Gateway: " + GATEWAY_SECRET], "gateway secret without edge secret"],
  ]) {
    for (const target of ["/dashboard/api/v1/me", "/dashboard/api/v1/grants/0f8fad5b-d9cb-469f-a165-70867728950e/events", "/dashboard/oidc/callback?code=x&state=y", "/dashboard/oidc/authorization/keycloak"]) {
      await concealed({ target, host: EDGE, headers: [...headers, "Cookie: __Host-safekin=synthetic-session"] }, label + " on " + target.split("?")[0]);
    }
  }
  for (const target of ["/", "/family", "/dashboard", "/dashboard/", "/dashboard/api", "/dashboard/api/v2/me", "/dashboard/oidc/", "/dashboard/oidc/logout", "/dashboard/oidc/callback/extra", "/dashboard/oidc/authorization/other", "/api/v1/me", "/realms/safekin/protocol/openid-connect/certs", "/dashboard/api/v1/../../api/v1/me", "/dashboard/api/v1/me;x"]) {
    await concealed({ target, host: EDGE, headers: [edge] }, "edge host " + target);
  }
  await concealed({ target: "/dashboard/api/v1/me", host: WEB, headers: [edge] }, "the web host is not served by the gateway");
  await concealed({ target: "/dashboard/api/v1/me", host: API, headers: [edge] }, "dashboard route on the API host");

  // The events route is not buffered: the first comment arrives long before the stream ends.
  const events = await send(port, { target: "/dashboard/api/v1/grants/0f8fad5b-d9cb-469f-a165-70867728950e/events", host: EDGE, headers: [edge, "Accept: text/event-stream"] });
  check(events.status === 200 && events.body.includes("heartbeat 4"), "the events route delivers the whole stream");
  check(events.firstByte !== null && events.total - events.firstByte > 800, "events arrive as written (first after " + events.firstByte + " ms of " + events.total + " ms)");
  check(events.header("content-type").join() === "text/event-stream", "the event stream type is kept");

  // Identity.
  const before = identity.seen.length;
  const discovery = await send(port, { target: "/realms/safekin/.well-known/openid-configuration", host: AUTH, headers: ["X-Forwarded-Host: evil.example.test", "X-Forwarded-Proto: http", "X-Forwarded-For: 203.0.113.9", "X-Forwarded-Port: 80", "Forwarded: host=evil.example.test", "X-SafeKin-Gateway: " + GATEWAY_SECRET] });
  check(discovery.status === 200 && discovery.json?.service === "identity", "discovery reaches the identity service");
  check(received(discovery.json, "host").join() === AUTH, "identity receives the public issuer host");
  check(received(discovery.json, "x-forwarded-host").join("|") === AUTH, "the forwarded host is the fixed issuer host");
  check(received(discovery.json, "x-forwarded-proto").join("|") === "https", "the forwarded scheme is fixed");
  check(received(discovery.json, "x-forwarded-port").join("|") === "443", "the forwarded port is fixed");
  check(received(discovery.json, "x-forwarded-for").join("|") === "127.0.0.1", "the forwarded address is the connecting peer");
  check(received(discovery.json, "forwarded").length === 0 && received(discovery.json, "x-safekin-gateway").length === 0, "other forwarding headers and the gateway secret never reach identity");
  const token = await send(port, { method: "POST", target: "/realms/safekin/protocol/openid-connect/token", host: AUTH, headers: ["Authorization: Basic c3ludGhldGlj", "Content-Type: application/x-www-form-urlencoded"], body: "grant_type=authorization_code&code=synthetic" });
  check(token.status === 200 && token.json?.bytes === 44 && received(token.json, "authorization").join() === "Basic c3ludGhldGlj", "the token endpoint receives client authentication and the form");
  for (const target of ["/realms/safekin/protocol/openid-connect/auth?client_id=safekin-web&redirect_uri=https%3A%2F%2Fapp.example.test%2Fdashboard%2Foidc%2Fcallback", "/realms/safekin/protocol/openid-connect/certs", "/realms/safekin/login-actions/authenticate?session_code=synthetic&execution=x", "/resources/abcde/login/keycloak.v2/css/styles.css"]) {
    const reply = await send(port, { target, host: AUTH });
    check(reply.status === 200 && reply.json?.url === target, "identity path passes: " + target.split("?")[0]);
  }
  check(identity.seen.length === before + 6, "only the expected requests reached identity");
  for (const target of ["/", "/admin/", "/admin/master/console/", "/admin/realms/safekin/users", "/realms/master/protocol/openid-connect/token", "/realms/master/.well-known/openid-configuration", "/realms/safekin", "/realms/safekin/", "/realms/safekin/account/", "/realms/safekin/broker/x/endpoint", "/realms/other/protocol/openid-connect/certs", "/metrics", "/health", "/health/ready", "/realms/safekin/protocol/openid-connect/../../../admin/", "/resources/../admin/", "/api/v1/me", "/dashboard/api/v1/me", "/realms/safekin/.well-known/openid-configuration/extra"]) {
    await concealed({ target, host: AUTH, headers: [edge] }, "auth host " + target);
  }
  await concealed({ target: "/realms/safekin/protocol/openid-connect/certs", host: EDGE, headers: [edge] }, "identity path on the edge host");

  // The access log names no path, query, credential or address.
  await new Promise((resolve) => setTimeout(resolve, 300));
  const log = fs.readFileSync(path.join(folder, "logs", "access.log"), "utf8");
  check(log.split("\n").filter((line) => line.includes("route=")).length > 100, "requests are logged");
  check(/ route=api method=GET status=200 upstream=200 /.test(log), "a log line holds route, method and status");
  for (const word of ["?", "/api", "/dashboard", "/realms", "synthetic", "Bearer", "session_code", "127.0.0.1", "example.test", "0f8fad5b", GATEWAY_SECRET, EDGE_SECRET]) {
    check(!log.includes(word), "the access log never holds " + JSON.stringify(word));
  }
});

// The edge name may equal the API name, for a plan that allows fewer public names.
const shared = { ...base, PORT: String(await freePort()), SAFEKIN_EDGE_HOST: API };
await withGateway(shared, path.join(work, "shared"), async (port) => {
  const phone = await send(port, { target: "/api/v1/me", host: API });
  check(phone.status === 200 && received(phone.json, "host").join() === API, "shared name: the phone route needs no edge secret");
  const without = await send(port, { target: "/dashboard/api/v1/me", host: API });
  check(without.status === 404, "shared name: the dashboard route still needs the edge secret");
  const viewer = await send(port, { target: "/dashboard/api/v1/me", host: API, headers: [edge] });
  check(viewer.status === 200 && received(viewer.json, "host").join() === WEB, "shared name: the dashboard route sends the web host");
});

// Private names are resolved at request time through the configured resolver, IPv4 only.
const names = await resolverStub();
const named = {
  ...base,
  PORT: String(await freePort()),
  SAFEKIN_API_UPSTREAM: "api.railway.internal:" + api.port,
  SAFEKIN_IDENTITY_UPSTREAM: "identity.railway.internal:" + identity.port,
  NGINX_LOCAL_RESOLVERS: "127.0.0.1:" + names.port,
};
await withGateway(named, path.join(work, "named"), async (port) => {
  const phone = await send(port, { target: "/api/v1/me", host: API });
  check(phone.status === 200 && phone.json?.service === "api", "private name: the API is reached through the resolver");
  const discovery = await send(port, { target: "/realms/safekin/.well-known/openid-configuration", host: AUTH });
  check(discovery.status === 200 && discovery.json?.service === "identity", "private name: identity is reached through the resolver");
  check(names.queries.some((query) => query.name === "api.railway.internal" && query.type === 1), "the API name was looked up");
  check(names.queries.some((query) => query.name === "identity.railway.internal" && query.type === 1), "the identity name was looked up");
  check(names.queries.every((query) => query.type === 1), "only IPv4 addresses are requested");
});
names.socket.close();

api.server.close();
identity.server.close();
console.log(checks - failures + " of " + checks + " gateway checks passed.");
process.exit(failures ? 1 : 0);
