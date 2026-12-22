import { test, expect, type Page, type Locator } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";

async function enlargeText(page: Page) {
  const size = await page.evaluate(() => {
    const root = document.documentElement;
    const previous = parseFloat(getComputedStyle(root).fontSize);
    root.style.fontSize = "200%";
    return parseFloat(getComputedStyle(root).fontSize) / previous;
  });
  expect(size).toBe(2);
}

async function fits(page: Page, name: string) {
  const layout = await page.evaluate(() => {
    const controls = Array.from(document.querySelectorAll<HTMLElement>("button, a[href]"));
    return {
      excess: Math.max(0, document.documentElement.scrollWidth - window.innerWidth),
      croppedIcons: Array.from(
        document.querySelectorAll<SVGElement>(".symbol svg, .logo svg"),
      ).filter((icon) => {
        const parent = icon.parentElement!.getBoundingClientRect();
        const child = icon.getBoundingClientRect();
        return (
          child.left < parent.left ||
          child.right > parent.right ||
          child.top < parent.top ||
          child.bottom > parent.bottom
        );
      }).length,
      clipped: controls
        .filter((node) => node.offsetWidth > 1 && node.offsetHeight > 1)
        .filter(
          (node) =>
            node.scrollWidth > node.clientWidth + 1 || node.scrollHeight > node.clientHeight + 1,
        )
        .map((node) => node.tagName),
    };
  });
  expect.soft(layout, name).toEqual({ excess: 0, croppedIcons: 0, clipped: [] });
}

async function reach(page: Page, target: Locator) {
  // Reach the control from the page's actual focus position. Do not focus it programmatically.
  for (let i = 0; i < 16; i++) {
    if (await target.evaluate((node) => node === document.activeElement)) break;
    await page.keyboard.press("Tab");
  }
  await expect(target).toBeFocused();
  await expect(target).toBeInViewport({ ratio: 0.8 });
  expect(
    await target.evaluate((node) => {
      const { left, width, top, height } = node.getBoundingClientRect();
      const at = document.elementFromPoint(left + width / 2, top + height / 2);
      const style = getComputedStyle(node);
      return (
        node.contains(at) && style.outlineStyle !== "none" && parseFloat(style.outlineWidth) >= 2
      );
    }),
  ).toBe(true);
}

test("a keyboard user can prepare and exit a visit with doubled text", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 730 });
  await page.goto("/");
  await expect(page.getByRole("main")).toBeFocused();
  await enlargeText(page);
  const activate = async (name: string) => {
    const button = page.getByRole("button", { name, exact: true });
    await reach(page, button);
    await page.keyboard.press("Enter");
  };
  await activate("Prepare report");
  await expect(page.getByRole("heading", { name: "Visit report", exact: true })).toBeInViewport({
    ratio: 1,
  });
  await expect(page.getByRole("main")).toBeFocused();
  await expect(page.getByRole("checkbox")).not.toBeChecked();
  await activate("Enter Visit Mode");
  await expect(page.getByRole("heading", { name: "Visit Mode" })).toBeInViewport();
  await expect(page.getByRole("navigation")).toHaveCount(0);
  await fits(page, "visit");
  await activate("Exit Visit Mode");
  await expect(page.getByRole("main")).toBeFocused();
  await expect(page.getByRole("heading", { name: "Choose what to show" })).toBeVisible();
});

test("the lab and signed-out caregiver view reflow with doubled text", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 780 });
  await page.goto("/");
  await enlargeText(page);
  for (const width of [320, 390, 1280]) {
    await page.setViewportSize({ width, height: 780 });
    for (const name of ["Home", "History", "Journal", "Reports", "Settings", "Watch", "Family"]) {
      await page.getByRole("navigation").getByText(name, { exact: true }).click();
      await fits(page, name + " at " + width);
      if (name === "Home") {
        const picker = page.getByLabel("Step example");
        const shortestGap = await picker.evaluate((node) => {
          const select = node as HTMLSelectElement;
          const style = getComputedStyle(select);
          const context = document.createElement("canvas").getContext("2d")!;
          context.font = style.font;
          const available =
            select.clientWidth - parseFloat(style.paddingLeft) - parseFloat(style.paddingRight);
          return Math.min(
            ...Array.from(
              select.options,
              (option) => available - context.measureText(option.text).width,
            ),
          );
        });
        expect(shortestGap).toBeGreaterThanOrEqual(20);
      }
    }
  }
  await page.route("**/dashboard/api/v1/me", (route) => route.fulfill({ status: 401 }));
  await page.goto("/family");
  const login = page.getByRole("link", { name: "Sign in as a caregiver" });
  await expect(login).toBeVisible();
  await enlargeText(page);
  for (const width of [320, 390, 1280]) {
    await page.setViewportSize({ width, height: 780 });
    await fits(page, "family sign in at " + width);
  }
  await reach(page, login);
});

test("phone navigation and the browser bar follow the walkthrough display settings", async ({
  page,
}) => {
  await page.emulateMedia({ colorScheme: "light", reducedMotion: "reduce" });
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/");
  const phone = page.getByRole("group", { name: "Phone app" });
  await expect(phone.getByRole("button")).toHaveCount(5);
  const lines = await phone
    .getByRole("button")
    .evaluateAll(
      (buttons) =>
        new Set(buttons.map((button) => Math.round(button.getBoundingClientRect().top))).size,
    );
  expect(lines).toBe(1);
  await phone.getByRole("button", { name: "Settings" }).click();
  const theme = page.getByRole("combobox", { name: "Theme" });
  const colors = page.locator('meta[name="theme-color"]');
  const readColors = () =>
    colors.evaluateAll((items) => items.map((item) => item.getAttribute("content")));
  for (const [preference, expected] of [
    ["Dark", ["#20242c", "#20242c"]],
    ["Light", ["#ffe34d", "#ffe34d"]],
    ["System", ["#ffe34d", "#20242c"]],
  ] as const) {
    await theme.selectOption(preference);
    await expect.poll(readColors).toEqual(expected);
  }
  await page.getByRole("checkbox", { name: "Larger text" }).check();
  await enlargeText(page);
  await page.setViewportSize({ width: 320, height: 800 });
  for (const name of ["Settings", "Home", "History", "Journal", "Reports", "Watch", "Family"]) {
    await page.getByRole("navigation").getByText(name, { exact: true }).click();
    await fits(page, name + " at 320 with doubled text and Larger text");
    const brokenWords = await page.getByRole("main").evaluate((content) => {
      // A button can fit its bounds while a word inside breaks across lines.
      const walker = document.createTreeWalker(content, NodeFilter.SHOW_TEXT);
      const splits: string[] = [];
      const range = document.createRange();
      for (let node = walker.nextNode(); node; node = walker.nextNode()) {
        const label = node.parentElement;
        if (!label?.closest("button, .route, .delivery") || label.closest(".sr, svg")) continue;
        for (const word of (node.textContent ?? "").matchAll(/[A-Za-z]{4,}/g)) {
          range.setStart(node, word.index);
          range.setEnd(node, word.index + word[0].length);
          const lines = new Set(Array.from(range.getClientRects(), (rect) => Math.round(rect.y)));
          if (lines.size > 1) splits.push(word[0]);
        }
      }
      return splits;
    });
    expect.soft(brokenWords, name + " control and timeline labels").toEqual([]);
  }
});

test("the daily chart and table distinguish a missing day from zero steps", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/");
  const day = page.getByRole("slider", { name: "Inspect daily steps" });
  await expect(day).toHaveAttribute("aria-valuetext", /Dec 7, 3,800 steps/);
  await page.locator(".chart .plot").hover({ position: { x: 6, y: 24 } });
  await expect(page.locator(".chart .readout")).toContainText("Dec 1");
  for (let skip = 0; skip < 3; skip++) await day.press("ArrowLeft");
  await expect(day).toHaveAttribute("aria-valuetext", /Dec 4, No record/);
  await expect(page.locator(".chart .readout")).toContainText("Dec 4");
  await page.getByRole("button", { name: "Table", exact: true }).click();
  const row = page.getByRole("row").filter({ hasText: "Dec 4" });
  await expect(row.getByRole("cell")).toHaveText("No record");
  await page.getByLabel("Step example").selectOption({ label: "Zero steps" });
  await expect(row.getByRole("cell")).toHaveText("0");
  await page.getByRole("button", { name: "Chart", exact: true }).click();
  await expect(day).toHaveAttribute("aria-valuetext", /Dec 4, 0 steps/);
  await day.press("End");
  await expect(day).toHaveAttribute("aria-valuetext", /Dec 7, 3,800 steps/);
});

test("the walkthrough and family entrance load without violating the content security policy", async ({
  page,
}) => {
  await page.route("**/dashboard/api/v1/me", (r) => r.fulfill({ status: 401 }));
  await page.addInitScript(() => {
    document.addEventListener("securitypolicyviolation", (event) => {
      document.documentElement.dataset.cspViolation = event.effectiveDirective;
    });
  });
  for (const path of ["/", "/family"]) {
    const response = await page.goto(path);
    const csp = response?.headers()["content-security-policy"];
    expect(csp).toContain("default-src 'self'");
    expect(csp).not.toContain("'unsafe-eval'");
    const ready =
      path === "/"
        ? page.getByRole("slider", { name: "Inspect daily steps" })
        : page.getByRole("link", { name: "Sign in as a caregiver" });
    await expect(ready).toBeVisible();
    expect(await page.locator("html").getAttribute("data-csp-violation")).toBeNull();
  }
});

test("the caregiver entrance works without motion, external assets or a mouse", async ({
  page,
  baseURL,
}) => {
  const external = new Set<string>();
  await page.route("**/*", (route) => {
    const target = new URL(route.request().url());
    if (target.origin !== baseURL) {
      external.add(target.origin);
      return route.abort();
    }
    if (target.pathname === "/dashboard/api/v1/me") return route.fulfill({ status: 401 });
    return route.continue();
  });
  for (const [width, colorScheme, forcedColors] of [
    [1280, "light", "none"],
    [320, "dark", "none"],
    [320, "light", "active"],
  ] as const) {
    await page.emulateMedia({ colorScheme, forcedColors, reducedMotion: "reduce" });
    await page.setViewportSize({ width, height: 740 });
    await page.goto("/family");
    const login = page.getByRole("link", { name: "Sign in as a caregiver" });
    await expect(login).toHaveAttribute("href", "/dashboard/oidc/authorization/keycloak");
    await reach(page, login);
    await fits(page, "family sign in at " + width + " in " + colorScheme);
    expect(
      await page.evaluate(
        () =>
          document
            .getAnimations()
            .filter((animation) => animation.effect?.getTiming().iterations === Infinity).length,
      ),
    ).toBe(0);
    const result = await new AxeBuilder({ page })
      .withTags(["wcag2a", "wcag2aa", "wcag21aa", "wcag22aa"])
      .analyze();
    expect(result.violations.map((v) => [v.id, v.nodes.map((n) => n.target)])).toEqual([]);
  }
  expect([...external]).toEqual([]);
});
