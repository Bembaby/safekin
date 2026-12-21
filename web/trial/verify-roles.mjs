import { chromium } from "@playwright/test";
import { publisherLogin, webLogin } from "./issuer.mjs";
import { notice, pairingDigest, publisher, viewer, zone } from "./clients.mjs";

if (process.env.SAFEKIN_ISOLATED_TRIAL !== "1")
  throw Error("Use the isolated verification script.");
let count = 0;
let task = "open test clients";
const stage = (name) => {
  task = name;
  console.log("Checking " + name);
};
const verify = (ok, name) => {
  if (!ok) throw Error("verification: " + name);
  count++;
};
function expect(reply, status, label) {
  verify(reply.status === status, label + " expected " + status + " received " + reply.status);
  if (status >= 400)
    verify(
      reply.body?.status === status && !!reply.body.code && !!reply.body.requestId,
      label + " concealed problem",
    );
  return reply.body;
}
const browser = await chromium.launch({ channel: "chrome" });
const browserAccount = async (name) => viewer(await webLogin(browser, name, { apiOnly: true }));
async function sender(name) {
  const phone = await publisher(await publisherLogin(browser, name));
  expect(await phone.call("/me/devices", "POST", phone.keys), 201, "phone registration");
  const initial = await phone.call("/me/upload-policy");
  expect(initial, 200, "initial consent");
  const request = {
    zone,
    summaryDays: 14,
    priorDays: 14,
    sampleDays: 0,
    metrics: ["steps", "sleep"],
    notice,
  };
  const updated = await phone.call("/me/upload-policy", "PUT", request, {
    "If-Match": initial.etag,
  });
  const policy = expect(updated, 200, "phone publishing policy");
  const scope = { metric: "steps", kind: "summary", from: policy.oldestDay, to: policy.latestDay };
  const info = await phone.encrypt(policy, policy.latestDay);
  const data = phone.batch(policy, [info.entry]);
  expect(await phone.call("/me/summary-batches", "POST", data), 200, "publish test revision");
  const invite = async () => {
    const offer = {
      scopes: [scope],
      expiresAt: new Date((Math.floor(Date.now() / 1000) + 3600) * 1000).toISOString(),
      policyVersion: policy.version,
      notice,
    };
    return expect(await phone.call("/me/invitations", "POST", offer), 201, "new invitation");
  };
  return { phone, policy, scope, info, data, invite };
}
const redeem = (person, invite) =>
  person.call("/invitations/redeem", "POST", { code: invite.code, notice, ...person.keys });
const endpoint = (link, scope = link.scope) =>
  "/grants/" + link.grant.grantId + "/records?" + new URLSearchParams(scope);
async function connect(from, to) {
  const pending = expect(await redeem(to, await from.invite()), 201, "redeem own request");
  const ownerPath = "/me/grants/" + pending.grantId;
  const owner = expect(await from.phone.call(ownerPath), 200, "owner sees pending grant");
  const digest = await pairingDigest(owner);
  verify(digest === (await pairingDigest(pending)), "keys pinned by both accounts");
  const consent = {
    version: owner.version,
    recipientId: to.me.accountId,
    deviceId: to.keys.deviceId,
    pairingDigest: digest,
    notice,
  };
  const response = await from.phone.call(ownerPath + "/approve", "POST", consent);
  const grant = expect(response, 200, "owner approves");
  const wrap = from.phone.batch(from.policy, [await from.phone.wrap(grant, from.info)], grant);
  expect(await from.phone.call(ownerPath + "/key-envelopes", "POST", wrap), 200, "key delivery");
  const link = { grant, ownerPath, tag: response.etag, scope: from.scope, wrap };
  const own = expect(await to.call(endpoint(link)), 200, "read authorized summary");
  verify(
    own.items.length === 1 &&
      own.items[0].recordId === from.info.entry.recordId &&
      !!own.items[0].wrappedKey,
    "correct owner's key",
  );
  return link;
}
try {
  stage("two unrelated active families");
  const one = await sender("wearer");
  const a = await browserAccount("caregiver");
  const first = await connect(one, a);
  const two = await sender("relative");
  const b = await browserAccount("neighbor");
  const second = await connect(two, b);
  expect(await b.call(endpoint(first)), 404, "authorized browser outside its approved family");
  expect(await a.call(endpoint(second)), 404, "other authorized family stays isolated");
  expect(await one.phone.call(second.ownerPath), 404, "cannot inspect another wearer's grant");
  expect(
    await two.phone.call(first.ownerPath, "DELETE"),
    204,
    "opaque unrelated deletion response",
  );
  expect(await a.call(endpoint(first)), 200, "cross-family deletion had no effect");
  expect(
    await a.call("/owner/grants/" + second.grant.grantId, "DELETE", undefined, false),
    204,
    "unrelated web recovery",
  );
  expect(await b.call(endpoint(second)), 200, "unrelated recovery had no effect");
  stage("scope changes, stale approvals and replaced keys");
  const narrow = {
    scopes: [{ ...first.scope, from: first.scope.to }],
    expiresAt: first.grant.expiresAt,
    notice,
  };
  const restrict = (body, tag) =>
    one.phone.call(first.ownerPath, "PUT", body, tag ? { "If-Match": tag } : {});
  expect(await restrict(narrow), 428, "version required when restricting");
  expect(await restrict(narrow, second.tag), 412, "version from another grant");
  expect(
    await restrict({ ...narrow, scopes: [{ ...first.scope, metric: "sleep" }] }, first.tag),
    422,
    "metric expansion denied",
  );
  const reduced = await restrict(narrow, first.tag);
  const grant = expect(reduced, 200, "shorter range");
  verify(grant.version === first.grant.version + 1, "new approval version");
  expect(await restrict(narrow, first.tag), 412, "old scope version");
  expect(
    await restrict({ ...narrow, scopes: [first.scope] }, reduced.etag),
    422,
    "scope restoration requires new approval",
  );
  expect(await a.call(endpoint(first)), 404, "prior date interval denied");
  const selected = endpoint(first, narrow.scopes[0]);
  const now = expect(await a.call(selected), 200, "latest day permitted");
  verify(now.items.length === 1 && !now.items[0].wrappedKey, "prior key revoked on narrowing");
  expect(
    await one.phone.call(first.ownerPath + "/key-envelopes", "POST", first.wrap),
    404,
    "no old grant replay",
  );
  const next = one.phone.batch(one.policy, [await one.phone.wrap(grant, one.info)], grant);
  expect(
    await one.phone.call(first.ownerPath + "/key-envelopes", "POST", next),
    200,
    "release key for narrowed grant",
  );
  verify(
    !!expect(await a.call(selected), 200, "narrowed scope read").items[0].wrappedKey,
    "new key arrived",
  );
  stage("single-use invitation under simultaneous requests");
  expect(await one.phone.call(first.ownerPath, "DELETE"), 204, "release directed pair");
  const shared = await one.invite();
  const competitors = await Promise.all([redeem(a, shared), redeem(b, shared)]);
  verify(competitors.filter((r) => r.status === 201).length === 1, "one redemption wins");
  expect(
    competitors.find((r) => r.status !== 201),
    404,
    "other redemption concealed",
  );
  const pending = competitors.find((r) => r.status === 201).body;
  expect(
    await one.phone.call("/me/grants/" + pending.grantId, "DELETE"),
    204,
    "reject winning request",
  );
  const cancelled = await one.invite();
  expect(
    await one.phone.call("/me/invitations/" + cancelled.invitationId, "DELETE"),
    204,
    "cancel open invitation",
  );
  expect(await redeem(a, cancelled), 404, "cancelled invitation");
  stage("disabling a browser without disrupting an unrelated grant");
  expect(
    await b.call("/owner/devices/" + b.keys.deviceId, "DELETE", undefined, false),
    204,
    "disable own browser",
  );
  expect(await b.raw("/me"), 401, "invalidated browser session");
  expect(await two.phone.call(second.ownerPath), 404, "disabled binding ended its grant");
  const remaining = await connect(one, a);
  expect(await a.call(endpoint(remaining)), 200, "other browser still works");
  stage("independent roles and web owner recovery");
  const wearer = await browserAccount("wearer");
  stage("reverse-direction phone authentication");
  const back = await sender("caregiver");
  verify(
    wearer.me.accountId === one.phone.ownerId && back.phone.ownerId === a.me.accountId,
    "same subjects across different roles",
  );
  const self = await one.invite();
  expect(await redeem(wearer, self), 404, "self invitation");
  expect(
    await one.phone.call("/me/invitations/" + self.invitationId, "DELETE"),
    204,
    "clear unused code",
  );
  stage("opposite directions and removal");
  const reverse = await connect(back, wearer);
  expect(
    await wearer.call("/owner/grants/" + remaining.grant.grantId, "DELETE", undefined, false),
    204,
    "owner recovery revocation",
  );
  expect(await a.call(endpoint(remaining)), 404, "outgoing access ended");
  expect(await wearer.call(endpoint(reverse)), 200, "opposite direction preserved");
  expect(
    await wearer.call("/owner/upload-policy", "DELETE", undefined, false),
    202,
    "web stops publishing",
  );
  expect(
    await one.phone.call("/me/summary-batches", "POST", one.data),
    409,
    "stopped phone generation",
  );
  expect(
    await wearer.call(endpoint(reverse)),
    200,
    "incoming permission survives stopped publishing",
  );
  expect(await wearer.call("/owner/account", "DELETE", undefined, false), 202, "close account");
  expect(await wearer.raw("/me"), 401, "account cannot resume");
  expect(await one.phone.raw("/me"), 401, "old account token denied");
  expect(await back.phone.call(reverse.ownerPath), 404, "other direction ended");
  expect(
    await back.phone.call("/me/summary-batches", "POST", back.data),
    200,
    "other owner retains personal publishing",
  );
  console.log("PASS. " + count + " checks across four test identities.");
} catch (error) {
  console.error(
    "Stopped during " +
      task +
      ". " +
      (error.message?.startsWith("verification: ") ? error.message : error.name),
  );
  process.exitCode = 1;
} finally {
  await browser.close();
}
