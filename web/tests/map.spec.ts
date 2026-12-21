import { pathToFileURL } from "node:url";
import { test, expect } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";

const mapFile = pathToFileURL("../docs/architecture/system-map.html").href;

for (const width of [1440, 728, 390]) {
  test(`offline architecture map at ${width}px`, async ({ page, context }) => {
    test.setTimeout(120_000);
    const errors: string[] = [];
    page.on("pageerror", (e) => errors.push(e.message));
    page.on("request", (request) => {
      if (!request.url().startsWith("file:")) errors.push("External request");
    });
    await context.setOffline(true);
    await page.setViewportSize({ width, height: 1024 });
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.goto(mapFile);
    const tabs = page.getByRole("tab");
    const count = await tabs.count();
    expect(count).toBeGreaterThanOrEqual(16);
    await tabs.first().focus();
    await page.keyboard.press("End");
    await expect(tabs.last()).toBeFocused();
    await page.keyboard.press("Home");
    await expect(tabs.first()).toBeFocused();
    let nodes = 0,
      flows = 0,
      steps = 0;
    for (let i = 0; i < count; i++) {
      const tab = tabs.nth(i);
      if (i > 0) await tabs.nth(i - 1).press("ArrowRight");
      await expect(tab).toHaveAttribute("aria-selected", "true");
      const info = await page.evaluate(() => {
        const all = <T extends HTMLElement = HTMLElement>(selector: string) =>
          Array.from(document.querySelectorAll<T>(selector));
        const problems: string[] = [];
        const boxes = all<HTMLButtonElement>(".node");
        const ids = new Set(boxes.map((b) => b.dataset.id));
        if (!boxes.length || ids.size !== boxes.length || ids.has(undefined))
          problems.push("Node IDs");
        const paths = all<HTMLButtonElement>(".fbtn");
        const bounds = document.getElementById("canvas")!.getBoundingClientRect();
        const visited: DOMRect[] = [];
        for (const box of boxes) {
          const rect = box.getBoundingClientRect();
          if (
            rect.left < bounds.left - 1 ||
            rect.top < bounds.top - 1 ||
            rect.bottom > bounds.bottom + 1 ||
            rect.right > bounds.right + 1 ||
            !rect.width ||
            !rect.height
          )
            problems.push("Outside " + box.dataset.id);
          if (
            visited.some(
              (r) =>
                r.left < rect.right &&
                r.top < rect.bottom &&
                r.right > rect.left &&
                r.bottom > rect.top,
            )
          )
            problems.push("Collision " + box.dataset.id);
          visited.push(rect);
          for (const label of box.querySelectorAll<HTMLElement>(".ttl,.ns,.rowline")) {
            if (label.scrollWidth > label.clientWidth + 1)
              problems.push("Clipped " + box.dataset.id + " " + label.textContent);
          }
        }
        for (const box of boxes) {
          box.click();
          const summary = all(".ins-title").find((e) => e.getClientRects().length > 0);
          if (
            box.getAttribute("aria-pressed") !== "true" ||
            summary?.textContent !== box.querySelector(".ttl")?.textContent
          )
            problems.push("Details " + box.dataset.id);
          for (const link of all("[data-goto]")) {
            if (!ids.has(link.dataset.goto)) problems.push("Unknown link " + link.dataset.goto);
          }
          box.click();
        }
        let steps = 0;
        for (const flow of paths) {
          flow.click();
          const length = all("[data-step]").length;
          if (!length) problems.push("Missing walkthrough " + flow.textContent);
          for (let step = 0; step < length; step++) {
            if (
              document.querySelector<HTMLElement>('[aria-current="step"]')?.dataset.step !==
                String(step) ||
              !document.querySelector(".node.cur")
            )
              problems.push("Inactive step " + step + " in " + flow.textContent);
            const next = document.querySelector<HTMLButtonElement>(".sbtn.primary");
            if (!next || next.disabled) problems.push("Missing Next or Done");
            next?.click();
            steps++;
          }
          if (flow.getAttribute("aria-pressed") !== "false") problems.push("Flow stuck");
        }
        if (document.documentElement.scrollWidth > innerWidth + 1)
          problems.push("Horizontal overflow");
        return { nodes: boxes.length, flows: paths.length, steps, problems };
      });
      expect.soft(info.problems, await tab.innerText()).toEqual([]);
      expect(info.flows).toBeGreaterThan(0);
      nodes += info.nodes;
      flows += info.flows;
      steps += info.steps;
      if (width === 728) {
        const result = await new AxeBuilder({ page }).analyze();
        expect
          .soft(
            result.violations.map((v) => [v.id, v.nodes[0]?.target]),
            await tab.innerText(),
          )
          .toEqual([]);
      }
    }
    expect(errors).toEqual([]);
    await tabs.first().press("Home");
    const first = page.locator(".node").first();
    await first.press("Enter");
    await expect(first).toHaveAttribute("aria-pressed", "true");
    await page.keyboard.press("Escape");
    await expect(first).toHaveAttribute("aria-pressed", "false");
    const flow = page.locator(".fbtn").first();
    await flow.press("Enter");
    await expect(flow).toHaveAttribute("aria-pressed", "true");
    await page.keyboard.press("Escape");
    await expect(flow).toHaveAttribute("aria-pressed", "false");
    console.log(
      `Map checked at ${width}px with ${count} tabs, ${nodes} boxes, ${flows} flows and ${steps} steps.`,
    );
  });
}
