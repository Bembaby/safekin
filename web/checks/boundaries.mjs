import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { dirname, join, posix } from "node:path";
import { fileURLToPath } from "node:url";
import ts from "typescript";

const root = fileURLToPath(new URL("../src", import.meta.url));
const files = new Set(
  readdirSync(root, { recursive: true })
    .map((name) => name.replaceAll("\\", "/"))
    .filter((name) => /\.(?:tsx?|css)$/.test(name) && !/(?:\.test\.|^testing\/)/.test(name)),
);
const graph = new Map();

function supported(from, to) {
  if (from.startsWith("reporting/")) {
    return (
      to.startsWith("reporting/") ||
      ["shared/ui/Identity.tsx", "core/api/response.ts", "core/api/validation.ts"].includes(to)
    );
  }
  if (to.startsWith("reporting/")) return false;
  // The walkthrough can reuse the mark and theme colors without importing family behavior.
  if (from === "shared/ui/Identity.tsx") return false;
  if (from === "main.tsx" && to === "shared/ui/Identity.tsx") return true;
  if (
    to.startsWith("core/security/") &&
    to !== "core/security/keys.ts" &&
    !from.startsWith("core/security/")
  )
    return false;
  if (to === "core/security/indexed.ts")
    return ["core/security/keystore.ts", "core/security/revisions.ts"].includes(from);
  if (to === "core/security/keystore.ts")
    return ["core/security/vault.worker.ts", "core/security/revisions.ts"].includes(from);
  if (to === "core/security/revisions.ts") return from === "core/security/vault.worker.ts";
  const [layer, name] = from.split("/");
  const [other, feature] = to.split("/");
  if (layer === "core") return other === "core";
  if (layer === "shared") return other === "shared" || to === "core/api/schema.ts";
  if (layer === "features")
    return other === "shared" || other === "core" || (other === "features" && name === feature);
  if (layer === "app") return ["core", "features", "shared", "app"].includes(other);
  return !to.includes("/") || to === "core/api/response.ts";
}

function local(from, dependency) {
  if (from === "health.ts" && dependency === "../../contracts/fixtures/visit.json") return null;
  const base = posix.normalize(posix.join(dirname(from).replaceAll("\\", "/"), dependency));
  const target = [base, base + ".ts", base + ".tsx", base + "/index.ts", base + "/index.tsx"].find(
    (p) => files.has(p),
  );
  assert(target, "Unknown or test-only dependency of " + from + ": " + dependency);
  assert(supported(from, target), from + " must not import " + target);
  return target;
}
for (const from of files) {
  const dependencies = new Set();
  graph.set(from, dependencies);
  if (from.endsWith(".css")) continue;
  const source = readFileSync(join(root, from), "utf8");
  const syntax = ts.createSourceFile(from, source, ts.ScriptTarget.Latest, true);
  function reference(name) {
    if (!name.startsWith(".")) {
      assert(
        !from.startsWith("core/") || !/^react(?:-dom|-router)?(?:\/|$)/.test(name),
        "React in core: " + from,
      );
      return;
    }
    const target = local(from, name);
    if (target) dependencies.add(target);
  }
  function visit(node) {
    if ((ts.isImportDeclaration(node) || ts.isExportDeclaration(node)) && node.moduleSpecifier) {
      reference(node.moduleSpecifier.text);
    }
    if (ts.isCallExpression(node)) {
      if (
        node.expression.kind === ts.SyntaxKind.ImportKeyword ||
        node.expression.getText() === "require"
      ) {
        assert(ts.isStringLiteral(node.arguments[0]), "Non-literal module load in " + from);
        reference(node.arguments[0].text);
      }
      if (["fetch", "window.fetch", "globalThis.fetch"].includes(node.expression.getText())) {
        assert(
          ["core/api/client.ts", "api.ts", "reporting/client.ts"].includes(from),
          "HTTP outside an API adapter: " + from,
        );
      }
    }
    if (
      ts.isNewExpression(node) &&
      node.expression.getText() === "URL" &&
      node.arguments?.[0] &&
      ts.isStringLiteral(node.arguments[0]) &&
      node.arguments[0].text.endsWith(".worker.ts")
    ) {
      reference(node.arguments[0].text);
    }
    if (ts.isIdentifier(node)) {
      if (node.text === "indexedDB")
        assert.equal(from, "core/security/indexed.ts", "Unexpected IndexedDB access in " + from);
      if (node.text === "localStorage")
        assert.equal(from, "app/Shell.tsx", "Only the display setting may persist in localStorage");
      assert(node.text !== "sessionStorage", "Session storage is not used by SafeKin");
      if (node.text === "CryptoKey" && from.includes("/"))
        assert(from.startsWith("core/security/"), "Browser key handle outside security: " + from);
    }
    ts.forEachChild(node, visit);
  }
  visit(syntax);
}

function checkCycles(edges) {
  const finished = new Set();
  function walk(node, path) {
    if (finished.has(node)) return;
    assert(!path.includes(node), "Dependency cycle: " + [...path, node].join(" -> "));
    for (const dep of edges.get(node)) walk(dep, [...path, node]);
    finished.add(node);
  }
  for (const from of edges.keys()) walk(from, []);
}

assert(!supported("features/history/List.tsx", "features/pairing/Keys.tsx"));
assert(!supported("main.tsx", "shared/ui/Brand.tsx"));
assert(!supported("reporting/client.ts", "core/api/client.ts"));
assert(!supported("app/Shell.tsx", "reporting/client.ts"));
assert(!supported("shared/ui/Identity.tsx", "core/api/schema.ts"));
assert(!supported("shared/charts/Chart.tsx", "core/security/keys.ts"));
assert(!supported("core/session/view.ts", "app/Shell.tsx"));
assert(!supported("app/FamilyHome.tsx", "core/security/indexed.ts"));
assert(!supported("core/security/reader.worker.ts", "core/security/keystore.ts"));
assert(!supported("core/security/messages.ts", "core/security/revisions.ts"));
assert.throws(
  () =>
    checkCycles(
      new Map([
        ["a", ["b"]],
        ["b", ["a"]],
      ]),
    ),
  /Dependency cycle/,
);
checkCycles(graph);
for (const file of [
  "app/mount.tsx",
  "core/api/client.ts",
  "core/security/reader.worker.ts",
  "core/security/vault.worker.ts",
]) {
  assert(graph.has(file), "Missing expected entry " + file);
}
console.log("Verified " + graph.size + " web source files and dependency boundaries.");
