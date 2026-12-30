import { execFileSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { join } from "node:path";
import assert from "node:assert/strict";

const cwd = fileURLToPath(new URL("..", import.meta.url));
const normalize = (text) => text.replaceAll("\r\n", "\n").trimEnd();
for (const [contract, file] of [
  ["dashboard", "src/core/api/generated.ts"],
  ["android", "trial/publisher.generated.ts"],
  ["lab", "src/generated.ts"],
  ["reporting", "src/reporting/generated.ts"],
]) {
  const generated = execFileSync(
    process.execPath,
    ["node_modules/openapi-typescript/bin/cli.js", "../contracts/" + contract + ".openapi.json"],
    { cwd, encoding: "utf8", stdio: ["ignore", "pipe", "inherit"] },
  );
  const current = readFileSync(join(cwd, file), "utf8");
  assert(
    generated.length > 300 && normalize(current) === normalize(generated),
    file + " differs from its contract. Review the change and run npm run contracts.",
  );
}
console.log("All four generated clients match the OpenAPI contracts.");
