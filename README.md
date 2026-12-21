# SafeKin

An open-source project to help aging parents bring a clearer health history to their next doctor visit.

SafeKin will bring watch readings, home measurements and personal notes together on an Android phone. The planned first release is for adults aged 18 and older in the United States. The wearer can prepare a visit report offline without an account. Optional Spring Boot sharing starts with synthetic data. Real family access, including through a self-hosted service, depends on a separate [privacy and publishing review](docs/architecture/privacy-and-publishing.md).

**[Explore the live walkthrough](https://safekin-demo.vercel.app/)** with fictional steps, sleep, a visit report and simulated sharing. No account is needed. The separate [caregiver site](https://safekin-staging.vercel.app/family) uses a real Spring Boot service on Railway with test identities only. See [how the hosted test works](docs/verification/hosted-staging.md) and [how to install the private apps or prepare for Google Play](docs/verification/phone-to-play.md).

**Try SafeKin locally.** Follow the [testing guide](TESTING.md) with fictional data on a trusted Windows development machine. To test family sharing, open [Test-Family.cmd](Test-Family.cmd) and use the temporary wearer and caregiver accounts in their separate Chrome windows. The [Android sender walkthrough](TESTING.md#use-the-android-sender-instead) explains how to switch to the emulator and reset the disposable accounts. Try approving a date range, correcting a day, then revoking access while the chart is open.

The [offline phone and watch](Test-Android.cmd), [Health Connect exercise](Test-Health-Connect.cmd) and [anonymous browser demo](Start-SafeKin.cmd) run independently. Use [Test-Visit.cmd](Test-Visit.cmd) to [generate a fictional visit summary and CSV files](TESTING.md#generate-visit-examples) without opening an emulator. The signed-in trial publishes a packaged example or, from a separate emulator-only sender, totals from that emulator's Health Connect. Galaxy Watch Ultra capture, access to real health records by caregivers and public distribution are still pending. Use the [blank device checklist](docs/verification/device-check.md) to separate physical observations from emulator results.

**Test one private Android phone.** The [private phone guide](docs/verification/private-phone.md) covers the separate signed build, consent, local visit previews and checking the Samsung Health connection. This package works offline and cannot share with the caregiver website. Keep the emulator apps off personal devices.

**Add the optional watch companion.** The [Phase 2 guide](docs/verification/private-pair.md) covers the signed phone upgrade and the Wear OS app. **Mark this moment** stores a time offline and sends it to the approved phone when possible. No caregiver receives a mark. Real Galaxy Watch pairing, reconnects and battery cost still need physical tests.

**Rehearse the caregiver path with Health Connect.** [Phase 3](TESTING.md#use-the-health-connect-sender-on-the-emulator) adds a second emulator-only sender. It reads test writer records from the emulator's Health Connect, shows every daily total before anything is shared and publishes them encrypted to the caregiver browser. Each side now enters the other's pairing code. No app that can run on a real phone can upload. Real records stay closed until [Google Play answers the sharing question](docs/architecture/privacy-and-publishing.md#question-for-google-play) and an [independent security review](docs/architecture/security-verification.md#internal-protocol-review) is done.

### Explore the implementation

| Area | Start here |
| --- | --- |
| Spring Boot and PostgreSQL | [Trace a correction and revocation](docs/verification/backend-tour.md), [seven application modules](backend/host/src/main/java/dev/safekin/service), [migrations](backend/host/src/main/resources/db/migration), [disposable runtime](backend/trial) |
| End-to-end sharing trial | [Trust boundaries](docs/architecture/family-trial.md), [OpenAPI contracts](contracts/README.md), [sender](tools/family-client), [React dashboard](web/src/app) |
| Android and Wear OS | [Phone](android/phone), [local processing](android/core), [visit reports](android/feature/reports), [watch](android/wear) |
| Verification | [What passed locally](docs/verification/README.md), [run all local suites](Verify-All.cmd), [signed-in checks](web/trial), [device walkthroughs](android/Verify-Emulators.ps1) |

[Explore the architecture](docs/architecture/README.md) · [Interactive system map](docs/architecture/system-map.html) · [UI and accessibility](docs/architecture/ui-and-accessibility.md) · [Android design](docs/architecture/android.md) · [REST API](docs/architecture/api.md) · [Testing strategy](docs/architecture/testing.md) · [Observability and incident response](docs/architecture/observability.md) · [Privacy and Google Play](docs/architecture/privacy-and-publishing.md) · [Development standards](CONTRIBUTING.md) · [Research and sample report](docs/research/README.md)

## Why this exists

My dad is almost 70 and his health is declining. Between his watch, his phone and his blood pressure cuff, he already has a lot of information. At his next doctor visit, I want him to be able to show what changed, when it changed and what he was feeling at the time.

I want my dad to be able to take his history to an appointment, keep it if he changes devices and decide what I can see. With his permission, I should be able to check the latest shared information from my browser without borrowing his phone.

## Planned capabilities

- **Android** reads permitted steps, heart rate and sleep records from Health Connect. The wearer can add blood pressure readings and symptom notes. The first build targets Android 9 or later for compatibility testing. Background imports and online publishing each require a separate choice.
- **[Local history](docs/architecture/android-database.md)** lives in a separate encrypted database for each wearer. The wearer can adjust how long the phone keeps each category. Detailed readings start at 12 months. Daily summaries and manual entries stay until deleted by default.
- **[Visit reports](docs/architecture/visit-reports.md)** give the wearer a one-page summary, optional detail and measurement history offline. The wearer chooses the dates, identifiers and individual notes. Preview a PDF or structured CSV before sharing or saving it. A caregiver grant does not enable report export.
- **Spring Boot** manages optional encrypted uploads, access grants, corrections and audit records. Enabling sync alone gives no family member access.
- **[Hosting](docs/architecture/deployment.md)** starts with synthetic data on Railway and Vercel. Docker Compose is planned for local and self-hosted deployments. The current Windows trial runs directly on the machine. Real family sharing requires platform, legal, provider and security reviews.
- **Account and device security** uses Keycloak for online sign-in. Multifactor authentication is required, with passkeys preferred. The wearer verifies a caregiver's browser in person using a QR exchange. A new computer needs its own approval, even with the same account. [Pairing and recovery](docs/architecture/access-and-operations.md#adding-a-caregiver)
- **[Caregiver dashboard](docs/architecture/dashboard.md)** uses React, TypeScript and Vite. A caregiver signs in on an approved browser and views one person's shared history at a time. The first trial covers daily steps and sleep session duration, with accessible charts, tables and visible gaps.
- **Dashboard updates** use Server-Sent Events to tell an open browser to refresh its approved view. The browser rechecks access periodically, switches to polling if streaming fails and hides the view when access cannot be confirmed in time. The [API design](docs/architecture/api.md#dashboard-updates) keeps measurements and keys out of notifications.
- **Configurable online history** lets the wearer keep daily summaries online longer than detailed readings. Detailed sharing is a separate opt-in for supported measurements. The wearer chooses how long each kind stays on the host and who can see it. [Hosted storage and retention](docs/architecture/database.md)
- **One account can do both jobs.** You can share your own history with several people and follow updates from several loved ones. Everyone chooses independently who can see their records. Sharing with someone never grants access in return.
- **[Wear OS](docs/architecture/wear-os.md)** adds **Mark this moment**. Tap once to record the time, even away from the phone. The watch shows when the phone has saved it. Add context later on the phone. Google may relay the check-in. It never goes to the family dashboard. The offline report works without the watch app.

## Longer-term ideas

The following list records the broader vision. Each idea needs a supported data source, a reason to collect it and an appropriate review of privacy and safety. No emergency or disease detection features are planned for the first release.

**Vitals**
- Heart rate (resting, active, and trend)
- Heart rate variability
- Irregular rhythm and AFib notifications
- Blood oxygen (SpO2)
- Blood pressure
- Body temperature
- Respiratory rate
- ECG readings
- Blood glucose (CGM or manual)
- Weight and body composition

**Activity and mobility**
- Steps, distance, and active minutes
- Walking speed, step length, and double support time where available
- Walking steadiness and fall risk score
- Stair usage
- Time spent sitting versus moving
- Cardio fitness (VO2 max estimate)

**Safety**
- Fall detection alerts
- Crash detection
- SOS and emergency contact triggers
- Live location and location history
- Geofencing (home, doctor's office, church, anywhere that matters) with arrival and departure alerts
- Wandering detection for parents with cognitive decline
- Device battery and connectivity, so you know when the watch stopped reporting
- Check-in prompts and missed check-in escalation

**Sleep**
- Duration, stages, and consistency
- Overnight heart rate and SpO2
- Sleep apnea notifications
- Restlessness and time awake

**Medication and care**
- Medication schedule and adherence tracking
- Refill reminders
- Appointment calendar
- Symptom and pain journal
- Notes from visits and calls

**Cognitive and mood**
- Daily check-in prompts
- Mood and energy logging
- Optional simple cognitive tasks tracked over time

## Data sources to investigate

The initial path runs from the watch through Samsung Health and Health Connect on the phone. These are possible integrations for the broader project.

- Apple Watch and iPhone via HealthKit
- Wear OS, Samsung Galaxy Watch, and Android via Health Connect
- Fitbit
- Garmin
- Withings (scales, blood pressure, sleep mats)
- Oura
- Dexcom and Libre for glucose
- Bluetooth blood pressure cuffs, pulse oximeters, and scales
- Manual entry for anything without a sensor
- Provider records via FHIR where available

## Principles

**Privacy first.** Detailed records stay on the phone by default. The design requires end-to-end encryption of shared values and precise sample times between the phone and approved browsers. The service still sees sensitive metadata such as metric names, record types, dates and sharing relationships. No advertising or tracking SDKs. Disclose vendor routes and the contents of each export. See the [security review](docs/architecture/SafeKin-threat-model.md) for limits, including trust in the delivered browser app.

**If a device is lost.** The first release will require pairing again. Account recovery cannot recreate missing encryption keys. A replacement phone can rebuild only from sources still available to its owner. Some local history may be lost. [Recovery limits](docs/architecture/access-and-operations.md#lost-devices-and-recovery)

**The wearer decides.** Helping someone set up a phone grants no access to their records. The [privacy center](docs/architecture/privacy-and-publishing.md#privacy-center) will show what is shared, who can see it, when access expires and whether a request to stop sharing is pending or confirmed.

**Visible gaps.** Show when a source stopped reporting. A missing day cannot tell us how someone is doing.

**Trends over snapshots.** The [phone calculates daily results](docs/architecture/health-data.md) and compares periods on demand. Show dates, sources and gaps. If the sources changed or too few days qualify, explain why the report withholds a comparison. Leave medical interpretation to the clinician.

**Independence for the wearer.** Use large controls and readable text by default. Make it easy to mark a moment, see when it reaches the phone and check who has access. [Visit Mode](docs/architecture/ui-and-accessibility.md#visit-mode-and-documents) shows a reviewed report offline without exposing editing controls or sending a file.

**Data portability.** The wearer can save selected measurements as [structured CSV files](docs/architecture/visit-reports.md#csv-datasets). Selected journal entries can appear in a PDF. SafeKin keeps no automatic report archive.

## Roadmap

1. Verify which measurements reach the paired phone and document delays and gaps.
2. Extend the tested offline report from synthetic examples to a reviewed device workflow.
3. Review the local synthetic trial, including browser key management, live access withdrawal and device replacement, before any hosted pilot.
4. Test watch pairing, one-handed recording, battery use and recovery after a lost acknowledgement on the actual devices.
5. Prepare the local app for Google Play and publish a reproducible self-hosted release with a synthetic demo and a tested device list.
6. Open real family sharing only after the [platform and legal review](docs/architecture/privacy-and-publishing.md#family-sharing-review), [hosting review](docs/architecture/deployment.md#production-review) and [security checks](docs/architecture/security-verification.md) pass. Local use can launch independently.

See the [delivery criteria](docs/architecture/README.md#delivery-sequence) and [evidence ledger](docs/research/evidence.csv) for details.

## Contributing

See the [development standards](CONTRIBUTING.md). Feedback on everyday caregiver needs, device compatibility and the visit report is welcome now. Use fictional examples in public issues. Please leave real readings, reports and identifying details out.

If you work in geriatrics, home care, or nursing, input on which metrics genuinely predict decline (and which are just noise on a marketing page) would shape this more than any code.

## License

MIT.

## Disclaimer

SafeKin is designed to organize personal observations for discussion at a visit. It does not diagnose, treat, cure or prevent medical conditions. Consult a healthcare professional for medical advice, diagnosis or treatment. Do not rely on SafeKin for emergencies. Regulatory classification remains under review.
