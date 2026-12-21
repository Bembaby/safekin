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
const adb = (...args) =>
  execFileSync("adb.exe", ["-s", "emulator-5562", ...args], {
    encoding: "utf8",
    stdio: ["ignore", "pipe", "ignore"],
    windowsHide: true,
    timeout: 15000,
  });
const withdrawal = process.env.SAFEKIN_WITHDRAWAL_TEST ?? "standard";
check(["standard", "retry", "erase"].includes(withdrawal));
const phoneOnly = () =>
  check(
    adb("emu", "avd", "name")
      .trim()
      .split(/[\r\n]+/)[0] === "SafeKinPhone",
  );
phoneOnly();
const apiPort = "tcp:18766";
const hasApiRoute = () => /^\S+\s+tcp:18766\s+tcp:18766\s*$/m.test(adb("reverse", "--list"));
async function interruptPhoneApi(run) {
  phoneOnly();
  check(hasApiRoute());
  adb("reverse", "--remove", apiPort);
  try {
    check(!hasApiRoute());
    // Removing a reverse route stops new connections. A pooled HTTP connection can still work.
    // Let the host expire the phone's last connection without interrupting the caregiver stream.
    execFileSync(
      "powershell.exe",
      [
        "-NoLogo",
        "-NoProfile",
        "-NonInteractive",
        "-Command",
        `
        $ErrorActionPreference = 'Stop'
        $bridge = @(Get-Process -Name adb | Select-Object -ExpandProperty Id)
        for ($i = 0; $i -lt 40; $i++) {
            $active = Get-NetTCPConnection -State Established -RemotePort 18766 -ErrorAction SilentlyContinue |
                Where-Object { $_.RemoteAddress -eq '127.0.0.1' -and $_.OwningProcess -in $bridge }
            if (!$active) {exit 0}
            Start-Sleep -Seconds 2
        }
        exit 1
    `,
      ],
      { stdio: "ignore", windowsHide: true, timeout: 110000 },
    );
    check(!hasApiRoute());
    await run();
  } finally {
    phoneOnly();
    if (!hasApiRoute()) adb("reverse", "--no-rebind", apiPort, apiPort);
    check(hasApiRoute());
  }
}
const read = () => {
  const xml = adb("shell", "-tt", "uiautomator", "dump", "/dev/tty");
  const rows = [];
  for (const tag of xml.matchAll(/<node\s[^>]*?>/gs)) {
    if (!tag[0].includes('package="dev.safekin.publisher"')) continue;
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
const find = async (pattern, scroll = false) => {
  for (let pass = 0; pass < 4; pass++) {
    await settle(500);
    const match = read().find((row) => pattern.test(row.value));
    if (match) return match;
    if (scroll) adb("shell", "input", "swipe", "530", "1780", "530", "510", "390");
  }
  throw Error("Missing sender control " + pattern.source);
};
const tap = async (pattern, scroll = false) => {
  const row = await find(pattern, scroll);
  adb("shell", "input", "tap", String(row.x), String(row.y));
};
// A swipe across a visible keyboard types letters. Close it first, and only when it is showing.
const hideKeyboard = () => {
  if (/mInputShown=true/.test(adb("shell", "dumpsys", "input_method")))
    adb("shell", "input", "keyevent", "KEYCODE_BACK");
};
const browser = await chromium.launch({ channel: "chrome" });
let phase = "emulator sign-in";
function stage(label) {
  phase = label;
  console.log("Checking " + label);
}
function restartSender() {
  phoneOnly();
  adb("shell", "am", "force-stop", "dev.safekin.publisher");
  adb("shell", "am", "start", "-W", "-n", "dev.safekin.publisher/.MainActivity");
}
async function signInPhone(name) {
  await tap(/^Sign in on computer$/);
  await find(/open Sign-In-On-Computer/);
  const p = await browser.newPage();
  try {
    await p.goto("http://127.0.0.1:18882/start");
    await checkPendingReturn();
    await signIn(p, name);
    await p.waitForURL("http://127.0.0.1:18882/authorize**", { timeout: 15000 });
  } finally {
    await p.close();
  }
}
try {
  if (process.env.SAFEKIN_CONTINUE_INVITE !== "1") {
    await signInPhone("wearer");
    stage("Android Keystore enrollment");
    await tap(/^Create invitation$/, true);
  }
  stage("Android invitation and independent browser");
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
  stage("matching phone and browser pairing context");
  await tap(/^Check for request$/, true);
  const comparison = (await find(/^(?:[A-Za-z0-9_-]{4} ){10}[A-Za-z0-9_-]{3}$/)).value;
  check(digest === comparison.replace(/\s/g, ""));
  // Each side confirms with the code the other one displayed.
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
  const first = await page.locator("tbody tr:first-child td").textContent();
  check(first.endsWith(" steps"));
  await button("Sleep sessions").click();
  await page.waitForFunction(() =>
    document.querySelector("tbody tr:first-child td")?.textContent?.includes("recorded sessions"),
  );
  await button("Steps").click();
  await page.waitForFunction(
    (old) => document.querySelector("tbody tr:first-child td")?.textContent === old,
    first,
  );
  stage("Android correction and deletion");
  await tap(/^Correct latest steps day$/, true);
  await find(/^Correction pending for steps/, true);
  if (withdrawal === "standard") {
    stage("pending encrypted correction with the phone disconnected");
    await interruptPhoneApi(async () => {
      await tap(/^Send pending update$/, true);
      await find(/^Delivery pending\. Reconnect/);
      check((await page.locator("tbody tr:first-child td").textContent()) === first);
    });
    stage("original account and explicit retry after Android process death");
    restartSender();
    await find(/^Sign in as wearer$/);
    check(
      !read().some((row) =>
        /Correction pending|Send pending update|Create invitation/.test(row.value),
      ),
    );
    await signInPhone("relative");
    await find(/^The person, keys or dates changed/);
    check(
      !read().some((row) =>
        /Check current sharing|Send pending update|Create invitation/.test(row.value),
      ),
    );
    await signInPhone("wearer");
    await tap(/^Check current sharing$/, true);
    await find(/^Correction pending for steps/, true);
    await button("Check now").click();
    await page.waitForFunction(
      (old) => document.querySelector("tbody tr:first-child td")?.textContent === old,
      first,
    );
  }
  await tap(/^Send pending update$/, true);
  await find(/encrypted daily summaries delivered/);
  await page.waitForFunction((old) => {
    const current = document.querySelector("tbody tr:first-child td")?.textContent;
    return current?.endsWith(" steps") && current !== old;
  }, first);
  await tap(/^Withdraw latest steps day$/, true);
  await find(/^Removal pending for steps/, true);
  await tap(/^Send pending update$/, true);
  await find(/encrypted daily summaries delivered/);
  await page.getByText("Day withdrawn", { exact: true }).waitFor({ state: "attached" });
  await page.locator("details:not([open]) summary").click();
  await page.getByText("Day withdrawn", { exact: true }).waitFor({ state: "visible" });
  if (withdrawal === "erase") {
    stage("completed progress after Android process death");
    restartSender();
    await signInPhone("wearer");
    await tap(/^Check current sharing$/, true);
    await find(/encrypted daily summaries delivered/);
    check(!read().some((row) => /Retry delivery|Send pending update/.test(row.value)));
  }
  if (withdrawal === "retry") {
    stage("giving withdrawal priority over a queued correction");
    await tap(/^Correct latest steps day$/, true);
    await find(/^Correction pending for steps/, true);
  }
  const erasing = withdrawal === "erase";
  stage(erasing ? "Android stop and remove records" : "Android revocation");
  const stream = await page.getByRole("heading", { name: "Checking for changes" }).isVisible();
  await tap(erasing ? /^Stop and remove records$/ : /^Revoke caregiver access$/, true);
  if (withdrawal === "retry") {
    stage("pending withdrawal while the phone is disconnected");
    await interruptPhoneApi(async () => {
      await tap(/^Confirm withdrawal$/);
      await find(/^Withdrawal pending$/);
      await find(/^Pending\. Your caregiver may still have access\. Check the connection/);
      check(
        !read().some((row) => /Correct latest|Withdraw latest|Approve and publish/.test(row.value)),
      );
      stage("caregiver access before the pending request arrives");
      const checkAccess = page.waitForResponse((response) =>
        new URL(response.url()).pathname.endsWith("/freshness"),
      );
      await button("Check now").click();
      check((await checkAccess).status() === 200);
      await page.getByText("Day withdrawn", { exact: true }).waitFor({ state: "attached" });
      check((await page.locator("tbody tr").count()) > 1);
    });
    stage("recovery of the pending withdrawal after Android process death");
    restartSender();
    await find(/^Withdrawal pending$/);
    await find(/^Sign in with the original wearer account/);
    check(
      !read().some((row) =>
        /Retry caregiver|Create invitation|Approve and publish/.test(row.value),
      ),
    );
    stage("rejecting an unrelated identity during withdrawal recovery");
    await signInPhone("relative");
    await find(/^Pending\. Sign in with the original wearer account/);
    check(
      !read().some((row) =>
        /Retry caregiver|Create invitation|Approve and publish/.test(row.value),
      ),
    );
    stage("sign-in by the original wearer");
    await signInPhone("wearer");
    await find(/^Withdrawal pending$/);
    stage("retry of the same withdrawal after reconnecting");
    await tap(/^Retry caregiver withdrawal$/, true);
  }
  stage("Android withdrawal confirmation");
  await tap(/^Confirm withdrawal$/);
  stage(erasing ? "phone receipt for live record removal" : "phone receipt of revocation");
  await find(/Sharing has ended/);
  stage(stream ? "live browser revocation" : "periodic browser revocation");
  await page.getByRole("heading", { name: "This view is closed" }).waitFor({
    timeout: stream ? 12000 : 37000,
  });
  check((await page.locator("table").count()) === 0);
  console.log("The caregiver view cleared the table after withdrawal.");
  stage("caregiver sign-out");
  await button("Sign out").click();
  await page.getByRole("link", { name: "Sign in as a caregiver" }).waitFor();
  console.log(
    `PASS. Emulator enrollment, matching pins, both summaries, changes and withdrawal (${withdrawal}).`,
  );
} catch (e) {
  // Only a fixed control pattern is printed. Codes and readings never reach a log.
  const control = /^Missing sender control /.test(e.message) ? " " + e.message : "";
  console.error("Emulator test stopped during " + phase + " (" + e.name + ")." + control);
  process.exitCode = 1;
} finally {
  await browser.close();
}
