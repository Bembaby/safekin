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
  assert(
    entry.isFile() && /^(index\.html|privacy\.html|assets\/[\w-]+\.(css|js|woff2))$/.test(name),
    name,
  );
  assets.push(name);
  if (name.endsWith(".woff2")) continue;
  const content = await readFile(path, "utf8");
  assert.doesNotMatch(
    content,
    /\/dashboard\/|\/lab\/v1\/|\/api\/v1\/|\/v1\/exports|\.up\.railway\.app|__Host-safekin/,
  );
}
assert(assets.includes("index.html") && assets.some((name) => name.endsWith(".js")));
// Google Play and the phone app link to this page. It must work without scripts or requests.
const policy = await readFile(join(root, "privacy.html"), "utf8");
assert(policy.includes("<h1>Privacy policy</h1>"), "Missing public privacy policy");
assert.doesNotMatch(policy, /<script|modulepreload|<style|\sstyle=/i);
await copyFile(
  new URL("../../deploy/demo/vercel.json", import.meta.url),
  join(root, "vercel.json"),
);
console.log("Verified the standalone public walkthrough and added its static hosting rules.");
