import { chromium } from "@playwright/test";
import { createInterface } from "node:readline";
import { randomBytes } from "node:crypto";
import { join } from "node:path";
import AxeBuilder from "@axe-core/playwright";
const hosted = process.env.SAFEKIN_HOSTED_CHECK === "1";
const { desktopSignIn, issuer, signIn, webOrigin } = hosted
  ? await import("./staging-issuer.mjs")
  : await import("./issuer.mjs");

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
if (
  hosted === (process.env.SAFEKIN_ISOLATED_TRIAL === "1") ||
  process.stdout.isTTY ||
  process.stdin.isTTY
)
  throw Error("Use the trial test runner");
const browser = await chromium.launch({ channel: "chrome" });
let phase = "sign in";
try {
  await desktopSignIn(browser, await read());
  const caregiver = await browser.newContext();
  const p = await caregiver.newPage();
  p.setDefaultTimeout(12000);
  phase = "open caregiver welcome";
  await p.goto(webOrigin + "/family");
  phase = "choose caregiver sign-in";
  await p.getByRole("link", { name: "Sign in as a caregiver" }).click();
  phase = "caregiver password and one-time code";
  await signIn(p, "caregiver");
  phase = "caregiver redirect";
  await p.waitForURL(webOrigin + "/family", { timeout: 18000 });
  const phrase = randomBytes(22).toString("base64url");
  const button = (name) => p.getByRole("button", { name, exact: true });
  const heading = (name) => p.getByRole("heading", { name, exact: true });
  const nav = (name) => p.getByRole("link", { name, exact: true });
  const checkClosed = async () => {
    // Check the DOM too. Merely hiding an old chart or table leaves records behind.
    check(!(await p.locator('table, [role="region"][aria-label*="chart,"]').count()));
    check(!(await p.getByRole("group", { name: "Measurement" }).count()));
    check(!(await p.getByRole("combobox", { name: "Period" }).count()));
  };
  const errors = [];
  const scans = [];
  p.on("pageerror", (e) => errors.push(e.name));
  p.on("response", (r) => {
    if (r.status() >= 400 && r.url().includes("/dashboard/api/"))
      console.error("Viewer HTTP " + r.status());
  });
  const stage = (label) => {
    phase = label;
    console.error("Viewer " + phase);
  };
  const snapshot = async (name) => {
    if (!hosted && process.env.SAFEKIN_UI_REVIEW === "1" && process.env.LOCALAPPDATA) {
      await p.screenshot({
        path: join(process.env.LOCALAPPDATA, "SafeKin", "run", "viewer-" + name + ".png"),
        fullPage: true,
        animations: "disabled",
        mask: [p.locator("code"), p.locator("input[type=password]"), p.locator("svg[role=img]")],
      });
    }
  };
  const checkTextSize = async (name) => {
    const initial = p.viewportSize();
    try {
      for (const [width, scale] of [
        [320, 1],
        [390, 2],
        [1280, 2],
      ]) {
        await p.setViewportSize({ width, height: 800 });
        const layout = await p.evaluate((factor) => {
          const root = document.documentElement;
          root.style.fontSize = factor * 100 + "%";
          const targets = [...document.querySelectorAll("button, a[href], summary")];
          const clipped = targets.filter(
            (element) =>
              element.offsetWidth > 1 &&
              element.offsetHeight > 1 &&
              (element.scrollWidth > element.clientWidth + 1 ||
                element.scrollHeight > element.clientHeight + 1),
          );
          // Never return text, node identifiers, images or credentials from a signed-in page.
          return {
            scaled: parseFloat(getComputedStyle(root).fontSize) === factor * 16,
            excess: Math.max(0, root.scrollWidth - window.innerWidth),
            clips: clipped.length,
          };
        }, scale);
        if (!layout.scaled || layout.excess || layout.clips) {
          console.error("Reflow", name, width, scale, layout.excess, layout.clips);
          scans.push(name);
        }
      }
    } finally {
      await p.evaluate(() => document.documentElement.style.removeProperty("font-size"));
      await p.setViewportSize(initial);
    }
  };
  const audit = async (name) => {
    const r = await new AxeBuilder({ page: p })
      .withTags(["wcag2a", "wcag2aa", "wcag21aa", "wcag22aa"])
      .analyze();
    if (r.violations.length) {
      for (const v of r.violations) {
        console.error(
          "Accessibility " +
            name +
            " " +
            v.id +
            " " +
            v.nodes
              .map((n) => n.target.join(" "))
              .slice(0, 3)
              .join(", "),
        );
      }
      scans.push(name);
    }
    check(await p.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth));
    if (name !== "phone") await checkTextSize(name);
  };
  stage("new unlock phrase");
  await heading("Protect this browser").waitFor();
  await snapshot("protect");
  await audit("protect");
  await p.getByLabel("Unlock phrase", { exact: true }).fill(phrase);
  await p.getByLabel("Confirm phrase").fill(phrase);
  await button("Create unlock phrase").click();
  stage("one-time invitation");
  await heading("Join with an invitation").waitFor();
  await snapshot("people");
  await p.getByLabel("Invitation code").fill(await read());
  await button("Review invitation").click();
  stage("pairing comparison");
  await heading("Compare both screens").waitFor();
  const digest = (await p.locator("code").innerText()).replace(/\s/g, "");
  check(/^[A-Za-z0-9_-]{43}$/.test(digest));
  await audit("compare");
  // Each side confirms with the code the other one displayed.
  signal(digest);
  const senderCode = await read();
  check(/^[A-Za-z0-9_-]{43}$/.test(senderCode));
  await p.getByLabel("Code on the sender").fill(senderCode.replace(/[A-Za-z]/, "0"));
  await button("Confirm pairing").click();
  await p.getByText("does not equal this browser's code").waitFor();
  await p.getByLabel("Code on the sender").fill(senderCode.replace(/(.{4})/g, "$1 "));
  await button("Confirm pairing").click();
  await heading("Waiting for wearer approval").waitFor();
  signal("paired");
  stage("approved device");
  check((await read()) === "ready");
  stage("opening the approved overview");
  const pages = /\/dashboard\/api\/v1\/grants\/[^/]+\/records\?/;
  // Capture the signed fixture in memory. Chrome may delay requestfinished while the
  // event stream is open. Pass the original response through before checking the UI.
  let firstPage;
  await p.route(
    pages,
    async (route) => {
      const url = new URL(route.request().url());
      check(url.origin === webOrigin && route.request().method() === "GET");
      check(url.searchParams.get("metric") === "steps");
      const response = await route.fetch({ maxRedirects: 0, timeout: 12000 });
      check(response.status() === 200);
      firstPage = await response.json();
      await route.fulfill({ response });
    },
    { times: 1 },
  );
  await Promise.all([
    heading("Latest step total").waitFor({ timeout: 25000 }),
    p.locator("table").waitFor({ state: "attached", timeout: 25000 }),
    button("Open overview").click(),
  ]);
  stage("verified steps");
  check((await p.locator("table tbody tr").count()) === 7);
  const value = p.locator("table tbody tr:first-child td");
  const first = await value.textContent();
  check(first.endsWith(" steps"));
  stage("reading the completed records response");
  const beforeChange = firstPage.items
    .filter((item) => item.metric === "steps" && item.operation === "upsert")
    .sort((a, b) => a.day.localeCompare(b.day))
    .at(-1);
  stage("checking the signed step record for the reload exercise");
  check(beforeChange?.signature && beforeChange?.wrappedKey);
  await p.setViewportSize({ width: 1440, height: 980 });
  await snapshot("overview");
  await audit("overview");
  const theme = p.getByRole("combobox", { name: "Theme" });
  await theme.selectOption("Dark");
  await p.locator('html[data-scheme="Dark"]').waitFor();
  await snapshot("overview-dark");
  await audit("dark overview");
  await theme.selectOption("System");
  await p.locator('html[data-scheme="System"]').waitFor();
  await p.emulateMedia({ forcedColors: "active", reducedMotion: "reduce" });
  await audit("high contrast overview");
  await p.emulateMedia({ forcedColors: null, reducedMotion: null });
  await p.setViewportSize({ width: 390, height: 844 });
  await snapshot("phone");
  await audit("phone");
  stage("daily chart keyboard and table agreement");
  const chart = p.getByRole("region", { name: /^Daily steps chart,/ });
  await chart.hover();
  check(
    await chart.evaluate(
      (plot) => plot.closest("section").querySelector('[aria-live="polite"]')?.textContent === "",
    ),
  );
  await chart.focus();
  for (const [key, row] of [
    ["End", 0],
    ["ArrowLeft", 1],
    ["Home", 6],
    ["ArrowRight", 5],
    ["Escape", -1],
  ]) {
    await chart.press(key);
    // Keep comparisons inside the page. No dates or readings go into test logs.
    check(
      await chart.evaluate((plot, index) => {
        const panel = plot.closest("section");
        const reading = panel.querySelector('[aria-live="polite"]')?.textContent;
        if (index === -1) return reading === "";
        const day = panel.querySelectorAll("tbody tr")[index];
        return (
          reading?.includes(day.querySelector("th").textContent) &&
          reading.endsWith(day.querySelector("td").textContent)
        );
      }, row),
    );
  }
  await p.setViewportSize({ width: 1100, height: 900 });
  await button("Sleep sessions").click();
  stage("verified sleep");
  await p.waitForFunction(() =>
    document.querySelector("tbody tr td")?.textContent?.includes("recorded sessions"),
  );
  await snapshot("sleep");
  stage("history range");
  await nav("History").click();
  await p.waitForFunction(() => document.querySelectorAll("tbody tr").length === 14);
  stage("custom selection");
  await p.getByRole("combobox", { name: "Period", exact: true }).selectOption("Custom");
  await p
    .getByLabel("From", { exact: true })
    .fill(await p.getByLabel("To", { exact: true }).inputValue());
  await p.waitForFunction(() => document.querySelectorAll("tbody tr").length === 1);
  stage("14 days");
  await p.getByRole("combobox", { name: "Period", exact: true }).selectOption("14 days");
  await p.waitForFunction(() => document.querySelectorAll("tbody tr").length === 14);
  await p.getByRole("combobox", { name: "Theme" }).selectOption("Dark");
  stage("history audit");
  await snapshot("history");
  await audit("history");
  await p.getByRole("combobox", { name: "Theme" }).selectOption("Light");
  stage("live correction");
  await p.getByText("Checking for changes", { exact: true }).waitFor();
  if (hosted && process.env.SAFEKIN_STAGING_SOAK === "1") {
    stage("independent sessions and cache separation");
    const { verifyIsolation } = await import("./staging-issuer.mjs");
    await verifyIsolation(browser, p);
    stage("freshness beyond the edge timeout");
    const started = Date.now();
    let reconnects = 0;
    let checks = 0;
    const observe = (r) => {
      const url = new URL(r.url());
      if (url.origin !== webOrigin || r.status() !== 200) return false;
      if (url.pathname.endsWith("/events")) reconnects++;
      if (!url.pathname.endsWith("/freshness")) return false;
      checks++;
      return Date.now() - started > 125000;
    };
    await p.waitForResponse(observe, { timeout: 164000 });
    await p.getByText("Checking for changes", { exact: true }).waitFor();
    check(checks >= 4 && (await p.locator("table tbody tr").count()) === 14);
    console.error(
      "Verified a live view beyond 125 seconds. Freshness checks",
      checks,
      "stream reconnects",
      reconnects,
    );
  }
  signal("correct");
  check((await read()) === "revised");
  await p.waitForFunction(
    (old) => {
      const shown = document.querySelector("tbody tr td")?.textContent;
      return shown?.endsWith(" steps") && shown !== old;
    },
    first,
    { timeout: 8000 },
  );
  stage("signed withdrawal");
  signal("remove");
  check((await read()) === "removed");
  await p.getByText("Day withdrawn", { exact: true }).waitFor({ timeout: 8000 });
  check(!(await p.getByText(first, { exact: true }).count()));
  stage("lock and reopen");
  await button("Lock").click();
  await heading("Unlock family view").waitFor();
  await checkClosed();
  await p.reload();
  await heading("Unlock family view").waitFor();
  check((await theme.inputValue()) === "Light");
  check((await p.locator("html").getAttribute("data-scheme")) === "Light");
  await p.getByLabel("Unlock phrase", { exact: true }).fill(phrase + "wrong");
  await button("Unlock browser").click();
  await p.getByRole("alert").waitFor();
  await p.getByLabel("Unlock phrase", { exact: true }).fill(phrase);
  await button("Unlock browser").click();
  stage("rejecting an earlier signed revision after a full reload");
  let replayed = false;
  await p.route(pages, async (route) => {
    const response = await route.fetch();
    const page = await response.json();
    page.items = page.items.map((item) => {
      if (
        item.recordId !== beforeChange.recordId ||
        item.operation !== "delete" ||
        item.revision <= beforeChange.revision
      )
        return item;
      replayed = true;
      return beforeChange;
    });
    await route.fulfill({ response, json: page });
  });
  await button("View summaries").click();
  await p.locator("table").waitFor({ state: "attached" });
  await p.getByText(/Unable to verify one or more days/).waitFor();
  check(replayed && (await value.textContent()) === "Unable to verify");
  check(!(await p.getByText(first, { exact: true }).count()));
  await p.unroute(pages);
  stage("suspension and session return");
  await p.evaluate(() =>
    window.dispatchEvent(new PageTransitionEvent("pagehide", { persisted: true })),
  );
  await heading("Family view locked").waitFor();
  await checkClosed();
  await p.evaluate(() =>
    window.dispatchEvent(new PageTransitionEvent("pageshow", { persisted: true })),
  );
  await heading("Unlock family view").waitFor();
  await p.getByLabel("Unlock phrase", { exact: true }).fill(phrase);
  await button("Unlock browser").click();
  stage("polling after stream interruption");
  const hints = /\/dashboard\/api\/v1\/grants\/[^/]+\/events\?/;
  const freshness = /\/dashboard\/api\/v1\/grants\/[^/]+\/freshness\?/;
  const unavailable = (route) =>
    route.fulfill({
      status: 503,
      contentType: "application/problem+json",
      headers: { "Retry-After": "60" },
      json: {},
    });
  await p.route(hints, unavailable);
  let dropReads = false;
  await p.route(freshness, async (route) => {
    if (dropReads) return unavailable(route);
    const response = await route.fetch();
    const time = await response.json();
    time.recheckBy = new Date(Date.parse(time.checkedAt) + 4800).toISOString();
    await route.fulfill({ response, json: time });
  });
  await button("View summaries").click();
  await heading("Checking periodically").waitFor();
  await p.locator("table").waitFor({ state: "attached" });
  dropReads = true;
  await button("Check now").click();
  await heading("Connection interrupted").waitFor();
  await heading("This view is closed").waitFor({ timeout: 8000 });
  await checkClosed();
  await p.unroute(freshness);
  await p.unroute(hints);
  await button("Back to family").click();
  stage("mismatched record context");
  await p.route(pages, async (route) => {
    const response = await route.fetch();
    const page = await response.json();
    page.items[0].metric = "sleep";
    await route.fulfill({ response, json: page });
  });
  await button("View summaries").click();
  await heading("This view is closed").waitFor({ timeout: 8000 });
  await checkClosed();
  await p.getByText(/Unable to verify the shared records/).waitFor();
  await p.unroute(pages);
  await button("Back to family").click();
  await button("View summaries").click();
  await p.locator("table").waitFor({ state: "attached" });
  stage("revocation");
  signal("revoke");
  check((await read()) === "revoked");
  await heading("This view is closed").waitFor({ timeout: 8000 });
  await checkClosed();
  check(await p.evaluate(() => document.activeElement?.textContent === "This view is closed"));
  await snapshot("revoked");
  await nav("Account").click();
  await heading("Your devices").waitFor();
  await audit("account");
  stage("a second sign-in asks for credentials");
  // The provider session from the first sign-in is still open here. It must not be enough.
  const again = await p.context().newPage();
  await again.goto(webOrigin + "/dashboard/oidc/authorization/keycloak");
  // A re-authentication form can show the known user without the name field. Both ask for the password.
  await again.locator("#password").waitFor();
  await again.close();
  stage("cross-tab logout");
  const other = await p.context().newPage();
  await other.goto(webOrigin + "/family");
  await other.getByRole("heading", { name: "Unlock family view" }).waitFor();
  await button("Sign out").click();
  await other.getByRole("link", { name: "Sign in as a caregiver" }).waitFor();
  await p.getByRole("link", { name: "Sign in as a caregiver" }).waitFor();
  stage("sign-out ends the provider session");
  // Without a forced prompt the provider would skip the form for a session that is still open.
  const provider = await p.context().newPage();
  await provider.goto(
    issuer +
      "/protocol/openid-connect/auth?" +
      new URLSearchParams({
        client_id: "safekin-web",
        redirect_uri: webOrigin + "/dashboard/oidc/callback",
        response_type: "code",
        scope: "openid",
        state: randomBytes(16).toString("base64url"),
        code_challenge: randomBytes(32).toString("base64url"),
        code_challenge_method: "S256",
      }),
  );
  await provider.locator("#password").waitFor();
  check(provider.url().startsWith(issuer + "/"));
  await provider.close();
  check(!errors.length && !scans.length);
  signal("done");
} catch (error) {
  const viewer = browser
    .contexts()
    .flatMap((c) => c.pages())
    .find((p) => p.url() === webOrigin + "/family");
  if (viewer)
    console.error(
      "Visible headings",
      await viewer.locator("h1, h2").count(),
      "Rows",
      await viewer.locator("tbody tr").count(),
      "Ended",
      await viewer.getByText("This view is closed", { exact: true }).count(),
    );
  console.error("UI check stopped during " + phase + " (" + error.name + ").");
  process.exitCode = 1;
} finally {
  await browser.close();
  process.stdin.destroy();
}
