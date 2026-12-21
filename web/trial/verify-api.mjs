import { chromium } from "@playwright/test";
import { compactDecrypt, compactVerify, importJWK } from "jose";
import { randomUUID } from "node:crypto";
import { publisherLogin, webLogin, webOrigin } from "./issuer.mjs";
import { publisher, viewer, notice, zone, pairingDigest } from "./clients.mjs";

if (process.env.SAFEKIN_ISOLATED_TRIAL !== "1")
  throw Error("Use the isolated trial verification script.");
let phase = "launch";
let checks = 0;
const step = (label) => {
  phase = label;
  console.log("Checking " + label);
};
function requireThat(pass, label) {
  if (!pass) throw Error("verification: " + label);
  checks++;
}
function expect(response, expected, label) {
  requireThat(
    response.status === expected,
    label + " expected " + expected + " received " + response.status,
  );
  if (expected >= 400) {
    requireThat(
      response.body?.status === expected && response.body?.code && response.body.requestId,
      label + " safe problem details",
    );
  }
  return response.body;
}

const browser = await chromium.launch({ channel: "chrome" });
try {
  step("independent account, mobile credentials and browser session");
  const tokens = await publisherLogin(browser, "wearer");
  const phone = await publisher(tokens);
  const p = await webLogin(browser, "caregiver", { apiOnly: true });
  const parallel = await p.evaluate(async () => {
    const profiles = await Promise.all(
      Array.from({ length: 6 }, () =>
        fetch("/dashboard/api/v1/me", { cache: "no-store" }).then((r) => r.json()),
      ),
    );
    return Promise.all(
      profiles.map((profile) =>
        fetch("/dashboard/api/v1/activity", {
          method: "POST",
          headers: { "X-CSRF-TOKEN": profile.csrfToken },
        }).then((r) => r.status),
      ),
    );
  });
  requireThat(
    parallel.every((status) => status === 204),
    "concurrent first-page CSRF tokens",
  );
  const visitor = await viewer(p);
  const unrelatedPage = await webLogin(browser, "neighbor");
  const other = await viewer(unrelatedPage);
  const cookie = (await p.context().cookies(webOrigin)).find((c) => c.name === "__Host-safekin");
  requireThat(
    cookie?.secure && cookie.httpOnly && cookie.sameSite === "Lax" && cookie.path === "/",
    "session cookie",
  );
  expect(await visitor.raw("/activity", { method: "POST" }), 403, "missing CSRF");
  expect(
    await visitor.raw("/activity", {
      method: "POST",
      headers: { "X-CSRF-TOKEN": other.me.csrfToken },
    }),
    403,
    "another account's CSRF token",
  );
  expect(
    await visitor.call("/activity", "POST", undefined, false),
    204,
    "same session after rejected mutations",
  );
  expect(
    await visitor.raw("/me", { headers: { Authorization: "Bearer wrong-client" } }),
    403,
    "bearer on web",
  );
  expect(await phone.raw("/me", {}, tokens.id_token), 401, "ID token");
  expect(await phone.raw("/me", { headers: { Cookie: "fake=none" } }), 403, "cookie on mobile");
  expect(await phone.raw("/me/devices"), 403, "unregistered publisher");
  expect(await phone.call("/me/devices", "POST", phone.keys), 201, "enroll");
  const initial = await phone.call("/me/upload-policy");
  requireThat(!expect(initial, 200, "initial policy").enabled, "opt-in default");
  expect(await initial.retry(), 403, "reused proof");
  expect(
    await phone.call("/me/upload-policy", "GET", undefined, {}, { target: "/api/v1/me/devices" }),
    403,
    "changed proof target",
  );
  const config = {
    zone,
    summaryDays: 30,
    sampleDays: 0,
    priorDays: 14,
    metrics: ["steps", "sleep"],
    notice,
  };
  const configure = (body, tag = initial.etag) =>
    phone.call("/me/upload-policy", "PUT", body, tag ? { "If-Match": tag } : {});
  expect(await configure(config, null), 428, "missing version");
  expect(await configure(config, '"missing"'), 412, "stale version");
  expect(await configure({ ...config, unknown: 1 }), 400, "unknown field");
  expect(await configure({ ...config, sampleDays: 1 }), 422, "sample opt-in blocked");
  step("strict JSON, content and signed conditional request checks");
  const rawPolicy = (body, type = "application/json") =>
    phone.raw("/me/upload-policy", { method: "PUT", body, headers: { "Content-Type": type } });
  expect(await rawPolicy('{"metrics":[],"metrics":[]}'), 400, "duplicate property");
  expect(await rawPolicy("{}{}"), 400, "trailing document");
  expect(await rawPolicy("[]"), 400, "root array");
  expect(await rawPolicy("{}", "text/plain"), 415, "unrecognized media");
  expect(await rawPolicy(new Uint8Array([123, 34, 255, 34, 58, 49, 125])), 400, "invalid UTF-8");
  expect(await rawPolicy("X".repeat(262145)), 413, "oversized body");
  expect(await configure({ ...config, summaryDays: 1.5 }), 400, "fractional length");
  expect(await configure({ ...config, summaryDays: "30" }), 400, "string length");
  expect(await configure({ ...config, summaryDays: null }), 400, "explicit null");
  expect(await configure({ ...config, metrics: ["steps", "steps"] }), 422, "repeated category");
  expect(await configure({ ...config, zone: "Local/Unknown" }), 422, "unknown reporting zone");
  expect(await configure({ ...config, priorDays: 35 }), 422, "backfill beyond retention");
  expect(
    await phone.call(
      "/me/upload-policy",
      "PUT",
      config,
      { "If-Match": initial.etag },
      { ifMatch: '"other"' },
    ),
    403,
    "unsigned precondition change",
  );
  expect(
    await phone.call(
      "/me/upload-policy",
      "GET",
      undefined,
      {},
      { iat: Math.floor(Date.now() / 1000) - 70 },
    ),
    403,
    "expired proof",
  );
  expect(
    await phone.call("/me/upload-policy", "GET", undefined, {}, { deviceId: randomUUID() }),
    403,
    "changed signed device",
  );
  expect(
    await phone.call("/me/upload-policy", "GET", undefined, {}, { streamId: randomUUID() }),
    403,
    "stream claim on a phone",
  );
  expect(
    await phone.call("/me/upload-policy", "GET", undefined, {}, { iat: "1" }),
    403,
    "wrong proof type",
  );
  expect(
    await phone.call("/me/upload-policy", "GET", undefined, {}, { method: "POST" }),
    403,
    "wrong method",
  );
  expect(
    await phone.call("/me/upload-policy", "GET", undefined, {}, { aud: webOrigin }),
    403,
    "wrong origin",
  );
  expect(
    await phone.call("/me/upload-policy", "GET", undefined, {}, { unreviewed: "x" }),
    403,
    "unexpected proof field",
  );
  const configured = await configure(config);
  const policy = expect(configured, 200, "enable summaries");
  expect(await configure(config), 412, "lost update");
  expect(await phone.call("/me/sample-batches", "POST", {}), 422, "details disabled");
  step("immutable deliveries, rollback, signatures and stale revisions");
  const publish = (batch) => phone.call("/me/summary-batches", "POST", batch);
  const data = (entries) => phone.batch(policy, entries);
  const first = await phone.encrypt(policy, policy.latestDay);
  const earlier = await phone.encrypt(policy, policy.oldestDay);
  const job = data([first.entry]);
  const receipt = expect(await publish(job), 200, "first delivery");
  const replay = expect(await publish(job), 200, "exact retry");
  requireThat(
    receipt.applied === 1 && JSON.stringify(receipt) === JSON.stringify(replay),
    "stable receipt",
  );
  expect(await publish({ ...job, entries: [earlier.entry] }), 409, "changed bytes for ID");
  expect(await publish(data([{ ...first.entry, revision: 4 }])), 422, "altered signed revision");
  expect(await publish(data([first.entry, first.entry])), 422, "duplicate day");
  expect(await publish(data([{ ...first.entry, kind: undefined }])), 422, "missing kind");
  expect(await publish(data([{ ...first.entry, kind: null }])), 400, "null kind");
  expect(
    await publish(data([{ ...first.entry, day: [2026, 3, 7] }])),
    400,
    "alternate date format",
  );
  expect(
    await publish(data([{ ...first.entry, signature: first.entry.signature + "=" }])),
    422,
    "alternate signature encoding",
  );
  const conflict = await phone.encrypt(policy, policy.latestDay, first.entry.recordId);
  expect(
    await publish(data([earlier.entry, conflict.entry])),
    409,
    "equal revision changed ciphertext",
  );
  const retry = expect(await publish(data([earlier.entry])), 200, "rolled-back item");
  requireThat(retry.applied === 1, "whole batch rolled back");
  const corrected = await phone.encrypt(policy, policy.latestDay, first.entry.recordId, 2);
  expect(await publish(data([corrected.entry])), 200, "correction");
  requireThat(
    expect(await publish(data([first.entry])), 200, "stale").stale === 1,
    "stale ignored",
  );
  step("invitation, one-time redemption and independent key comparison");
  const scopes = [
    { metric: "steps", kind: "summary", from: policy.oldestDay, to: policy.latestDay },
  ];
  const offer = {
    scopes,
    expiresAt: new Date(Math.floor(Date.now() / 1000 + 3600) * 1000).toISOString(),
    policyVersion: policy.version,
    notice,
  };
  const invite = expect(await phone.call("/me/invitations", "POST", offer), 201, "invite");
  const list = expect(await phone.call("/me/invitations"), 200, "invitations");
  requireThat(list.length === 1 && !list[0].code, "code only shown at creation");
  const redeem = (v) =>
    v.call("/invitations/redeem", "POST", { code: invite.code, notice, ...v.keys });
  const pending = expect(await redeem(visitor), 201, "redemption");
  expect(await redeem(other), 404, "one-time redemption");
  const grantPath = "/me/grants/" + pending.grantId;
  const readPath = "/grants/" + pending.grantId;
  const filters = new URLSearchParams(scopes[0]).toString();
  const path = (kind, query = filters) => readPath + "/" + kind + "?" + query;
  expect(await visitor.call(path("records")), 404, "pending grant");
  const review = expect(await phone.call(grantPath), 200, "owner review");
  requireThat(
    (await pairingDigest(review)) === (await pairingDigest(pending)),
    "matching endpoints",
  );
  const confirm = {
    version: review.version,
    recipientId: visitor.me.accountId,
    deviceId: visitor.keys.deviceId,
    pairingDigest: await pairingDigest(pending),
    notice,
  };
  expect(
    await phone.call(grantPath + "/approve", "POST", {
      ...confirm,
      recipientId: other.me.accountId,
    }),
    409,
    "wrong recipient",
  );
  const active = expect(await phone.call(grantPath + "/approve", "POST", confirm), 200, "approval");
  requireThat(active.state === "active", "active");
  step("scoped reads, page cursors, stream and key delivery");
  expect(await other.call(path("records")), 404, "unrelated browser");
  expect(
    await visitor.call(path("records", filters.replace("steps", "sleep"))),
    404,
    "unapproved metric",
  );
  expect(
    await visitor.call(path("freshness", filters.replace("summary", "samples"))),
    404,
    "unapproved kind",
  );
  expect(await visitor.call(path("records", filters + "&kind=summary")), 400, "ambiguous query");
  const before = expect(await visitor.call(path("freshness")), 200, "refresh");
  requireThat(
    Date.parse(before.recheckBy) > Date.parse(before.checkedAt) &&
      Date.parse(before.recheckBy) - Date.parse(before.checkedAt) <= 60000,
    "display deadline",
  );
  const locked = expect(await visitor.call(path("records")), 200, "encrypted records");
  requireThat(
    locked.items.length === 2 && locked.items.every((r) => r.ciphertext && !r.wrappedKey),
    "no wrap before delivery",
  );
  const page = expect(await visitor.call(path("records", filters + "&limit=1")), 200, "first page");
  const next = path("records", filters + "&limit=1&cursor=" + page.nextCursor);
  const pageTwo = expect(await visitor.call(next), 200, "second page");
  requireThat(
    page.items[0].recordId !== pageTwo.items[0].recordId && !pageTwo.nextCursor,
    "distinct pages",
  );
  requireThat((await visitor.stream(path("events"))) === 200, "authorized stream");
  const deliver = (batch) => phone.call(grantPath + "/key-envelopes", "POST", batch);
  const keys = phone.batch(
    policy,
    [await phone.wrap(active, corrected), await phone.wrap(active, earlier)],
    active,
  );
  const wraps = expect(await deliver(keys), 200, "key delivery");
  requireThat(wraps.applied === 2, "both wraps accepted");
  await p.waitForFunction(() => window.signal.count > 0, null, { timeout: 6000 });
  const updated = expect(await visitor.call(path("freshness")), 200, "after key delivery");
  requireThat(
    updated.marker !== before.marker && updated.latestCoveredDay === before.latestCoveredDay,
    "key refresh does not move coverage",
  );
  expect(await visitor.call(next), 409, "discard old cursor");
  const row = expect(
    await visitor.call(path("records/" + corrected.entry.recordId)),
    200,
    "scoped record",
  );
  const signature = await importJWK(pending.phoneSigning, "ES256");
  await compactVerify(row.signature, signature, { algorithms: ["ES256"] });
  await compactVerify(row.wrapSignature, signature, { algorithms: ["ES256"] });
  const unwrapped = await compactDecrypt(row.wrappedKey, visitor.wrapping.privateKey, {
    keyManagementAlgorithms: ["ECDH-ES"],
    contentEncryptionAlgorithms: ["A256GCM"],
  });
  const clear = await compactDecrypt(row.ciphertext, unwrapped.plaintext, {
    keyManagementAlgorithms: ["dir"],
    contentEncryptionAlgorithms: ["A256GCM"],
  });
  requireThat(
    JSON.parse(new TextDecoder().decode(clear.plaintext)).value === corrected.payload.value,
    "recipient-only decryption",
  );
  await compactDecrypt(row.wrappedKey, other.wrapping.privateKey).then(
    () => requireThat(false, "foreign decryption"),
    () => checks++,
  );
  step("withdrawal, replay, revocation and independent owner recovery");
  expect(await deliver(keys), 200, "key retry");
  const withdrawn = await phone.encrypt(
    policy,
    corrected.entry.day,
    corrected.entry.recordId,
    3,
    "delete",
  );
  expect(await publish(data([withdrawn.entry])), 200, "withdraw day");
  expect(await deliver(keys), 409, "superseded key replay");
  const removed = expect(
    await visitor.call(path("records/" + corrected.entry.recordId)),
    200,
    "signed tombstone",
  );
  requireThat(
    removed.operation === "delete" && !removed.ciphertext && !removed.wrappedKey,
    "no key for deleted record",
  );
  await p.waitForFunction(() => window.signal.count > 1, null, { timeout: 6000 });
  expect(await phone.call(grantPath, "DELETE"), 204, "revoke");
  expect(await phone.call(grantPath, "DELETE"), 204, "repeat withdrawal");
  expect(await deliver(keys), 404, "revoked key replay");
  expect(await visitor.call(path("records")), 404, "revoked grant");
  expect(await visitor.call(path("freshness")), 404, "revoked metadata");
  await p.waitForFunction(() => window.signal.ended, null, { timeout: 6500 });
  requireThat(!(await p.evaluate(() => window.signal.invalid)), "generic events only");
  const shorter = await configure({ ...config, summaryDays: 2, priorDays: 0 }, configured.etag);
  expect(shorter, 200, "shorten");
  const longer = expect(
    await configure({ ...config, summaryDays: 90, priorDays: 0 }, shorter.etag),
    200,
    "lengthen",
  );
  requireThat(longer.oldestDay === shorter.body.oldestDay, "expired history remains excluded");
  expect(await publish(job), 409, "outdated generation or policy version");
  expect(await publish(phone.batch(longer, [earlier.entry])), 422, "no resurrection");
  expect(await phone.call("/me/upload-policy", "DELETE"), 202, "stop publishing");
  expect(await publish(job), 409, "stopped generation");
  expect(await visitor.call("/logout", "POST", undefined, false), 204, "sign out");
  expect(await visitor.raw("/me"), 401, "logged-out session");
  console.log("PASS. " + checks + " family API checks.");
} catch (error) {
  // Do not report login URLs, signed values, opaque account references or recorded request data.
  console.error(
    "Stopped during " +
      phase +
      ". " +
      (error.message?.startsWith("verification: ") ? error.message : error.name),
  );
  process.exitCode = 1;
} finally {
  await browser.close();
}
