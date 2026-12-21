// @vitest-environment jsdom
import { afterEach, beforeEach, it, expect, vi } from "vitest";
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { FamilyApp } from "./family";
import { account, approved, fresh, id, marker, rows } from "../testing/family";
import type { Grant, View } from "../core/api/schema";
import type { ViewState } from "../core/session/view";
import { shortId } from "../shared/ui/format";

const workers = vi.hoisted(() => ({
  known: vi.fn(),
  unlock: vi.fn(),
  pair: vi.fn(),
  destroy: vi.fn(),
  sign: vi.fn(),
  render: vi.fn(),
  refresh: vi.fn(),
  close: vi.fn(),
}));
vi.mock("../core/security/keys", () => ({
  Vault: class {
    known = workers.known;
    unlock = workers.unlock;
    pair = workers.pair;
    sign = workers.sign;
    close = workers.destroy;
  },
}));
vi.mock("../core/session/view", () => ({
  ActiveView: class {
    constructor(
      _api: unknown,
      _vault: unknown,
      private selected: View,
      private emit: (state: ViewState) => void,
    ) {}
    start() {
      workers.render(this.selected, this.emit);
    }
    refresh = workers.refresh;
    close = workers.close;
  },
}));
const session = account();
const other = id();
const incoming = approved({ recipientId: session.accountId });
const outgoing = approved({ ownerId: session.accountId });
const { deviceId, proofKey, wrappingKey } = incoming;
const device = { deviceId, proofKey, wrappingKey };
let saved: Grant[];
const fetcher = vi.fn<typeof fetch>();
const headers = { "Cache-Control": "private, no-store", "Content-Type": "application/json" };
function response(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers });
}
function empty() {
  return new Response(null, { status: 204, headers });
}
const challenge = {
  nonce: marker,
  audience: "http://127.0.0.1:4173",
  expiresAt: new Date(Date.now() + 59000).toISOString(),
};
function route(url: string) {
  switch (url.split("/dashboard/api/v1")[1]) {
    case "/me":
      return response(session);
    case "/grants":
      return response(saved);
    case "/owner/grants":
      return response([outgoing]);
    case "/owner/devices":
      return response([{ deviceId, type: "browser", registeredAt: new Date().toISOString() }]);
    case "/owner/upload-policy":
      return response({ disabledAt: new Date().toISOString(), liveDataRemoved: true }, 202);
    case "/challenge":
      return response(challenge);
    case "/invitations/redeem":
      saved = [{ ...incoming, state: "pending" }];
      return response(saved[0], 201);
    case "/activity":
    case "/logout":
    case "/owner/devices/" + deviceId:
    case "/owner/grants/" + outgoing.grantId:
      return empty();
    default:
      throw Error("Unexpected request");
  }
}
const channel = vi.fn();
const broadcast = vi.fn();
beforeEach(() => {
  saved = [incoming];
  window.history.replaceState(null, "", "/family");
  localStorage.clear();
  vi.spyOn(window, "scrollTo").mockImplementation(() => {});
  vi.stubGlobal(
    "ResizeObserver",
    class {
      observe() {}
      disconnect() {}
    },
  );
  vi.stubGlobal(
    "BroadcastChannel",
    class {
      constructor() {
        channel(this);
      }
      postMessage = broadcast;
      close() {}
    },
  );
  fetcher.mockReset().mockImplementation(async (url) => route(String(url)));
  vi.stubGlobal("fetch", fetcher);
  workers.known.mockReset().mockResolvedValue(true);
  workers.unlock.mockReset().mockResolvedValue(device);
  workers.pair.mockReset().mockResolvedValue({ hash: marker, paired: true });
  workers.sign.mockResolvedValue("synthetic-proof");
  workers.render.mockImplementation((_: View, emit: (state: ViewState) => void) =>
    emit({
      kind: "ready",
      info: fresh(),
      rows,
      feed: "stream",
    }),
  );
});
afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});
const button = (name: string) => screen.findByRole("button", { name });
const link = (name: string) => screen.findByRole("link", { name });
const heading = (name: string) => screen.findByRole("heading", { name });
const phrase = "test-only phrase on a local machine";
const type = (label: string, value: string) =>
  fireEvent.change(screen.getByLabelText(label), { target: { value } });
async function open() {
  const user = userEvent.setup();
  render(<FamilyApp />);
  await heading("Unlock family view");
  type("Unlock phrase", phrase);
  await user.click(await button("Unlock browser"));
  await heading("Join with an invitation");
  return user;
}

it("announces a deliberate chart selection and quietly clears it on a changed record", async () => {
  const user = await open();
  await user.click(await button("View summaries"));
  const plot = await screen.findByRole("region", { name: /^Daily steps chart,/ });
  const output = plot.closest("section")!.querySelector('[aria-live="polite"]')!;
  expect(output.textContent).toBe("");
  act(() => plot.focus());
  await user.keyboard("{End}");
  expect(output.textContent).toMatch(/Nov 7, 2026, 4,150 steps/);
  const [, emit] = workers.render.mock.calls.at(-1)!;
  act(() =>
    emit({
      kind: "ready",
      rows: [...rows.slice(0, -1), { day: "2026-11-07", status: "withdrawn" }],
      info: fresh(),
      feed: "stream",
    }),
  );
  expect(output.textContent).toBe("");
  expect(document.activeElement).toBe(plot);
  expect(document.body.textContent).not.toContain("4,150");
  await user.keyboard("{End}");
  expect(output.textContent).toMatch(/Day withdrawn/);
  await user.keyboard("{Escape}");
  expect(output.textContent).toBe("");
  await user.keyboard("{Home}");
  expect(output.textContent).toMatch(/, 0 steps$/);
  act(() => emit({ kind: "closed", reason: "access" }));
  expect(await heading("This view is closed")).toBe(document.activeElement);
  expect(output.isConnected).toBe(false);
});

it("shows exact statuses, switches scope and clears both visual and assistive content on denial", async () => {
  const user = await open();
  await user.click(await button("View summaries"));
  await heading("3 of 7 days");
  await user.click(screen.getByText("Daily values and gaps"));
  const table = await screen.findByRole("table");
  expect(
    within(table)
      .getAllByRole("cell")
      .map((c) => c.textContent),
  ).toEqual([
    "4,150 steps",
    "3,200 steps",
    "Unable to verify",
    "Day withdrawn",
    "Waiting for access key",
    "No recorded data",
    "0 steps",
  ]);
  expect(document.querySelectorAll("div[role=region] svg rect")).toHaveLength(2);
  await user.click(await button("Check now"));
  expect(workers.refresh).toHaveBeenCalledOnce();
  await user.click(await link("History"));
  expect(workers.close).toHaveBeenCalled();
  await user.click(await button("Sleep sessions"));
  expect(await screen.findByText("1h 9m 10s in recorded sessions")).toBeTruthy();
  const period = screen.getByLabelText("Period");
  await user.selectOptions(period, "Custom");
  type("From", "2026-11-08");
  expect(await screen.findByRole("status")).toHaveProperty(
    "textContent",
    expect.stringContaining("Choose dates"),
  );
  expect(screen.queryByRole("table")).toBeNull();
  type("From", "2026-11-04");
  await screen.findByRole("table");
  const [view, emit] = workers.render.mock.calls.at(-1)!;
  expect(view.scope).toMatchObject({ metric: "sleep", from: "2026-11-04" });
  act(() => emit({ kind: "closed", reason: "access" }));
  expect(await heading("This view is closed")).toBe(document.activeElement);
  expect(screen.queryByRole("table", { hidden: true })).toBeNull();
  expect(document.body.textContent).not.toContain(shortId(incoming.ownerId));
  expect(document.body.textContent).not.toContain("1h 9m");
  expect(location.pathname).toBe("/family");
  await user.click(await button("Back to family"));
  await heading("Join with an invitation");
});
it("offers recovery even if the local key store cannot be opened", async () => {
  const user = userEvent.setup();
  workers.known.mockRejectedValueOnce(new Error());
  render(<FamilyApp />);
  expect((await screen.findByRole("alert")).textContent).toContain("cannot protect pairing keys");
  expect(screen.queryByRole("link", { name: "Overview" })).toBeNull();
  await user.click(await link("Account"));
  await heading("Browser " + shortId(deviceId));
  expect(screen.queryByText(/This browser /)).toBeNull();
  await user.click(await button("Disable browser"));
  await user.click(await button("Cancel"));
  expect(screen.queryByText("Disable browser?")).toBeNull();
  await user.click(await button("Disable browser"));
  await user.click(await button("Confirm disable browser"));
  await link("Sign in as a caregiver");
  expect(broadcast).toHaveBeenCalledWith("lock");
  expect(workers.destroy).toHaveBeenCalled();
});

it("blocks a different confirmation phrase, clears a failed unlock and offers a new attempt", async () => {
  const user = userEvent.setup();
  workers.known.mockResolvedValue(false);
  workers.unlock.mockRejectedValueOnce(new Error());
  render(<FamilyApp />);
  await heading("Protect this browser");
  type("Unlock phrase", phrase);
  type("Confirm phrase", phrase + "x");
  await user.click(await button("Create unlock phrase"));
  expect((await screen.findByRole("alert")).textContent).toMatch(/phrases differ/);
  expect(workers.unlock).not.toHaveBeenCalled();
  await user.click(screen.getByLabelText("Show phrase"));
  type("Confirm phrase", phrase);
  await user.click(await button("Create unlock phrase"));
  await screen.findByText(/Unable to unlock/);
  const input = screen.getByLabelText("Unlock phrase") as HTMLInputElement;
  expect(input.value).toBe("");
  expect(input.type).toBe("password");
  expect(input).toBe(document.activeElement);
  expect(workers.unlock).toHaveBeenCalledWith(session.accountId, phrase, true);
  await user.click(await button("Open account recovery"));
  await heading("Recovery options");
});

it("keeps a failed revocation pending until the service confirms it and requires fresh sign-in on denial", async () => {
  const user = await open();
  await user.click(await link("Account"));
  await user.click(await button("Revoke access"));
  fetcher.mockRejectedValueOnce(new TypeError());
  await user.click(await button("Confirm revoke access"));
  expect((await screen.findByRole("alert")).textContent).toContain("may still have access");
  expect(screen.queryByText("The server confirmed the change.")).toBeNull();
  await user.click(await button("Confirm revoke access"));
  await screen.findByText("The server confirmed the change.");
  await user.click(await button("Stop publishing"));
  fetcher.mockResolvedValueOnce(
    response({ disabledAt: new Date().toISOString(), liveDataRemoved: false }, 202),
  );
  await user.click(await button("Confirm stop publishing"));
  await screen.findByText(/may still have access/);
  await user.click(await button("Confirm stop publishing"));
  await screen.findByText("The server confirmed the change.");
  await user.click(await button("Delete trial account"));
  fetcher.mockResolvedValueOnce(response({}, 401));
  await user.click(await button("Confirm delete trial account"));
  await link("Sign in again");
  expect(((await button("Confirm delete trial account")) as HTMLButtonElement).disabled).toBe(true);
});

it("does not offer one account controls for someone else's outgoing relationships", async () => {
  const user = await open();
  fetcher.mockImplementation(async (url) =>
    String(url).endsWith("/owner/grants")
      ? response([{ ...outgoing, ownerId: other }])
      : route(String(url)),
  );
  await user.click(await link("Account"));
  await screen.findByText(/Account controls could not load/);
  expect(screen.queryByRole("button", { name: "Revoke access" })).toBeNull();
});

it("requires an exact in-person comparison followed by approval before opening an invitation", async () => {
  saved = [];
  let paired = false;
  workers.pair.mockImplementation(async (_grant: Grant, confirm?: string) => {
    if (confirm !== undefined && confirm !== marker) throw new Error();
    if (confirm === marker) paired = true;
    return { hash: marker, paired };
  });
  const user = await open();
  await screen.findByText(/No family members have shared/);
  type("Invitation code", "invalid");
  await user.click(await button("Review invitation"));
  await screen.findByRole("alert");
  expect(workers.sign).not.toHaveBeenCalled();
  type("Invitation code", "C".repeat(43));
  await user.click(await button("Review invitation"));
  await heading("Compare both screens");
  expect(workers.sign).toHaveBeenCalledOnce();
  type("Code on the sender", "D".repeat(42));
  await user.click(await button("Confirm pairing"));
  await screen.findByText(/not a full code/);
  expect(workers.pair).not.toHaveBeenCalledWith(expect.anything(), expect.any(String));
  type("Code on the sender", "D".repeat(43));
  await user.click(await button("Confirm pairing"));
  await screen.findByText(/does not equal this browser's code/);
  expect(screen.queryByRole("heading", { name: "Waiting for wearer approval" })).toBeNull();
  type("Code on the sender", "safekin:trial:v1:" + marker.replace(/(.{4})/g, "$1 "));
  await user.click(await button("Confirm pairing"));
  await heading("Waiting for wearer approval");
  expect(workers.pair).toHaveBeenCalledWith(expect.anything(), marker);
  expect(workers.render).not.toHaveBeenCalled();
  saved = [incoming];
  await user.click(await button("Check approval"));
  await heading("This browser is paired");
  await user.click(await button("Open overview"));
  await heading("3 of 7 days");
  await user.click(await link("Access"));
  await screen.findByText("Paired · Read only");
  expect(screen.queryByRole("table", { hidden: true })).toBeNull();
  await user.selectOptions(screen.getByLabelText("Theme"), "Dark");
  expect(localStorage.getItem("sk.theme")).toBe("Dark");
  expect(localStorage.length).toBe(1);
  await user.click(await button("Lock"));
  await heading("Unlock family view");
  expect(workers.destroy).toHaveBeenCalled();
  expect(workers.close).toHaveBeenCalled();
});

it("locks the visible page and requires a fresh unlock after returning from suspension", async () => {
  const user = await open();
  await user.click(await button("View summaries"));
  await heading("3 of 7 days");
  act(() => {
    window.dispatchEvent(new Event("pagehide"));
  });
  await heading("Family view locked");
  expect(screen.queryByRole("table", { hidden: true })).toBeNull();
  expect(workers.destroy).toHaveBeenCalled();
  act(() => {
    window.dispatchEvent(new Event("pageshow"));
  });
  await heading("Unlock family view");
  const main = channel.mock.calls[0][0];
  act(() => main.onmessage({ data: "lock" }));
  await link("Sign in as a caregiver");
});

it("stays locked on an unconfirmed sign-out and sends a second attempt only on request", async () => {
  const user = await open();
  await button("View summaries");
  fetcher.mockRejectedValueOnce(new TypeError());
  await user.click(await button("Sign out"));
  await heading("Family view locked");
  await screen.findByText(/Sign-out is unconfirmed/);
  expect(screen.queryByRole("navigation")).toBeNull();
  await user.click(await button("Retry sign-out"));
  await link("Sign in as a caregiver");
  expect(fetcher.mock.calls.filter(([url]) => String(url).endsWith("/logout"))).toHaveLength(2);
});

it("fails closed on a sign-in callback error and removes it from the URL", async () => {
  window.history.replaceState(null, "", "/family?signin=failed");
  render(<FamilyApp />);
  expect((await screen.findByRole("alert")).textContent).toContain("sign-in could not be verified");
  expect(window.location.search).toBe("");
  expect(fetcher).not.toHaveBeenCalled();
});

it("allows retry after a lost connection, but leaves a different device's grant locked", async () => {
  const user = userEvent.setup();
  saved = [{ ...incoming, deviceId: other }];
  fetcher.mockRejectedValueOnce(new TypeError());
  render(<FamilyApp />);
  await user.click(await button("Reconnect"));
  await heading("Unlock family view");
  type("Unlock phrase", phrase);
  await user.click(await button("Unlock browser"));
  await screen.findByText("Needs a new pairing");
  expect(screen.queryByRole("button", { name: "View summaries" })).toBeNull();
  expect(workers.pair).not.toHaveBeenCalled();
  await user.click(await link("Overview"));
  await user.click(await button("Go to family"));
  await waitFor(() => expect(workers.render).not.toHaveBeenCalled());
});

it("shows a support reference on a pending change and clears it when the server confirms", async () => {
  const user = await open();
  await user.click(await link("Account"));
  await user.click(await button("Revoke access"));
  const ref = id();
  fetcher.mockResolvedValueOnce(
    new Response(
      JSON.stringify({
        type: "urn:safekin:temporarily_unavailable",
        title: marker,
        requestId: ref,
        status: 503,
        code: "temporarily_unavailable",
      }),
      {
        status: 503,
        headers: {
          "Content-Type": "application/problem+json",
          "Cache-Control": "private, no-store",
        },
      },
    ),
  );
  await user.click(await button("Confirm revoke access"));
  const alert = await screen.findByRole("alert");
  expect(alert.textContent).toContain("may still have access");
  expect(alert.textContent).toContain(ref);
  expect(alert.textContent).not.toContain(marker);
  expect(JSON.stringify(localStorage)).not.toContain(ref);
  expect(JSON.stringify(sessionStorage)).not.toContain(ref);
  await user.click(await button("Confirm revoke access"));
  await screen.findByText("The server confirmed the change.");
  expect(document.body.textContent).not.toContain(ref);
});
