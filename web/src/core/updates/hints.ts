import { createParser } from "eventsource-parser";
import { media, uncached } from "../api/response";
import { Unverifiable } from "../api/client";

export async function listen(response: Response, changed: () => void) {
  if (
    response.status !== 200 ||
    !response.body ||
    !media(response, "text/event-stream") ||
    !uncached(response)
  )
    throw new Unverifiable();
  const reader = response.body
    .pipeThrough(new TextDecoderStream("utf-8", { fatal: true }))
    .getReader();
  const invalid = () => {
    throw new Unverifiable();
  };
  const parser = createParser({
    maxBufferSize: 2048,
    onError: invalid,
    onRetry: invalid,
    onEvent: (event) => {
      if (event.event !== "refresh" || event.data !== "{}" || event.id !== undefined) invalid();
      changed();
    },
  });
  try {
    for (;;) {
      const frame = await reader.read();
      if (frame.done) break;
      parser.feed(frame.value);
    }
  } finally {
    await reader.cancel().catch(() => {});
  }
}
