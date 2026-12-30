# Test SafeKin

For a short exercise with **no phone, account or cloud setup**, [run the reporting lab](README.md#try-the-reporting-lab) using Docker Compose. It compares a missing day with a recorded zero. The [test and evaluation record](docs/verification/reporting.md) covers its API, PostgreSQL roles, browser and Terraform checks. The Windows launchers below run separately.

Choose [the public walkthrough](https://safekin-demo.vercel.app/) for a fictional tour, [hosted family sharing](docs/verification/hosted-staging.md) for the prepared Windows sender and two test accounts, or [the private phone and watch guide](docs/verification/phone-to-play.md) for a physical test. The private apps cannot sync to the website. The instructions below run the **local** lab.

Use fictional entries only. Start with the signed-in family trial to test the complete sender, Spring Boot service and caregiver browser together. The offline phone and watch, Health Connect and anonymous browser exercises run independently. There are no emergency alerts or diagnostic features. Never use a personal Google account on these emulators.

## Start on the prepared Windows workstation

| Action | How |
| --- | --- |
| Prepare the private phone pilot | [Build-PrivatePhone.cmd](Build-PrivatePhone.cmd) creates and verifies a separate, signed APK. Follow the [first phone check](docs/verification/private-phone.md). No emulator writer, web service or family account is needed. |
| Add the private watch companion | Follow the [private pair guide](docs/verification/private-pair.md). [Check-PrivatePair.cmd](Check-PrivatePair.cmd) verifies both files. [Build-PrivatePair.cmd](Build-PrivatePair.cmd) creates a matching phone upgrade and watch APK. No device is installed or account created by these commands. |
| Check this computer | [Check-SafeKin.cmd](Check-SafeKin.cmd) checks the running services, five debug packages and emulator profiles. When the private package is present it also verifies the checksum, pinned signature and APK policy. It works with the services stopped and does not show codes or reset the trial. |
| Test signed-in sharing | Double-click [Test-Family.cmd](Test-Family.cmd) for the desktop sender and temporary accounts. Follow [Try family sharing](#try-family-sharing). |
| Open the caregiver window again | Use [Test-Caregiver.cmd](Test-Caregiver.cmd) while the family lab is running. Closing the last caregiver window can clear its keys. You may need to pair again. |
| Use an emulated phone as sender | On a fresh start use [Test-Android-Family.cmd](Test-Android-Family.cmd). To switch from the desktop, close its sender and follow the [reset instructions](#use-the-android-sender-instead). This replaces the trial accounts and database. |
| Send approved emulator Health Connect days | On a fresh start use [Test-Health-Family.cmd](Test-Health-Family.cmd). Follow [the Health Connect sender steps](#use-the-health-connect-sender-on-the-emulator). Only fictional records from the test writer exist on that emulator. |
| Open the anonymous web lab | Double-click [Start-SafeKin.cmd](Start-SafeKin.cmd). If already running, open [SafeKin on this computer](http://127.0.0.1:4173/). Use this exact address. |
| Launch the phone and watch | Double-click [Test-Android.cmd](Test-Android.cmd). Allow a few minutes for a cold start. The launcher checks both emulator names and connects a developer cable on loopback. |
| Test the Health Connect reader | Double-click [Test-Health-Connect.cmd](Test-Health-Connect.cmd). SafeKin Local has separate storage. The synthetic writer only runs on an emulator. |
| Inspect fictional visit files without a device | Double-click [Test-Visit.cmd](Test-Visit.cmd) for [example reports](#generate-visit-examples) in two paper sizes and all seven CSV datasets. |
| Stop | Close the desktop sender, account terminal and both emulator windows. Double-click [Stop-SafeKin.cmd](Stop-SafeKin.cmd) to stop the web server, local identity service, Spring and the disposable databases. Close the browser tab to drop its in-memory state. |
| Start over | Reload the browser to drop its example key. In SafeKin Lab choose Settings, Reset lab examples. This clears the phone lab profile and link. On the watch choose Unlink watch to clear its own link and queue. The Health Connect writer has separate removal buttons. Force-stopping either Android app keeps its local data. |

## Try family sharing

Use a trusted computer and fictional entries. Close any previous SafeKin trial windows first. The launcher opens the wearer and caregiver in [separate Chrome profiles](docs/architecture/family-trial.md#separate-browser-windows) and requests Incognito windows. Keep the caregiver window open throughout. Two tabs in the same profile can cause a sign-in conflict. The terminal shows both factors for each temporary account. Keep the terminal and any copied codes private. Never use a real password or an actual family member’s information.

1. **Start the sender.** Double-click [Test-Family.cmd](Test-Family.cmd). Keep the sender and accounts windows open. Click **Sign in as wearer** and use the `wearer` row on the sign-in page at `localhost:18880`. The terminal columns are username, password and a six-digit code. Press Enter in that window for current codes. Use [Test-Accounts.cmd](Test-Accounts.cmd) if it closed.
2. **Choose a scope.** Select both Steps and Sleep sessions, and choose 14 days. Click **Create invitation**, then **Copy invitation**. Use **Open caregiver view** or [Test-Caregiver.cmd](Test-Caregiver.cmd) to open the separate caregiver window. Leave the sender open.
3. **Use a separate identity.** Click **Sign in as a caregiver**. This time use the `caregiver` row. Give the browser its own new test unlock phrase of at least 12 characters. This protects the browser keys and is separate from sign-in. Paste the 43-character invitation and choose **Review invitation**. The invitation works once for 15 minutes.
4. **Check both screens.** Click **Check for request** on the sender. Compare the caregiver identifier, categories, dates and expiry in person. Each screen now shows its own 43-character pairing code, which differs from the invitation. Enter the sender's code under **Code on the sender** in the browser and choose **Confirm pairing**. Then enter the browser's code in the sender, tick the confirmation and click **Approve and publish**. Spaces are ignored and capital letters matter. Each side refuses a code that differs from its own, so a refusal means a typing mistake or two screens that really differ. If the screens differ, reject the request. No camera is needed. Leave both windows open until delivery is confirmed.
5. **Inspect the summaries.** Click **Open overview** in Chrome. Switch metrics, compare the chart with the table, then open **History** for the 14-day range and try **Custom**. Test **Lock**, unlock with the local phrase and return through **View summaries**. A missing day is distinct from a reported zero.
6. **Change what the caregiver can see.** On the sender, correct the latest steps day, then withdraw it. Look for a changed total followed by **Day withdrawn**. Revoke caregiver access and confirm. The open view should close and remove its table. A pending withdrawal still needs a server response. Retry if interrupted. Someone who received a value can keep a copy.
7. **Finish.** Sign out of the caregiver view, close the sender and account terminal, then close all SafeKin Chrome windows. Clear copied test codes. Use [Stop-SafeKin.cmd](Stop-SafeKin.cmd) to shut down local services. Server reset does not clear browser profiles, clipboard history, Android profiles or exported copies. Sign-out locks the vault and ends the session on the sign-in page. Every caregiver sign-in asks for the password and code again. If browser policy keeps site data, the encrypted keys, pairing digest and hashed revision checkpoints may persist. The lab never deletes Chrome folders.

### Use the Android sender instead

Start with [Test-Android-Family.cmd](Test-Android-Family.cmd) on a fresh trial. If the desktop trial is already prepared, close the desktop sender and use [Reset-Android-Family.cmd](Reset-Android-Family.cmd). Wait for SafeKin Sender on **SafeKinPhone** and a separate caregiver window. Leave it open. Press **Sign in on computer**, then double-click [Sign-In-On-Computer.cmd](Sign-In-On-Computer.cmd) within three minutes. Use the `wearer` row in the new wearer window. Continue at step 2 using the emulator for the sender controls. The caregiver signs in separately on the PC. If clipboard sharing is unavailable, enter the full invitation, including capitalization, by hand. The computer sign-in path is the tested one.

SafeKin Sender is a dedicated emulator app with no Health Connect permission. It shares only the packaged [fictional series](contracts/fixtures/visit.json), remapped to recent completed New York days. The offline phone and watch apps have no connection to this trial. The API and Keycloak are forwarded only to the named emulator. No phone pairing with a real person is required.

On this sender, a correction or removal stops for review. Check the day, then tap **Send pending update**. To test recovery, close and reopen the sender after preparing a correction, leaving the service and caregiver browser open. Sign in as the original wearer, choose **Check current sharing**, confirm the old total is still visible and send the pending update. Opening the app alone must never publish. A saved comparison that is still pending requires another comparison and approval.

### Use the Health Connect sender on the emulator

SafeKin Health Sender is a second emulator-only app. It reads steps and sleep sessions from that emulator's Health Connect, shows the daily totals it would send and publishes only after that review. The plain sender, SafeKin Local and the private phone builds are unchanged and still cannot do this. Use fictional records only. The app refuses to start on a physical phone.

1. Close any desktop or Android sender. Double-click [Test-Health-Family.cmd](Test-Health-Family.cmd) on a fresh trial, or [Reset-Health-Family.cmd](Reset-Health-Family.cmd) to replace a prepared trial. The reset removes the other sender from **SafeKinPhone**, because both answer the same sign-in return address. It also installs the test writer.
2. Open **SafeKin Test Writer** on the emulator, allow its write access and choose **Insert examples**.
3. In SafeKin Health Sender, sign in on the computer as in the Android steps above. Choose the categories and days, then **Allow in Health Connect** and grant read access to steps and sleep.
4. Choose **Read phone records**. Check the listed days. A day without a usable total says so and is not sent. **Create invitation** unlocks only after this list is shown for the current choice.
5. Continue at step 3 of [Try family sharing](#try-family-sharing). The caregiver view shows the emulator's totals. **Send current steps for latest day** reads Health Connect again before it prepares a correction.

To go back to the plain sender use [Reset-Android-Family.cmd](Reset-Android-Family.cmd).

### Recovery during a trial

| Symptom | What to do |
| --- | --- |
| A rotating code expired | Press Enter in the account terminal. Wait for a new time window if the current code was already used. |
| The issuer says another user is signed in | Close all SafeKin Chrome windows. Use the sender for wearer sign-in and [Test-Caregiver.cmd](Test-Caregiver.cmd) for the caregiver. If you had already paired the browser, reset the disposable trial and pair again. Check that Chrome policy permits separate local profiles. |
| Approval or a sensitive action needs fresh sign-in | Sign in again with the same account. The assurance window is five minutes. A grant in this trial lasts one hour. |
| The screen locked or lost connectivity | Return to the foreground, reconnect, sign in or unlock, and choose the approved person again. The browser must check access again. |
| Android delivery interrupted | Reopen [Test-Android-Family.cmd](Test-Android-Family.cmd) without resetting. Use the original wearer, then **Check current sharing**. Retry the delivery or send the pending update. If sharing changed or expired, use the access controls. A desktop sender needs its original process. |
| Android withdrawal still pending | Reopen [Test-Android-Family.cmd](Test-Android-Family.cmd) without resetting. Sign in as the same wearer and retry the original action. If the sender says the retry could not be saved, keep it open. Access can continue until Spring confirms withdrawal. |
| Other lost sender state, local keys lost, trial ended or switching sender type | Close all sender and account windows, then use [Reset-Family.cmd](Reset-Family.cmd) for desktop or [Reset-Android-Family.cmd](Reset-Android-Family.cmd) for Android. Each reset discards the trial database and regenerates all four test identities. Start again with a fresh browser profile. |
| Port or emulator check failed | Use [Check-SafeKin.cmd](Check-SafeKin.cmd) first. Close the previous lab with [Stop-SafeKin.cmd](Stop-SafeKin.cmd) and retry. Leave unrelated processes alone. Check the ports below. |
| Family service unavailable | Run [Check-SafeKin.cmd](Check-SafeKin.cmd). For a service error, note the random request reference if shown. Keep credentials, logs, screenshots and data private. A pending withdrawal still allows possible access. Reconnect, retry and wait for confirmation. |

## Five-minute walkthrough

1. **Home.** Look for 3,800 steps on Dec 7. The Dec 4 gap stays visible. Choose **Table** to read the numbers. The recent median is 3,900 across six days. The prior median is 5,200 across 26 days. The change is 25% lower. These are fictional observations.
2. **Explore the data.** Choose **Corrected** for a recent median of 4,050. **Zero steps** gives 3,800 across seven days. **More gaps** leaves four recent days, which withholds the comparison. Return to **Original**.
3. **Watch and Journal.** In the browser, select **Try watch mark**, mark twice, undo one and simulate receipt. Open the journal and add a sample cuff reading. Go to **Reports**. Journal entries start excluded. Check the box, enter **Visit Mode** and confirm that both entries appear. Exit to edit. These interactions work offline once the page is loaded.
4. **Family.** Choose steps or sleep and grant temporary access to fictional Alex. Open the caregiver view, check the date and switch between chart and table. Return to owner controls and withdraw access. Wait for confirmation. To test failure, use the browser's offline emulation before withdrawal, then reconnect and retry. Keep this tab open until finished.
5. **On the Android phone**, choose **Prepare visit report** and **Save preview on phone**. Return Home, reopen it, exit Visit Mode, then try a step correction under Settings. Return to **Original example**. A correction invalidates the saved selection. At large font sizes use the **Navigate** menu.

### Check the sleep example on the lab phone

1. Choose **Measurement**, then **Sleep sessions**. The latest night has light, deep, REM and awake time, plus a 15-minute unclassified gap. Five of the seven closed dates have specific stage estimates.
2. Choose **Review sleep history**. Under **Sleep view**, select **REM**. Look for the difference between a day with no session and a session with no stage information. Return to **All stages** to see all durations.
3. Choose **Blood oxygen** under **Measurement** and check the value, timestamp and source. The points are individual examples. No reading fills the time between them.
4. Choose **Prepare visit report** and select **Sleep**. The estimated stage choice starts on. Under **Choose sections and context**, select the measurements you want. Leave **Include retained detail** off. Check that the review includes the selected daily values, excludes unrelated measurements and omits the raw intervals.

### Generate visit examples

Double-click [Test-Visit.cmd](Test-Visit.cmd) to create a fresh folder and select `summary-LETTER.pdf` in File Explorer. The launcher checks the expected file set, the example labels and the CSV counts. You can close the folder without changing the phone or family trial. Each run makes a separate copy, which you can delete when finished.

For the same generator from a terminal, run this from the repository root with JDK 25 and the Android SDK configured as described in [rebuilding](#rebuild-and-verify).

```powershell
.\android\gradlew.bat -p android :feature:reports:renderVisit
```

The [developer task](android/feature/reports/src/test/kotlin/dev/safekin/reports/RenderVisit.kt) runs the report tests and prints a new folder under `%LOCALAPPDATA%\SafeKin\examples` on Windows. It uses the packaged fictional fixture. It takes no personal input and does not contact a phone or family service. Open `summary-LETTER.pdf` first, then compare `full-LETTER.pdf` with `daily.csv`. A4 variants and separate activity, pulse, cuff, sleep session and sleep stage files are included. On the complete example, the last source records ended at 06:05 for steps, 06:00 for sleep and 06:05 for heart rate in New York on December 7. The time of a heart rate sample can differ from the end of its source interval. Each CSV row is marked `EXAMPLE`. This task is separate from the restricted export controls in SafeKin Local.

The separate seven-day example, `sleep-LETTER.pdf` or `sleep-A4.pdf`, has six dates with sessions and five with light, deep or REM estimates. It includes a missing night, a night without stages and partial stage coverage. Its 16 individual fictional blood oxygen and respiratory rate readings appear separately in `wearable.csv`. The PDF uses daily summaries.

### Offline visit and export

In SafeKin Lab, open Journal and fill a sample note or paired cuff reading. Save it, then use Reports. Choose your dates and expand **Choose sections and context**. Notes start unchecked. Select only the entries you want. The optional detail switch exposes available sample, activity, session and stage datasets. Choose **Review selection**. Visit Mode is read-only.

**Preview PDF or CSV** builds the exact local artifact. Check the page as text, switch paper size or include the appendix. A summary that will not fit requires a new selection. CSV lets you inspect one dataset at a time. In SafeKin Lab, save only fictional files to the emulator's Downloads folder. Keep the suggested file name and finish within two minutes. Check the confirmation, cancel another save and verify the existing file is unchanged. A separate share action temporarily grants read access for up to two minutes. A receiving app may retain a copy. SafeKin Local and SafeKin Private preview files without external handoff.

### Paired watch trial

- **If the watch already shows Mark this moment**, tap it. Keep SafeKin Lab on the phone running for this emulator test. Look in Journal under Watch moments. Add an independent note if desired. Raw marks are excluded from reports.
- **If it shows Connect phone**, open SafeKin Lab on the phone. Scroll down in Settings to Companion watch. Tap Pair a watch, then Start setup. On the watch choose Connect phone and Lab phone. Compare both phone and watch codes on both screens. Only if all groups match, select Codes match on emulator on the phone, then scroll to Codes match on the watch. The setup window expires after three minutes. Cancel on both screens and retry if needed.
- To check disconnected use, run `powershell.exe -NoProfile -File .\android\Connect-Lab.ps1 -Disconnect`. Mark twice. Restart the watch app and verify that two marks remain pending. Run the same command without `-Disconnect` and tap Retry. The developer connection is limited to these named emulators. Physical Wear OS routing is a separate test.
- The lab uses Dec 7 for watch marks and Dec 8 at noon for phone receipts to align with the bundled example. Matching these times to the example measurements cannot establish a cause.

### Private phone and watch

For the Galaxy Watch Ultra, use the [private installation and test guide](docs/verification/private-pair.md). These files belong on two different devices. [Check-PrivatePair.cmd](Check-PrivatePair.cmd) verifies the saved pair. [Build-PrivatePair.cmd](Build-PrivatePair.cmd) produces a fresh pair when needed. Both keep the standalone phone package intact. Companion setup is optional. The watch can mark a time without granting health access or enabling family sharing.

These checks use separate test profiles and fictional data. Run one at a time from the repository root in PowerShell.

| Command | What it checks |
| --- | --- |
| `.\android\Verify-Instrumentation.ps1 -Scope Pair` | Phone credential cancellation and approval on a disposable emulator, the paired receiver, the encrypted watch queue and Wear controls. |
| `.\android\Verify-Instrumentation.ps1 -Scope PairSmoke` | The locally signed packages, installed hashes, a phone upgrade if the standalone file is present, and a watch with no approved phone. |
| `.\android\Verify-Instrumentation.ps1 -Scope Delivery` | Lab code comparison, offline taps, a cold boot from a temporary watch disk, retry, journal counts and unlinking. No previously paired profile is required. |

Only the lab test uses an ADB relay. The signed pair uses the [Wear OS Data Layer](https://developer.android.com/training/wearables/data/overview), which can route messages through Google servers. Bluetooth, reconnection, the physical watch and power use need a [separate check](docs/verification/device-check.md#companion-observations).

### Health Connect trial

Use the **SafeKinPhone** virtual device only. The separate writer is test tooling. Never install it on a phone with personal data. SafeKin Local reads Health Connect through the system permission screens. Neither app is a production release.

1. In the emulator launcher open the test writer. Allow its three test writes, then choose **Insert examples**. The writer uses stable synthetic IDs for yesterday.
2. In SafeKin Local, start without permissions if prompted. In Settings enable Steps, Sleep sessions and Heart rate one at a time. Read the purpose, continue and allow each category. For a repeat test, scroll to **Refresh enabled categories** on Home.
3. Switch measurements. On a clean emulator with only the writer, expect 3,210 steps, a seven-hour session and three pulse samples with median 76 bpm. The comparison lacks enough coverage.
4. Save a preview. In the writer choose **Correct example** and refresh on the phone. Look for 4,570 steps and no saved preview. Choose **Remove test step record** and refresh. Look for **No record** and **No observations**. Use **Remove all three examples** to clean up or insert them again.
5. Turn off specific imports in Settings. Revoke the corresponding system permissions in Health Connect when finished. Erasure in one app does not erase another app's records.

## Local verification

The [verification record](docs/verification/README.md) lists the outcomes and remaining gaps. On this workstation, double-click [Verify-All.cmd](Verify-All.cmd) for the full automated build and check. Plan for roughly 15 to 25 minutes on the prepared workstation. The first build on a new computer can take longer. Close any sender, test account windows and SafeKin tabs first. Confirm the reset only if you are finished with the current disposable trial.

This command restarts local services, inspects nine Android packages, generates a fresh set of [example visit files](#generate-visit-examples), runs tests on two separate virtual devices, verifies the Spring applications and tests the desktop and Android senders in Chrome. It resets only the disposable family trial and browser lab. It leaves a fresh desktop trial. The watch delivery and Health Connect walkthroughs below use the regular named emulators and require your earlier pairing and permissions.

```powershell
.\infra\local\Verify-Source.ps1
.\android\Verify-Instrumentation.ps1
.\SafeKin.ps1 -Android
.\android\Verify-Emulators.ps1 -Delivery
.\SafeKin.ps1 -HealthConnect
.\android\Verify-Health-Connect.ps1
```

To repeat the 16 import checks on a separate virtual phone, run `.\android\Verify-Instrumentation.ps1 -Scope Imports`. The scripted provider exercises late stage updates, deletion, corrected timestamps, unsupported readings and permission changes. The Health Connect walkthrough above uses Android's system service with the test writer.

For a clean start without Health Connect access, run `.\android\Verify-Instrumentation.ps1 -Scope Local`. This uses the isolated verification profile. It starts with no permissions, cancels the steps and blood oxygen disclosures, creates a fictional note, selects it for Visit Mode, reviews a PDF and checks that external handoff stays disabled.

For text scaling and tap targets, run `.\android\Verify-Instrumentation.ps1 -Scope Phone` and `.\android\Verify-Instrumentation.ps1 -Scope Wear`. The phone tests use 200% text for the visit and confirmation controls. The round watch test uses 150% for a simulated pending mark and actions. These tests leave the walkthrough profiles alone.

In Journal, turn on **Show all retained dates** to browse older entries. In Reports, choose **Choose sections and context**, select individual notes across pages and review the result. Changing dates clears those choices. The **Since previous appointment** shortcut uses the displayed date even when it is not saved. Run `.\android\Verify-Instrumentation.ps1 -Scope Journal` to repeat the database, phone and link checks with fictional data.

On December 15 the tests used Chrome, an API 36 Android phone emulator and a round Wear OS 6 emulator. The encrypted Room upgrade preserved the previous history. The developer cable carried an authenticated TLS exchange. A disconnected two-mark queue survived force-stop and reached Journal on retry. The Wear emulator logged a system sensor-service error at boot. SafeKin requests no watch sensors. This does not verify Bluetooth, the Google relay, Samsung synchronization or the physical Galaxy Watch Ultra. The [physical device checklist](docs/verification/device-check.md) starts with the existing apps and requires no SafeKin installation on a personal phone.

The automated browser checks cover light and dark views at desktop and 320 CSS pixels, doubled text and keyboard-only visit review, loss of connectivity, failed withdrawal, tampered data and recovery. The database checks cover session isolation, PostgreSQL row policies, payload size, duplicate submissions, expiry and withdrawal. The [Kotlin tests](android/core/domain/src/test) and [TypeScript tests](web/src/health.test.ts) exercise coverage and missing days.

## What runs

| Component | Implemented in the lab | Still requires production work |
| --- | --- | --- |
| [Phone](android/phone) | Compose, encrypted Room storage, Health Connect reads in Local, manual entries, selection, offline visit and tagged PDF and CSV in Lab | Device matrix, accessibility and print checks, independent security and data transfer review |
| [Watch](android/wear) | Wear Compose, paired encrypted [queue](android/checkin-contract), reboot-safe storage design and committed receipts on an emulator link | Physical pairing and relay, reboot, power and recovery trials |
| [Web](web/src) | React, strict TypeScript, a local wearer walkthrough and read-only caregiver exercise, chart and equivalent table, browser encryption | This anonymous walkthrough is separate from the signed-in trial |
| [Anonymous service](backend/src) | Spring MVC, Security, JDBC, Flyway and PostgreSQL 18 with a single browser sandbox | Isolated teaching exercise only |
| [Family sender](tools/family-client) | Shared Java client, [emulator](android/publisher) and [desktop](backend/publisher), device proof, two-way pairing code entry, fixed-size encrypted revisions, an emulator-only Health Connect reader, manual Android recovery of encrypted requests and withdrawal after restart | Unattended delivery, independent protocol review, real device recovery and consent review |
| [Caregiver](web/src/app) | Separate sign-in, browser vault, scoped live summaries, accessible table, lock and sign-out | Trusted production client delivery, independent recovery review, device and assistive technology matrix |
| [Family service](backend/host) | Seven Spring modules, role separation, transactional row policies, event stream and session checks on a [disposable host](backend/trial) | Hardened infrastructure, operational drills, external security and privacy reviews |

### Signed-in trial at /family

See the [family test boundaries](docs/architecture/family-trial.md) and the **Family trial** tab on the [map](docs/architecture/system-map.html). The browser at `127.0.0.1:4173` uses a server session. Spring listens on `127.0.0.1:18766` and has a separate management port 18767. Local Keycloak uses `localhost:18880`. The wearer's test login uses port 18882 during sign-in. Each PostgreSQL instance has its own dynamic loopback port. These development profiles use local HTTP. Do not expose, tunnel or deploy them.

### Anonymous exercise at /

The [lab API](contracts/lab.openapi.json) is intentionally separate from the [planned API](docs/architecture/api.md). Vite serves the built client on IPv4 loopback port 4173 and proxies the lab paths to Spring on 18765. Embedded PostgreSQL uses a dynamic loopback port. Use only on a trusted development computer. Never expose these ports, tunnel them or deploy this profile.

**What leaves the tab.** Explicit approval sends a single 35-day synthetic series encrypted in the browser with a random in-memory AES-GCM key using compact JWE. The API sees the metric, identifiers, time, encrypted size and session metadata. The key, journal and clear readings stay in the tab. The offline Lab and Local apps have no internet permission. The separate SafeKin Sender targets the family API only.

**What a grant proves.** Both roles use the same anonymous HTTP session. The browser rechecks access on opening, on return from a hidden tab and every 15 seconds while visible. Reads expire after 15 minutes. A confirmed withdrawal clears the ciphertext field. A receipt prevents a replay from reinstating it. Expiry blocks reads but does not erase database files. Session loss can prevent further control of a grant. Restarting creates a new database. Temporary files may remain after a forced stop. There is no production account security or end-to-end device pairing in this exercise.

## Rebuild and verify

For the signed-in desktop scenarios, [Verify-Family.cmd](Verify-Family.cmd) creates fresh disposable accounts before each test. It finishes with a new empty trial. Close the sender first. For a full rebuild and emulator verification use the command below. It resets the temporary family database and identities, rebuilds the local browser lab and runs the Android sender on SafeKinPhone. It does not erase the offline phone profiles. The Android scenarios cover an interrupted correction, same-device reauthentication, a queued change followed by an offline withdrawal, and removal of published data. Each explicit Android reset clears the SafeKin Sender test package only.

```powershell
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\infra\local\Verify-Family.ps1 -Reset -Build -Android
```

Add `-HealthSender` to also run the [Health Connect sender scenario](web/trial/verify-health.mjs). [Verify-All.cmd](Verify-All.cmd) includes it. It grants the test writer and the Health Sender their permissions with adb on SafeKinPhone, which a person does by hand in the walkthrough. It then reads the writer's examples, refuses an invitation until the days were listed, pairs with typed codes, sends a changed record as a correction and revokes access. It removes the Health Sender from the emulator when it finishes.

For hosted synthetic staging use [Staging-Accounts.cmd](Staging-Accounts.cmd) with [Test-Staging.cmd](Test-Staging.cmd). `.\backend\gradlew.bat -p backend :host:test :trial:integrationTest` covers the deployment rules, the gateway header, the probe paths, the database jobs and the packaged jar. `node deploy/gateway/check-routes.mjs <nginx binary>` checks the gateway routes. See the [staging files](docs/architecture/deployment.md#staging-files) and the [deployment folder](deploy/README.md).

Run these commands in PowerShell from the repository root. The Windows helper uses a workstation-local JDK and Android SDK under `%LOCALAPPDATA%\SafeKin\tools` when present. It does not change the machine-wide PATH. Logs and process IDs stay in `%LOCALAPPDATA%\SafeKin\run`. Building restarts the local lab and discards its active database.

```powershell
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\SafeKin.ps1 -Build
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\SafeKin.ps1 -Android -Build
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\android\Verify-Emulators.ps1
Set-Location web
npm.cmd run verify
npm.cmd run e2e
npm.cmd audit
Set-Location ..
```

The [launcher checks](infra/local/LabRuntime.ps1) match the current build path, process and exact loopback ports before reusing the services. Run one SafeKin checkout at a time. If the [read-only check](infra/local/Check-Lab.ps1) shows a conflict, finish the previous lab from its own checkout. Do not type test codes into an unverified sign-in page. These checks assume a trusted operating system and user account. [Check-SafeKin.cmd](Check-SafeKin.cmd) also compares the checkout and built files with the last successful full verification.

The [local record](tools/verification_state.py) stores two SHA-256 digests, a version number and a UTC completion time in `%LOCALAPPDATA%\SafeKin\run\full-check.json`. It covers every nonignored Git source file, including new files and documentation, plus the six APKs, two server jars, desktop sender jars and built web pages and assets. A change during the suite prevents a new record. The status check reports later changes without starting or resetting anything. Close the test windows and run [Verify-All.cmd](Verify-All.cmd) when ready to recheck. The record is unsigned. It cannot prove who built the code, which artifact an existing process loaded or the integrity of the operating system, installed tools or browser.

On another Windows workstation install Git, Python 3.11 or later, JDK 25, Node 24 with npm, Chrome, Android SDK Command-line Tools, Platform Tools, Android Emulator, platform 37.2 and build tools 37.0.0. Set `JAVA_HOME` and `ANDROID_HOME`. Use a normal non-admin account with hardware virtualization available. The first build needs internet access for dependencies.

In Android SDK Manager, review the licenses and install both API 36 x86_64 images, `system-images;android-36;google_apis;x86_64` and `system-images;android-36;android-wear-signed;x86_64`. The [emulator helper](android/Prepare-Emulators.ps1) creates missing SafeKin profiles under `%LOCALAPPDATA%\SafeKin\avd`. It leaves existing profiles in place. The phone and watch must be different devices because the two lab APKs share the application ID `dev.safekin.trial`. Do not install the test writer on a personal phone.

The scripts use ports 5562 and 5564 for the walkthrough pair and 5572 and 5574 for the isolated test profiles. A first boot can take several minutes. Keep production signing keys, accounts and health records outside the lab.

```powershell
.\backend\gradlew.bat -p backend check :bootJar :trial:bootJar :publisher:installDist
.\android\gradlew.bat -p android :spotlessCheck :verifyModuleBoundaries :core:link:testDebugUnitTest :core:domain:check :feature:reports:test :checkin-contract:test :phone:test :phone:assembleLabDebug :phone:assembleDeviceDebug :phone:assembleDevicePilot :wear:assembleDebug :test-writer:assembleDebug :publisher:assembleDebug :publisher:assembleHealth :phone:lintLabDebug :phone:lintDeviceDebug :phone:lintDevicePilot :wear:lintDebug :publisher:lintDebug :publisher:lintHealth :test-writer:lintDebug
Set-Location web
npm.cmd ci --ignore-scripts
npm.cmd run contracts:check
npm.cmd run verify
Set-Location ..
```

The [emulator smoke check](android/Verify-Emulators.ps1) restarts the two example apps on the dedicated virtual devices, reads their accessibility trees and taps labeled controls. Use the default system font scale for the scripted pass. The larger-text and assistive technology checks are separate.

The backend tests use a separate temporary PostgreSQL instance. Browser tests expect the server running on port 4173. If another process already owns a required port, the helper stops startup. It will not replace that process. The phone and watch can run with both browser services stopped.

See the [UX map](docs/architecture/system-map.html), [release test plan](docs/architecture/testing.md), [security gates](docs/architecture/security-verification.md) and [research ledger](docs/research/evidence.csv). Passing local tests does not establish device support, clinical validity, accessibility conformance or release readiness.
