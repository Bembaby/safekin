// One-time input for an empty staging database. Write only variable references to a
// separate build context. Never read credentials or alter the checked-in realm.
import { readFileSync, writeFileSync, realpathSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";

const source = fileURLToPath(new URL("safekin-realm.json", import.meta.url));
const destination = join(realpathSync(process.argv[2]), "safekin-realm.json");
if (realpathSync(dirname(source)) === realpathSync(dirname(destination))) {
  throw new Error("Use a separate, empty identity build directory");
}
const realm = JSON.parse(readFileSync(source, "utf8"));
if (realm.realm !== "safekin" || realm.users.length || realm.registrationAllowed !== false) {
  throw new Error("Expected an empty, registration-disabled SafeKin realm");
}
realm.users = ["wearer", "caregiver", "neighbor", "relative"].map((name) => {
  const ref = (setting) => "${SAFEKIN_STAGING_" + name.toUpperCase() + "_" + setting + "}";
  return {
    username: name,
    enabled: true,
    emailVerified: true,
    email: name + "@example.invalid",
    firstName: "Demo",
    lastName: name,
    credentials: [
      { type: "password", temporary: false, value: ref("PASSWORD") },
      {
        type: "otp",
        userLabel: "Synthetic trial",
        secretData: JSON.stringify({ value: ref("SEED") }),
        credentialData: JSON.stringify({
          subType: "totp", digits: 6, counter: 0, period: 30, algorithm: "HmacSHA256",
        }),
      },
    ],
  };
});
writeFileSync(destination, JSON.stringify(realm, null, 2) + "\n", { flag: "wx" });
