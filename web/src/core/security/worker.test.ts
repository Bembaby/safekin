import { afterEach, expect, it, vi } from "vitest";
import { IDBFactory } from "fake-indexeddb";
import { exportJWK, generateKeyPair } from "jose";
import { publicKey } from "../api/schema";
import { approved, challenge, days, id, proof, site } from "../../testing/family";
import { Unverifiable } from "../api/client";
import { Reader, Vault } from "./keys";
import type { VaultCommand, ReaderCommand } from "./messages";

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

it("transfers non-exportable handles only after comparison and limits each worker to its own actions", async () => {
  // Run both real worker handlers in isolated test mailboxes. The Playwright trial uses browser workers.
  type Command = ReaderCommand | VaultCommand;
  type Handler = (event: { data: { id: number; command: Command } }) => Promise<void>;
  type Reply = { id: number; result?: unknown; failed?: boolean };
  const requests = new Map<number, (reply: Reply) => void>();
  const scope = {
    location: { origin: site },
    postMessage: (reply: Reply) => requests.get(reply.id)?.(reply),
    onmessage: undefined as Handler | undefined,
  };
  vi.stubGlobal("self", scope);
  vi.stubGlobal("indexedDB", new IDBFactory());
  await import("./vault.worker");
  const vault = scope.onmessage!;
  await import("./reader.worker");
  const reader = scope.onmessage!;
  let index = 0;
  function send<T>(handler: Handler, command: Command): Promise<T> {
    const id = ++index;
    return new Promise((resolve, reject) => {
      requests.set(id, (reply) => {
        requests.delete(id);
        if (reply.failed) reject(new Unverifiable());
        else resolve(reply.result as T);
      });
      void handler({ data: { id, command } });
    });
  }
  const account = id();
  expect(await send(vault, { op: "known", account })).toBe(false);
  await expect(send(reader, { op: "display", items: [] })).rejects.toThrow(Unverifiable);
  const setup = {
    op: "unlock",
    account,
    setup: true,
    phrase: "example private local phrase",
  } as const;
  const device = await send<import("../api/schema").PublicDevice>(vault, setup);
  await expect(send(vault, setup)).rejects.toThrow();
  const sender = await generateKeyPair("ES256");
  const grant = approved({
    ...device,
    recipientId: account,
    phoneSigning: publicKey.parse(await exportJWK(sender.publicKey)),
  });
  const view = { grant, scope: days };
  const request = proof(view);
  await expect(send(vault, { op: "sign", request })).rejects.toThrow(Unverifiable);
  const invitation = {
    target: "/dashboard/api/v1/invitations/redeem",
    method: "POST" as const,
    challenge: challenge(),
    body: JSON.stringify({ code: "F".repeat(43), notice: "family-trial-v1", ...device }),
  };
  expect(typeof (await send(vault, { op: "sign", request: invitation }))).toBe("string");
  await expect(
    send(vault, { op: "sign", request: { ...invitation, body: invitation.body + " " } }),
  ).rejects.toThrow();
  const channel = new MessageChannel();
  const connect = { op: "connect", view, port: channel.port1 } as const;
  await expect(send(vault, connect)).rejects.toThrow();
  const pending = await send<{ hash: string }>(vault, { op: "pair", grant });
  await send(vault, { op: "pair", grant, confirm: pending.hash });
  const receive = { op: "receive", port: channel.port2 } as const;
  expect(await Promise.all([send(reader, receive), send(vault, connect)])).toEqual([true, true]);
  await expect(send(reader, receive)).rejects.toThrow();
  expect(typeof (await send(reader, { op: "sign", request }))).toBe("string");
  await expect(send(reader, { op: "sign", request: invitation })).rejects.toThrow();
  const result = await send<unknown[]>(reader, { op: "display", items: [] });
  expect(result).toHaveLength(7);
  expect(result[0]).toEqual({ day: days.from, status: "missing" });
});

it("discards stale worker replies and rejects every outstanding request on closure", async () => {
  class TestWorker {
    onmessage?: (e: { data: unknown }) => void;
    onmessageerror?: () => void;
    terminate = vi.fn();
    postMessage = vi.fn();
    constructor() {
      workers.push(this);
    }
  }
  const workers: TestWorker[] = [];
  vi.stubGlobal("Worker", TestWorker);
  vi.useFakeTimers();
  const vault = new Vault();
  const task = vault.known(id());
  workers[0].onmessage?.({ data: { id: 14, result: "old" } });
  workers[0].onmessage?.({ data: { id: 1, result: false } });
  expect(await task).toBe(false);
  const reader = new Reader();
  const display = reader.display([]);
  reader.close();
  await expect(display).rejects.toThrow(Unverifiable);
  workers[1].onmessage?.({ data: { id: 1, result: [] } });
  await expect(reader.display([])).rejects.toThrow(Unverifiable);
  expect(workers[1].terminate).toHaveBeenCalledOnce();
  const slow = vault.unlock(id(), "a test unlock phrase", true);
  const expired = expect(slow).rejects.toThrow(Unverifiable);
  await vi.advanceTimersByTimeAsync(12000);
  await expired;
  const lookup = vault.known(id());
  workers[0].onmessageerror?.();
  await expect(lookup).rejects.toThrow(Unverifiable);
  expect(workers[0].terminate).toHaveBeenCalledOnce();
});
