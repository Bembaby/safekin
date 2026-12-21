import { expect, it } from "vitest";
import { listen } from "./hints";
import { Unverifiable } from "../api/client";

const stream = (parts: string[], type = "text/event-stream", cache = "no-store") =>
  new Response(
    new ReadableStream<Uint8Array>({
      start(controller) {
        for (const part of parts) controller.enqueue(new TextEncoder().encode(part));
        controller.close();
      },
    }),
    { headers: { "Content-Type": type, "Cache-Control": cache } },
  );
it("delivers only refresh hints across arbitrary frame boundaries", async () => {
  let seen = 0;
  await listen(stream([":connected\n", "\nevent: ref", "resh\ndata: {}\n", "\n:alive\n\n"]), () => {
    seen++;
  });
  expect(seen).toBe(1);
});
it.each([
  "event: unseen\ndata: {}",
  "event: refresh\ndata: 42",
  "retry: 0",
  "id: a\nevent: refresh\ndata: {}",
])("stops on an unexpected event shape %#", async (message) => {
  await expect(
    listen(stream([message + "\n\n"]), () => {
      throw Error("unexpected hint");
    }),
  ).rejects.toThrow(Unverifiable);
});
it("rejects cacheable streams and non-stream responses", async () => {
  await expect(listen(stream([], "text/event-stream", "public"), () => {})).rejects.toThrow(
    Unverifiable,
  );
  await expect(listen(stream([], "text/plain"), () => {})).rejects.toThrow(Unverifiable);
});
