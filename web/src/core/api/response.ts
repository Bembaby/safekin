// A page is capped at 31 encrypted summaries. Enforce the limit before parsing JSON.
const maxPage = 2 * 1024 * 1024;
export function uncached(r: Response) {
  const directives = (r.headers.get("Cache-Control") ?? "")
    .toLowerCase()
    .split(",")
    .map((v) => v.trim());
  return directives.includes("no-store") && !directives.includes("public");
}
export function media(r: Response, expected: string) {
  const [mime, ...params] = (r.headers.get("Content-Type") ?? "")
    .toLowerCase()
    .split(";")
    .map((v) => v.trim());
  return (
    mime === expected &&
    (params.length === 0 ||
      (params.length === 1 && /^charset\s*=\s*(?:"utf-8"|utf-8)$/.test(params[0])))
  );
}
export async function boundedJson(r: Response, maximum = maxPage): Promise<unknown> {
  if (!r.body) return null;
  const reader = r.body.getReader();
  try {
    const claimed = Number(r.headers.get("Content-Length") ?? "0");
    if (!Number.isSafeInteger(claimed) || claimed < 0 || claimed > maximum) return null;
    const decoder = new TextDecoder("utf-8", { fatal: true });
    let total = 0;
    let raw = "";
    for (;;) {
      const { value, done } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > maximum) return null;
      raw += decoder.decode(value, { stream: true });
    }
    return JSON.parse(raw + decoder.decode());
  } catch {
    return null;
  } finally {
    await reader.cancel().catch(() => {});
  }
}
