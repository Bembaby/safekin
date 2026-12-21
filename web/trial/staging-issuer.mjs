// Run only with :publisher:verifyStaging. QA has separate accounts from the manual trial.
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";

export const webOrigin = "https://safekin-staging.vercel.app";
const origin = "https://gateway-staging-3eaea18d.up.railway.app";
export const issuer = origin + "/realms/safekin";
const callback = "http://127.0.0.1:18882";

function account(role) {
  if (
    process.env.SAFEKIN_HOSTED_CHECK !== "1" ||
    !["wearer", "caregiver", "observer"].includes(role)
  )
    throw Error("Expected a staging QA role");
  const run = process.env.SAFEKIN_QA_ROUND;
  if (!run || !/^[2-7]$/.test(run)) throw Error("Select an unused fictional QA sender");
  const name = role === "wearer" ? "qa-demo-" + run : role === "observer" ? "neighbor" : "relative";
  const data = execFileSync(
    "powershell.exe",
    [
      "-NoProfile",
      "-NonInteractive",
      "-Command",
      "$ErrorActionPreference='Stop'; . ..\\infra\\staging\\TestAccounts.ps1; Get-SafeKinStagingIdentity " +
        name +
        " | ConvertTo-Json -Compress",
    ],
    {
      cwd: fileURLToPath(new URL("..", import.meta.url)),
      encoding: "utf8",
      windowsHide: true,
      stdio: ["ignore", "pipe", "ignore"],
    },
  );
  return JSON.parse(data);
}

async function verifyForm(page, selector) {
  if (new URL(page.url()).origin !== origin) throw Error("Unexpected staging host");
  const url = new URL(await page.locator(selector).getAttribute("action"));
  if (url.origin !== origin || url.pathname !== "/realms/safekin/login-actions/authenticate")
    throw Error("Unexpected staging form");
}

export async function signIn(page, role) {
  await page.locator("#username").waitFor({ timeout: 18000 });
  await verifyForm(page, "form#kc-form-login");
  const { name, secret } = account(role);
  await page.fill("#username", name);
  await page.fill("#password", secret);
  await page.click("#kc-login");
  await page.locator("#otp").waitFor({ timeout: 18000 });
  await verifyForm(page, "form#kc-otp-login-form");
  await page.fill("#otp", account(role).code);
  await page.click("#kc-login");
}

export async function desktopSignIn(browser, entry) {
  if (entry !== callback + "/start") throw Error("Unexpected sender URL");
  const context = await browser.newContext();
  try {
    const page = await context.newPage();
    await page.goto(entry);
    const address = new URL(page.url());
    if (address.origin + address.pathname !== issuer + "/protocol/openid-connect/auth")
      throw Error("Unexpected staging issuer");
    await signIn(page, "wearer");
    await page.waitForURL(callback + "/authorize?**", { timeout: 18000 });
  } finally {
    await context.close();
  }
}

// Exercise two independent signed-in profiles through the exact same Vercel URLs.
// Compare inside the test without logging any cookie, response body or account identifier.
export async function verifyIsolation(browser, viewer) {
  const context = await browser.newContext();
  try {
    const other = await context.newPage();
    await other.goto(webOrigin + "/dashboard/oidc/authorization/keycloak");
    const before = (await context.cookies(webOrigin)).find((c) => c.name === "__Host-safekin");
    await signIn(other, "observer");
    await other.waitForURL(webOrigin + "/family");
    const after = (await context.cookies(webOrigin)).find((c) => c.name === "__Host-safekin");
    if (
      !before ||
      !after ||
      after.value === before.value ||
      !after.secure ||
      !after.httpOnly ||
      after.path !== "/" ||
      after.sameSite !== "Lax" ||
      after.domain !== new URL(webOrigin).hostname
    )
      throw Error("Session rotation or scope was unexpected");
    const profile = (page) =>
      page.evaluate(async () => {
        const get = async (name) => {
          const r = await fetch("/dashboard/api/v1/" + name, { redirect: "error" });
          const policy = r.headers.get("cache-control") ?? "";
          if (
            r.status !== 200 ||
            !policy.includes("no-store") ||
            !policy.includes("private") ||
            r.headers.get("x-vercel-cache") === "HIT"
          )
            throw Error("Unexpected session caching");
          return r.json();
        };
        const me = await get("me");
        const grants = await get("grants");
        return { account: me.accountId, active: grants.filter((g) => g.state === "active").length };
      });
    const first = await profile(viewer);
    const second = await profile(other);
    const last = await profile(viewer);
    if (
      !first.account ||
      !second.account ||
      first.account === second.account ||
      first.account !== last.account ||
      first.active < 1 ||
      second.active !== 0 ||
      first.active !== last.active
    )
      throw Error("Profiles were not isolated");
    await other.getByRole("button", { name: "Sign out", exact: true }).click();
    await other.getByRole("link", { name: "Sign in as a caregiver" }).waitFor();
  } finally {
    await context.close();
  }
}
