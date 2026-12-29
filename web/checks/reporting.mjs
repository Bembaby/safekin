// Run against the packaged Compose server. Read both disposable codes from a pipe, never argv.
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import assert from "node:assert/strict";
import { isDeepStrictEqual } from "node:util";
import { chromium, expect } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";

const codes = readFileSync(0, "utf8").trim();
if (!/^[\w-]{64}$/.test(codes)) throw new Error("Supply the two Compose access codes on stdin.");
const url = "http://127.0.0.1:18770/";

// Use the original walkthrough as a reference, independent of the Python parser and SQL.
async function checkWindows(code) {
  const fixture = new URL("../../contracts/fixtures/visit.json", import.meta.url);
  const week = JSON.parse(readFileSync(fixture, "utf8")).steps.slice(-7);
  const cases = { week, zero: week.map((value) => value ?? 0), empty: week.map(() => null) };
  const dates = week.map((_, i) => "2026-12-0" + (i + 1));
  assert.equal(dates.length, 7);
  for (const [id, values] of Object.entries(cases)) {
    for (let first = 0; first < dates.length; first++) {
      for (let last = first; last < dates.length; last++) {
        const range = dates.slice(first, last + 1);
        const days = range.map((date, i) => ({ date, steps: values[first + i] }));
        const missing = days.filter((day) => day.steps === null).map((day) => day.date);
        const sorted = days
          .map((day) => day.steps)
          .filter((n) => n !== null)
          .sort((a, b) => a - b);
        const n = sorted.length;
        const median =
          n >= 2 && 10 * n >= 7 * range.length
            ? (sorted[Math.floor((n - 1) / 2)] + sorted[Math.floor(n / 2)]) / 2
            : null;
        const query = new URLSearchParams({ start: dates[first], end: dates[last], check: "true" });
        const path = `v1/exports/${id}/report?${query}`;
        const response = await fetch(new URL(path, url), {
          headers: { Authorization: "Bearer " + code },
          redirect: "error",
          signal: AbortSignal.timeout(8000),
        });
        assert.equal(response.status, 200, path);
        const report = await response.json();
        assert(
          isDeepStrictEqual(report.days, days) &&
            isDeepStrictEqual(report.missingDates, missing) &&
            report.recordedDays === n &&
            report.medianSteps === median &&
            report.check === "verified",
          path,
        );
      }
    }
  }
  console.log("All 84 date ranges matched the independent calculation.");
}

const browser = await chromium.launch();
const review = process.argv.includes("--screenshots");
const errors = [];
let scans = 0;
try {
  const context = await browser.newContext({
    colorScheme: "light",
    viewport: { width: 1280, height: 900 },
  });
  const page = await context.newPage();
  page.setDefaultTimeout(8000);
  page.on("pageerror", () => errors.push("Page error"));
  page.on("console", (message) => {
    if (/content security policy/i.test(message.text())) errors.push("Content policy violation");
  });
  await page.route("**/*", async (route) => {
    const request = route.request();
    const target = new URL(request.url());
    const api = target.pathname.startsWith("/v1/exports");
    if (
      target.origin !== new URL(url).origin ||
      request.method() !== "GET" ||
      (!api && target.pathname !== "/" && !target.pathname.startsWith("/assets/")) ||
      (!api && request.headers().authorization) ||
      request.headers().cookie ||
      [codes.slice(0, 32), codes.slice(32)].some((code) => request.url().includes(code))
    ) {
      errors.push("Unexpected request");
      await route.abort();
    } else await route.continue();
  });
  const button = (name) => page.getByRole("button", { name });
  const median = page.locator(".figures strong").first();
  const readings = page.getByRole("list", { name: "Steps by day" }).getByRole("listitem");
  async function open(code) {
    const input = page.getByLabel("Local access code");
    await expect(input).toBeVisible();
    try {
      await input.fill(code);
    } catch {
      throw new Error("Access code entry failed.");
    }
    await input.press("Enter");
  }
  async function scan() {
    await page.evaluate(() => document.fonts.ready);
    assert(
      await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1),
      "Page overflow",
    );
    const result = await new AxeBuilder({ page }).analyze();
    assert.deepEqual(
      result.violations.map((v) => [v.id, v.nodes.map((n) => n.target)]),
      [],
    );
    scans++;
  }
  async function capture(name) {
    if (!review) return;
    await page.mouse.move(0, 0);
    await page.evaluate(() => document.fonts.ready);
    await page.screenshot({
      path: fileURLToPath(new URL("../../docs/verification/" + name + ".png", import.meta.url)),
      fullPage: true,
    });
  }

  const home = await page.goto(url);
  assert.equal(home.status(), 200);
  assert.equal(home.headers()["cache-control"], "no-store");
  assert.match(home.headers()["content-security-policy"], /frame-ancestors 'none'/);
  await expect(page.getByRole("heading", { name: "Review a fictional week" })).toBeVisible();
  await scan();
  await open("wrong");
  await expect(page.getByRole("alert")).toContainText("didn’t match");
  await open(codes.slice(32));
  await expect(page.getByRole("alert")).toContainText("access is restricted");
  await expect(median).toHaveCount(0);
  await scan();
  await button("Close examples").click();
  await open(codes.slice(0, 32));
  await expect(median).toHaveText("3,900");
  await expect(readings).toHaveCount(7);
  await expect(readings.nth(3)).toContainText("Missing");
  await expect(readings.nth(6)).toContainText("3,800");
  await scan();
  await capture("visit-week");
  await button(/Recorded zero/).press("Enter");
  await expect(median).toHaveText("3,800");
  await expect(readings.nth(3).locator(".amount")).toHaveText("0");
  await button("Check summary").click();
  await expect(page.getByText("Facts match")).toBeVisible();
  await page.getByLabel("Color theme").selectOption("Dark");
  await page.setViewportSize({ width: 390, height: 844 });
  await scan();
  await capture("visit-zero");
  await button("Change dates").click();
  await page.getByLabel("First day").selectOption("2026-12-04");
  await page.getByLabel("Last day").selectOption("2026-12-03");
  await button("Show days").click();
  await expect(page.getByRole("alert")).toContainText("on or after");
  await page.getByLabel("Last day").selectOption("2026-12-04");
  await button("Show days").click();
  await expect(readings).toHaveCount(1);
  await expect(median).toHaveText("Withheld");
  await expect(readings.first()).toContainText("Dec 4");
  await button(/No readings/).click();
  await expect(page.getByText(/No totals were reported/)).toBeVisible();
  await page.setViewportSize({ width: 320, height: 800 });
  await scan();
  await button(/Duplicate day/).click();
  await expect(page.getByText(/Two totals for December 1/)).toBeVisible();
  await expect(readings).toHaveCount(0);
  await scan();
  await page.setViewportSize({ width: 768, height: 1000 });
  await page.emulateMedia({ forcedColors: "active", reducedMotion: "reduce" });
  await page.evaluate(() => {
    document.documentElement.style.fontSize = "200%";
  });
  await button(/Original week/).click();
  await expect(readings).toHaveCount(1);
  await expect(readings.first()).toContainText("Missing");
  await scan();
  await page.emulateMedia({ forcedColors: "none" });
  await page.evaluate(() => {
    document.documentElement.style.fontSize = "";
  });
  await page.setViewportSize({ width: 1280, height: 900 });
  await page.getByLabel("Color theme").selectOption("Light");
  await page.route("**/zero/report?*", (route) => route.abort(), { times: 1 });
  await button(/Recorded zero/).click();
  await expect(page.getByRole("alert")).toContainText("Couldn’t verify");
  await expect(readings).toHaveCount(0);
  await button("Try again").click();
  await expect(readings.first().locator(".amount")).toHaveText("0");
  await button("Close examples").click();
  await expect(readings).toHaveCount(0);
  assert.equal(await page.evaluate(() => localStorage.length + sessionStorage.length), 0);
  assert.deepEqual(await context.cookies(), []);
  await page.reload();
  await expect(page.getByLabel("Local access code")).toBeVisible();
  assert.deepEqual(errors, []);
  await checkWindows(codes.slice(0, 32));
  console.log(`Reporting workflow passed, including ${scans} automated accessibility scans.`);
} finally {
  await browser.close();
}
