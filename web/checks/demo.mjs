import assert from "node:assert/strict";
import { copyFile, readdir, readFile } from "node:fs/promises";
import { join, relative, sep } from "node:path";
import { fileURLToPath } from "node:url";

// A separate Vercel project receives only these static files. Never copy the dashboard proxy.
const root = fileURLToPath(new URL("../build/demo/", import.meta.url));
const files = await readdir(root, { recursive: true, withFileTypes: true });
const assets = [];
for (const entry of files) {
  const path = join(entry.parentPath, entry.name);
  const name = relative(root, path).split(sep).join("/");
  if (entry.isDirectory() && name === "assets") continue;
  assert(entry.isFile() && /^(index\.html|assets\/[\w-]+\.(css|js))$/.test(name), name);
  const content = await readFile(path, "utf8");
  assert.doesNotMatch(
    content,
    /\/dashboard\/|\/lab\/v1\/|\/api\/v1\/|\.up\.railway\.app|__Host-safekin/,
  );
  assets.push(name);
}
assert(assets.includes("index.html") && assets.some((name) => name.endsWith(".js")));
await copyFile(
  new URL("../../deploy/demo/vercel.json", import.meta.url),
  join(root, "vercel.json"),
);
console.log("Verified the standalone public walkthrough and added its static hosting rules.");
