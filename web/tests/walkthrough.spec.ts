import { test, expect } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
test.beforeEach(async ({ page }) => {
  await page.goto("/");
});

test("walk through offline reports without a server request", async ({ page, context }) => {
  const api: string[] = [];
  page.on("request", (r) => {
    if (r.url().includes("/lab/")) api.push(r.url());
  });
  await context.setOffline(true);
  await expect(page.getByText("-25%")).toBeVisible();
  await page.getByLabel("Step example").selectOption("3");
  await expect(page.getByText("Withheld")).toBeVisible();
  await page.getByLabel("Step example").selectOption("2");
  await expect(page.getByText("3,800", { exact: true }).last()).toBeVisible();
  await page.getByText("Try watch mark").click();
  await page.getByText("Mark this moment").click();
  await page.getByText("Simulate receipt").click();
  await page.getByText("Open journal").click();
  await page.getByText(/122\/76/).click();
  await page.getByText("Review for visit").click();
  await expect(page.getByText(/122\/76/)).toHaveCount(0);
  await page.getByRole("checkbox").check();
  await page.getByText("Enter Visit Mode").click();
  await expect(page.getByText(/122\/76/)).toBeVisible();
  await expect(page.getByText(/Moment marked/)).toBeVisible();
  await page.getByText("Exit Visit Mode").click();
  expect(api).toEqual([]);
});
test("encrypt, reload authorization, clear on failure and withdraw", async ({ page, context }) => {
  await page.getByText("Try family sharing").click();
  const upload = page.waitForRequest((r) => r.method() === "POST");
  await page.getByText("Grant steps access").click();
  const body = (await upload).postDataJSON();
  expect(Object.keys(body).sort()).toEqual(["ciphertext", "deliveryId", "metric"]);
  expect(body.ciphertext.split(".")).toHaveLength(5);
  await page.getByText("Open caregiver view").click();
  await expect(page.getByText("3,800 steps", { exact: true })).toBeVisible();
  await context.setOffline(true);
  await expect(page.getByText(/Protected view cleared/)).toBeVisible();
  await expect(page.getByText("3,800 steps")).toHaveCount(0);
  await context.setOffline(false);
  await page.getByText("Back to owner controls").click();
  await page.getByText("Withdraw access").click();
  await expect(page.getByText(/Access withdrawn/)).toBeVisible();
});
test("keep a failed withdrawal pending and retry when connected", async ({ page, context }) => {
  await page.getByText("Try family sharing").click();
  await page.getByRole("radio", { name: "Sleep" }).check();
  await page.getByText("Grant sleep access").click();
  await page.getByText("Open caregiver view").click();
  await expect(page.getByText("7h 7m", { exact: true }).first()).toBeVisible();
  await expect(page.getByText(/3,800 steps/)).toHaveCount(0);
  await page.getByText("Back to owner controls").click();
  await context.setOffline(true);
  await page.getByText("Withdraw access").click();
  await expect(page.getByText(/Pending. Your caregiver may still have access/)).toBeVisible();
  await context.setOffline(false);
  await page.getByText("Withdraw access").click();
  await expect(page.getByText(/Access withdrawn/)).toBeVisible();
});

test("discard ciphertext after client integrity verification fails", async ({ page }) => {
  await page.getByText("Try family sharing").click();
  await page.getByText("Grant steps access").click();
  await page.route("**/lab/v1/grants/*", async (route) => {
    const response = await route.fetch();
    const body = await response.json();
    const parts = body.ciphertext.split(".");
    parts[3] = (parts[3][0] === "A" ? "B" : "A") + parts[3].slice(1);
    await route.fulfill({
      response,
      json: { ...body, ciphertext: parts.join(".") },
    });
  });
  await page.getByText("Open caregiver view").click();
  await expect(page.getByText(/Protected view cleared/)).toBeVisible();
  await expect(page.getByText("3,800 steps")).toHaveCount(0);
});

test("small screen reflow and automated accessibility smoke test", async ({ page }) => {
  for (const [width, colorScheme] of [
    [1400, "light"],
    [320, "light"],
    [1280, "dark"],
    [320, "dark"],
  ] as const) {
    await page.emulateMedia({ colorScheme });
    await page.setViewportSize({ width, height: 950 });
    for (const name of ["Home", "History", "Journal", "Reports", "Settings", "Watch", "Family"]) {
      await page.getByRole("navigation").getByText(name, { exact: true }).click();
      expect(
        await page.evaluate(() => document.documentElement.scrollWidth),
        name,
      ).toBeLessThanOrEqual(width);
      const result = await new AxeBuilder({ page })
        .withTags(["wcag2a", "wcag2aa", "wcag21aa", "wcag22aa"])
        .analyze();
      expect(
        result.violations.map((v) => [v.id, v.nodes.map((n) => n.target)]),
        name,
      ).toEqual([]);
    }
  }
});

test("show only a temporary request reference during a service outage", async ({ page }) => {
  const ref = "00000000-0000-4000-8000-000000000001";
  const marker = "fictional-private-message";
  await page.setViewportSize({ width: 320, height: 710 });
  let failing = true;
  await page.route("**/dashboard/api/v1/me", (route) =>
    route.fulfill({
      status: failing ? 503 : 401,
      headers: { "Cache-Control": "private, no-store", "Content-Type": "application/problem+json" },
      body: JSON.stringify({
        status: 503,
        type: "urn:safekin:temporarily_unavailable",
        code: "temporarily_unavailable",
        requestId: ref,
        title: marker,
      }),
    }),
  );
  await page.goto("/family");
  await expect(page.getByRole("alert")).toContainText(ref);
  await expect(page.locator("body")).not.toContainText(marker);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(
    true,
  );
  expect(
    await page.evaluate(() =>
      JSON.stringify([location.href, localStorage, sessionStorage, document.cookie]),
    ),
  ).not.toContain(ref);
  failing = false;
  await page.getByRole("button", { name: "Reconnect" }).click();
  await expect(page.getByRole("link", { name: "Sign in as a caregiver" })).toBeVisible();
  await expect(page.locator("body")).not.toContainText(ref);
});
