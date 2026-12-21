import { chromium } from "@playwright/test";
import { createInterface } from "node:readline";
import { compactDecrypt, compactVerify, importJWK } from "jose";
import { desktopSignIn, webLogin } from "./issuer.mjs";
import { viewer, status, pairingDigest, notice } from "./clients.mjs";

// stdout is a private pipe back to the parent test JVM. The only human-readable feedback is on stderr.
const lines = createInterface({ input: process.stdin })[Symbol.asyncIterator]();
const read = async () => {
  const value = await lines.next();
  if (value.done) throw Error();
  return value.value;
};
const signal = (label) => process.stdout.write(label + "\n");
const check = (value) => {
  if (!value) throw Error();
};
if (process.env.SAFEKIN_ISOLATED_TRIAL !== "1" || process.stdout.isTTY || process.stdin.isTTY)
  throw Error("Use the trial test runner");
const browser = await chromium.launch({ channel: "chrome" });
let phase = "sign in";
try {
  await desktopSignIn(browser, await read());
  phase = "invitation";
  const p = await webLogin(browser, "caregiver");
  const v = await viewer(p);
  const code = await read();
  const pending = status(
    await v.call("/invitations/redeem", "POST", { ...v.keys, code, notice }),
    201,
    "redemption",
  );
  const signing = await importJWK(pending.phoneSigning, "ES256");
  const digest = await pairingDigest(pending);
  signal(digest);
  // The sender answers with the code it computed. Both must be the same before approval.
  check((await read()) === digest);
  signal("paired");
  phase = "dual metric delivery";
  check((await read()) === "ready");
  async function readDay(metric) {
    const selected = pending.scopes.find((s) => s.metric === metric);
    const path = "/grants/" + pending.grantId + "/records?" + new URLSearchParams(selected);
    const page = status(await v.call(path), 200, "delivery");
    check(page.items.length >= 7);
    const entry = page.items.at(-1);
    await compactVerify(entry.signature, signing, { algorithms: ["ES256"] });
    if (entry.operation === "delete")
      return { revision: entry.revision, deleted: !entry.ciphertext && !entry.wrappedKey };
    await compactVerify(entry.wrapSignature, signing, { algorithms: ["ES256"] });
    const cek = await compactDecrypt(entry.wrappedKey, v.wrapping.privateKey, {
      keyManagementAlgorithms: ["ECDH-ES"],
      contentEncryptionAlgorithms: ["A256GCM"],
    });
    const plain = await compactDecrypt(entry.ciphertext, cek.plaintext, {
      keyManagementAlgorithms: ["dir"],
      contentEncryptionAlgorithms: ["A256GCM"],
    });
    const data = JSON.parse(new TextDecoder().decode(plain.plaintext));
    check(data.source === "synthetic" && data.calculation === "trial-v1");
    check(data.unit === (metric === "steps" ? "steps" : "seconds"));
    return { revision: entry.revision, value: data.value };
  }
  const steps = await readDay("steps");
  const sleep = await readDay("sleep");
  check(steps.revision === 1 && sleep.revision === 1);
  phase = "correction";
  signal("correct");
  check((await read()) === "revised");
  const next = await readDay("steps");
  check(next.revision === 2 && next.value !== steps.value);
  phase = "signed withdrawal";
  signal("remove");
  check((await read()) === "removed");
  const removed = await readDay("steps");
  check(
    removed.revision === 3 && removed.deleted && (await readDay("sleep")).value === sleep.value,
  );
  phase = "revocation";
  signal("revoke");
  check((await read()) === "revoked");
  check(status(await v.raw("/grants"), 200, "revocation").length === 0);
  signal("done");
} catch (error) {
  console.error("Browser check stopped during " + phase + " (" + error.name + ").");
  process.exitCode = 1;
} finally {
  await browser.close();
  process.stdin.destroy();
}
