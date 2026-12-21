// The Health Connect sender on the dedicated emulator, end to end. Fictional writer records only.
import { execFileSync } from "node:child_process";
import { randomBytes } from "node:crypto";
import { setTimeout as settle } from "node:timers/promises";
import { chromium } from "@playwright/test";
import { checkPendingReturn, signIn, webLogin } from "./issuer.mjs";

const check = (value) => {
  if (!value) throw Error("Verification failed");
};
if (process.env.SAFEKIN_ISOLATED_TRIAL !== "1")
  throw Error("Use the isolated verification script.");
const sender = "dev.safekin.publisher.health";
const writer = "dev.safekin.testwriter";
const adb = (...args) =>
  execFileSync("adb.exe", ["-s", "emulator-5562", ...args], {
    encoding: "utf8",
    stdio: ["ignore", "pipe", "ignore"],
    windowsHide: true,
    timeout: 20000,
  });
const phoneOnly = () =>
  check(
    adb("emu", "avd", "name")
      .trim()
      .split(/[\r\n]+/)[0] === "SafeKinPhone" &&
      adb("shell", "getprop", "ro.kernel.qemu").trim() === "1",
  );
phoneOnly();
const read = (app) => {
  const xml = adb("shell", "-tt", "uiautomator", "dump", "/dev/tty");
  const rows = [];
  for (const tag of xml.matchAll(/<node\s[^>]*?>/gs)) {
    if (!tag[0].includes(`package="${app}"`)) continue;
    const value = /\btext="([^"]+)"/.exec(tag[0])?.[1];
    const bounds = /bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/.exec(tag[0]);
    if (value && bounds)
      rows.push({
        value,
        x: (Number(bounds[1]) + Number(bounds[3])) >> 1,
        y: (Number(bounds[2]) + Number(bounds[4])) >> 1,
      });
  }
  if (!rows.length) throw Error("Unexpected emulator screen");
  return rows;
};
const find = async (pattern, scroll = false, app = sender) => {
  for (let pass = 0; pass < 8; pass++) {
    await settle(500);
    const match = read(app).find((row) => pattern.test(row.value));
    if (match) return match;
    if (scroll) adb("shell", "input", "swipe", "530", "1780", "530", "810", "390");
  }
  throw Error("Missing control " + pattern.source);
};
const tap = async (pattern, scroll = false, app = sender) => {
  const row = await find(pattern, scroll, app);
  adb("shell", "input", "tap", String(row.x), String(row.y));
};
// The search only moves down the screen. Return to the first control before looking above.
const top = async () => {
  for (let pass = 0; pass < 3; pass++)
    adb("shell", "input", "swipe", "530", "810", "530", "1780", "200");
  await settle(500);
};
const open = (component) => adb("shell", "am", "start", "-W", "-n", component);
async function write(buttonLabel, result) {
  phoneOnly();
  open(writer + "/.WriterActivity");
  await tap(buttonLabel, true, writer);
  await find(result, true, writer);
  open(sender + "/dev.safekin.publisher.MainActivity");
}
// A swipe across a visible keyboard types letters. Close it first, and only when it is showing.
const hideKeyboard = () => {
  if (/mInputShown=true/.test(adb("shell", "dumpsys", "input_method")))
    adb("shell", "input", "keyevent", "KEYCODE_BACK");
};
const browser = await chromium.launch({ channel: "chrome" });
let phase = "emulator permissions";
function stage(label) {
  phase = label;
  console.log("Checking " + label);
}
try {
  // The dedicated emulator holds only writer records. A person grants these in the walkthrough.
  for (const name of ["WRITE_STEPS", "WRITE_HEART_RATE", "WRITE_SLEEP"])
    adb("shell", "pm", "grant", writer, "android.permission.health." + name);
  for (const name of ["READ_STEPS", "READ_SLEEP"])
    adb("shell", "pm", "grant", sender, "android.permission.health." + name);
  stage("fictional records in Health Connect");
  await write(/^Insert examples$/, /^Inserted 3 examples$/);
  stage("emulator sign-in");
  await tap(/^Sign in on computer$/);
  await find(/open Sign-In-On-Computer/);
  const wearer = await browser.newPage();
  try {
    await wearer.goto("http://127.0.0.1:18882/start");
    await checkPendingReturn();
    await signIn(wearer, "wearer");
    await wearer.waitForURL("http://127.0.0.1:18882/authorize**", { timeout: 15000 });
  } finally {
    await wearer.close();
  }
  stage("no invitation before the days are reviewed");
  await tap(/^7 days$/, true);
  // The invitation control is shown but must do nothing until the days are listed.
  await tap(/^Create invitation$/, true);
  await settle(1500);
  check(!read(sender).some((row) => /^[A-Za-z0-9_-]{43}$/.test(row.value)));
  await top();
  await tap(/^Read phone records$/, true);
  await find(/^Days that would be sent$/, true);
  const yesterday = (await find(/\. 3,210 steps\b/, true)).value;
  check(/7 h 0 min sleep|Sleep: no usable value/.test(yesterday));
  check(read(sender).some((row) => /Steps: no usable value/.test(row.value)));
  stage("changing the choice requires another review");
  await top();
  await tap(/^14 days$/, true);
  await settle(500);
  check(!read(sender).some((row) => /^Days that would be sent$/.test(row.value)));
  check(!read(sender).some((row) => /\b3,210 steps\b/.test(row.value)));
  await tap(/^Create invitation$/, true);
  await settle(1500);
  check(!read(sender).some((row) => /^[A-Za-z0-9_-]{43}$/.test(row.value)));
  await top();
  await tap(/^7 days$/, true);
  await find(/^Days that would be sent$/, true);
  stage("Android invitation and independent browser");
  await tap(/^Create invitation$/, true);
  const code = (await find(/^[A-Za-z0-9_-]{43}$/)).value;
  const page = await webLogin(browser, "caregiver");
  const button = (name) => page.getByRole("button", { name, exact: true });
  const phrase = randomBytes(22).toString("base64url");
  await page.getByLabel("Unlock phrase", { exact: true }).fill(phrase);
  await page.getByLabel("Confirm phrase").fill(phrase);
  await button("Create unlock phrase").click();
  await page.getByLabel("Invitation code").fill(code);
  await button("Review invitation").click();
  const digest = (await page.locator("code").innerText()).replace(/\s/g, "");
  check(digest.length === 43);
  stage("each side entering the other side's pairing code");
  await tap(/^Check for request$/, true);
  const comparison = (await find(/^(?:[A-Za-z0-9_-]{4} ){10}[A-Za-z0-9_-]{3}$/)).value;
  check(digest === comparison.replace(/\s/g, ""));
  await page.getByLabel("Code on the sender").fill(comparison);
  await button("Confirm pairing").click();
  await page.getByRole("heading", { name: "Waiting for wearer approval" }).waitFor();
  await tap(/^Code on the caregiver screen$/, true);
  adb("shell", "input", "text", digest);
  hideKeyboard();
  await find(/^43 of 43 characters$/, true);
  await tap(/^I checked the person/, true);
  stage("approved phone transmission");
  await tap(/^Approve and publish$/, true);
  await find(/encrypted daily summaries delivered/);
  await button("Open overview").click({ timeout: 18000 });
  await page.locator("table").waitFor({ state: "attached" });
  await page.getByText("3,210 steps").first().waitFor({ state: "attached" });
  console.log("The caregiver browser decrypted the emulator's Health Connect total.");
  stage("a changed Health Connect record becomes a correction");
  await write(/^Correct example$/, /^Corrected test records$/);
  await tap(/^Send current steps for latest day$/, true);
  await find(/^Correction pending for steps/, true);
  await tap(/^Send pending update$/, true);
  await find(/encrypted daily summaries delivered/);
  await page.getByText("4,570 steps").first().waitFor({ state: "attached" });
  check((await page.getByText("3,210 steps").count()) === 0);
  stage("Android revocation");
  await tap(/^Revoke caregiver access$/, true);
  await tap(/^Confirm withdrawal$/);
  await find(/Sharing has ended/);
  await page.getByRole("heading", { name: "This view is closed" }).waitFor({ timeout: 37000 });
  check((await page.locator("table").count()) === 0);
  await button("Sign out").click();
  await page.getByRole("link", { name: "Sign in as a caregiver" }).waitFor();
  stage("restoring the writer examples");
  await write(/^Insert examples$/, /^Inserted 3 examples$/);
  console.log(
    "PASS. Reviewed emulator Health Connect days, two-way pairing codes, correction and revocation.",
  );
} catch (e) {
  // Only a fixed control pattern is printed. Codes and readings never reach a log.
  const control = /^Missing control /.test(e.message) ? " " + e.message : "";
  console.error("Health sender test stopped during " + phase + " (" + e.name + ")." + control);
  process.exitCode = 1;
} finally {
  await browser.close();
}
