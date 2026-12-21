# Follow one family through Spring Boot

A wearer sends a corrected step count. One approved browser can read it. The wearer then withdraws permission while the browser is still open. This walkthrough follows the signed-in [family service](../../backend/host). The [anonymous demonstration](../../backend/src) is a separate Spring application.

## Run the backend alone

On Windows, use a regular account with JDK 25 on `JAVA_HOME` and Python 3.11 or later. From the repository root, run these commands in PowerShell.

```powershell
.\backend\gradlew.bat -p backend check
if ($LASTEXITCODE) { throw "Backend checks failed." }
python.exe tools\verify_results.py backend
```

The first run downloads Gradle and dependencies, including PostgreSQL binaries. The tests start temporary databases and exercise the service with synthetic identities. They require no Android SDK, Docker, browser, external account or running SafeKin lab. The [result reader](../../tools/verify_results.py) checks the expected suites, failures, skips, measured Spring coverage and the fields written for two simulated outages. Run the full check again after a filtered test run.

## Trace a correction

1. **Authenticate the sender.** [WebSecurity](../../backend/host/src/main/java/dev/safekin/service/WebSecurity.java) selects a stateless publisher JWT or a browser session with CSRF protection by route. [OriginGuard](../../backend/host/src/main/java/dev/safekin/service/OriginGuard.java) bounds the body and hashes the received bytes. [Identity](../../backend/host/src/main/java/dev/safekin/service/identity/Identity.java) derives the account from the issuer and subject. [DeviceProofs](../../backend/host/src/main/java/dev/safekin/service/identity/DeviceProofs.java) verifies a single-use challenge and binds the device signature to the credential, method, target and body digest.
2. **Apply the change once.** Follow `POST /api/v1/me/summary-batches` from [DeliveryController](../../backend/host/src/main/java/dev/safekin/service/sync/DeliveryController.java) into [DeliveryService.publish](../../backend/host/src/main/java/dev/safekin/service/sync/DeliveryService.java). The service rechecks current policy before consulting [Receipts](../../backend/host/src/main/java/dev/safekin/service/sync/Receipts.java). Within the seven-day receipt window an exact retry can recover the original result after validation. Reusing that delivery ID with different bytes conflicts. A new correction needs a new delivery and a higher record revision.
3. **Keep the value private.** [Authenticity](../../backend/host/src/main/java/dev/safekin/service/history/Authenticity.java) checks the signed metadata and encrypted payload without opening it. The database transaction covers the record, receipt and audit event. Sending a summary alone gives nobody a decryption key. The sender must separately deliver a key wrapped for the approved browser under the current grant.
4. **Constrain a read.** [Dashboard](../../backend/host/src/main/java/dev/safekin/service/dashboard/Dashboard.java) checks the browser and grant for each page, record, freshness request and stream. A [Decision](../../backend/host/src/main/java/dev/safekin/service/access/Decision.java) is valid only within its transaction, operation and time limit. Compare [ScopedReads](../../backend/host/src/main/java/dev/safekin/service/history/ScopedReads.java) with the [transaction scope](../../backend/host/src/main/resources/db/migration/V2__transaction_scope.sql) and [live grant policy](../../backend/host/src/main/resources/db/migration/V3__live_grants_and_expiry.sql). PostgreSQL independently filters rows by the established context and active relationship. [FamilyDatabaseTest](../../backend/trial/src/integrationTest/java/dev/safekin/trial/FamilyDatabaseTest.java) includes a reused connection and an unrelated household.
5. **Withdraw access.** Start at [FamilyService.revoke](../../backend/host/src/main/java/dev/safekin/service/sharing/FamilyService.java). In one transaction it invalidates the grant, removes the wrapped keys, clears the device binding and records a revocation. [Updates](../../backend/host/src/main/java/dev/safekin/service/dashboard/Updates.java) marks streams for rechecking after commit. A changed view gets an empty refresh hint. Lost authorization closes the stream. Previously seen values cannot be recalled.

## Read the failure cases first

- [FamilyFlowTest](../../backend/trial/src/integrationTest/java/dev/safekin/client/FamilyFlowTest.java) forces key removal and audit insertion to fail separately. Each failure rolls back and returns 503. The caregiver can still read until a retry commits. Two successful withdrawal requests leave one revocation event. The same suite covers conflicting batches, device proofs and live streams.
- [RecoveryFlowTest](../../backend/trial/src/integrationTest/java/dev/safekin/client/RecoveryFlowTest.java) restores an older copy into an isolated database. It checks that serving traffic stays blocked until reconciliation and that an old permission cannot be reused.
- [BoundariesTest](../../backend/host/src/test/java/dev/safekin/service/BoundariesTest.java) verifies the seven modules with Spring Modulith and checks controller dependencies with ArchUnit. Use this test and the modules' `package-info.java` files when deciding where a new capability belongs.

For a hands-on run, use the [two-account walkthrough](../../TESTING.md). This is a local synthetic trial. The service sees dates, metric names and relationships. The browser also depends on the integrity of the delivered JavaScript. See the [trial limits](../architecture/family-trial.md) and [verification record](README.md) before evaluating a hosted design.
