// @vitest-environment jsdom
import { act, cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { Walkthrough } from "./main";
import { sample } from "./health";

const service = vi.hoisted(() => ({
  tabOnly: false,
  publish: vi.fn(),
  read: vi.fn(),
  withdraw: vi.fn(),
}));
vi.mock("./api", () => service);

beforeEach(() => {
  vi.spyOn(window, "scrollTo").mockImplementation(() => {});
  vi.stubGlobal("fetch", vi.fn());
  service.publish.mockResolvedValue({
    metric: "sleep",
    published: new Date(),
    expires: Date.now() + 900000,
  });
  service.read.mockResolvedValue(sample("sleep", 0));
});
afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});
const button = (name: string | RegExp) => screen.getByRole("button", { name });
function page(name: string) {
  return within(screen.getByRole("navigation", { name: "Walkthrough" })).getByRole("button", {
    name,
  });
}

it("keeps a visit offline and requires renewed inclusion whenever the journal changes", async () => {
  const user = userEvent.setup();
  render(<Walkthrough />);
  await user.click(button("Try watch mark"));
  await user.click(button("Mark this moment"));
  await user.click(button("Undo mark"));
  expect((button("Simulate receipt") as HTMLButtonElement).disabled).toBe(true);
  await user.click(button("Mark this moment"));
  await user.click(button("Simulate receipt"));
  await user.click(button("Open journal"));
  await user.click(button(/122\/76/));
  await user.click(button("Review for visit"));
  expect(screen.queryByText(/122\/76/)).toBeNull();
  await user.click(screen.getByRole("checkbox"));
  await user.click(button("Enter Visit Mode"));
  expect(screen.getByText(/122\/76/)).toBeTruthy();
  expect(screen.getByText(/Moment marked/)).toBeTruthy();
  expect(screen.queryByRole("navigation")).toBeNull();
  await user.click(button("Exit Visit Mode"));
  await user.click(page("Journal"));
  await user.click(button(/Remove Watch/));
  await user.click(button(/Woke twice/));
  await user.click(page("Reports"));
  expect((screen.getByRole("checkbox") as HTMLInputElement).checked).toBe(false);
  expect(screen.queryByText(/Woke twice/)).toBeNull();
  expect(fetch).not.toHaveBeenCalled();
  expect(service.publish).not.toHaveBeenCalled();
});

it("renders gaps, zeros and durations in accessible tables without changing data or theme on the server", async () => {
  const user = userEvent.setup();
  render(<Walkthrough />);
  expect(screen.getByText("-25%")).toBeTruthy();
  await user.selectOptions(screen.getByLabelText("Step example"), "3");
  expect(screen.getByText("Withheld")).toBeTruthy();
  await user.selectOptions(screen.getByLabelText("Step example"), "2");
  await user.click(button("Table"));
  expect(screen.getByRole("cell", { name: "0" })).toBeTruthy();
  await user.click(page("History"));
  await user.click(button("Sleep"));
  expect(screen.getByText(/May include awake time/)).toBeTruthy();
  await user.selectOptions(screen.getByLabelText("Date range"), "14");
  await user.click(button("Table"));
  expect(screen.getAllByRole("cell")).toHaveLength(14);
  await user.click(page("Settings"));
  await user.selectOptions(screen.getByLabelText("Theme"), "Dark");
  await user.click(screen.getByLabelText("Larger text"));
  expect(document.querySelector(".app.Dark.large")).toBeTruthy();
  expect(fetch).not.toHaveBeenCalled();
});

it("hides a disconnected protected view and reports an unconfirmed withdrawal until retried", async () => {
  const user = userEvent.setup();
  render(<Walkthrough />);
  await user.click(button("Try family sharing"));
  await user.click(screen.getByRole("radio", { name: "Sleep" }));
  await user.click(button("Grant sleep access"));
  expect(service.publish).toHaveBeenCalledWith("sleep", sample("sleep", 0));
  await user.click(button("Open caregiver view"));
  await screen.findByRole("heading", { name: /Caregiver view/ });
  act(() => window.dispatchEvent(new Event("offline")));
  expect(screen.queryByRole("heading", { name: /Caregiver view/ })).toBeNull();
  expect(screen.getByText(/Protected view cleared/)).toBeTruthy();
  await user.click(button("Back to owner controls"));
  service.withdraw.mockRejectedValueOnce(new Error());
  await user.click(button("Withdraw access"));
  await screen.findByText(/may still have access/);
  await user.click(button("Withdraw access"));
  await screen.findByText(/Access withdrawn/);
  expect(service.withdraw).toHaveBeenCalledTimes(2);
});
