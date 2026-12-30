# First physical device check

**Status on December 15, 2026.** The Galaxy Watch Ultra and its paired phone have not been verified. The [local checks](README.md) use virtual devices and fictional records. Keep the completed sheet private and outside the repository. A blank cell means untested.

Start with the observations below. The separate [private phone guide](private-phone.md) covers the signed phone package, first import, battery comparison, offline report and stop controls.

## Check what arrives on the phone

This step needs no SafeKin installation. The wearer decides whether to participate and can stop at any time. Use the normal device settings and the data already visible to the wearer. Do not enable a new measurement, change medical notifications, delete data, disconnect a safety feature or move an account for a test. Do not install the test writer or the synthetic sender on a personal device.

1. With the wearer, identify the phone model, Android version, watch model, Wear OS version and Samsung Health versions on both devices. On a private copy, record only those versions and general connection or battery settings. Leave out serial numbers, names, account details, exact dates, device IDs and readings.
2. Inspect Samsung Health on the phone. Check the existing Health Connect link and category access with the wearer. If access is off, record **off** and stop at that boundary. [Samsung's sync guidance](https://developer.samsung.com/health/health-connect-faq.html) describes the watch to phone to Health Connect route. It does not give this particular watch a delivery deadline.
3. Compare one ordinary daytime period and an overnight period in the two phone apps. Look for a category, writer, unit, time information and device metadata where the app exposes them. Use the table below. A field hidden by the interface remains unknown. The first time you see a record gives only an upper bound on arrival time.
4. If an ordinary interruption occurs, check again after normal reconnection. Record whether an earlier gap filled, stayed open or could not be assessed. Never infer a zero from an absent day or use this test to evaluate anyone's health.

Use **seen**, **absent**, **off**, **hidden** or **not checked**. For delay use **under 15 min**, **15 to 60 min**, **over 60 min** or **unknown**. These ranges record what was observed. SafeKin cannot promise a particular delay.

| Check | Samsung Health on phone | Health Connect | Fields exposed | Delay bin | After reconnect |
| --- | --- | --- | --- | --- | --- |
| Daytime steps | | | | | |
| Timed heart rate samples | | | | | |
| Overnight sleep session | | | | | |
| Sleep stage intervals | | | | | |
| Light, deep and REM supplied separately | | | | | |
| Awake states, unspecified sleep and gaps | | | | | |
| Blood oxygen points and their timestamps | | | | | |
| Respiratory rate points | | | | | |
| Reported resting heart rate and RMSSD | | | | | |
| Skin temperature change, site and baseline | | | | | |
| Other chosen activity or body measurements, one row per type | | | | | |

[Phone steps](https://developer.android.com/health-and-fitness/health-connect/features/steps) can be part of combined totals. Check for another writer before attributing a total to the watch. Sampling gaps cannot establish wear duration. A session can include awake time. Record the availability of stages separately from the session. See [evidence S01, S02, S07 to S09](../research/evidence.csv).

Record availability separately for each field. A chart in Samsung Health can contain information the app does not write to Health Connect. A session with a start and end can have no light, deep or REM intervals. An overnight oxygen summary does not establish the presence of timed points. Leave any value, score, screenshot or personal record off this sheet.

## Test SafeKin separately with fictional data

Use the [Windows lab](../../TESTING.md) for these tasks. Mark each **passed**, **failed** or **not tested**, with the build and whether the result came from an emulator or a dedicated test device. Do not attach an actual report, account window, screenshot, log or exported database to an issue.

| Task | Expected observation | Result |
| --- | --- | --- |
| Decline an import | Manual entry and visit preparation remain available without an account. | |
| Review sleep stages | Check an overnight session and a nap on their end date. Verify each stage, unclassified time, a session without stages and a late correction. A missing night shows a gap. | |
| Limit a report | Select Sleep, then turn estimated stages off. Check the phone, PDF and CSV for omissions. Select a separate reading and verify that unrelated categories and raw intervals stay out. | |
| Correct and delete a fictional record | A saved visit becomes stale. A deleted total leaves a gap. | |
| Read an offline visit | The question, dates, sources, units and gaps are legible. Unselected notes and watch marks stay out. | |
| Try larger text and TalkBack | Find the latest import, navigate the date range and leave Visit Mode without help. | |
| Save two offline watch marks | Pending marks survive restart. Receipt appears only after phone acceptance. | |
| Revoke synthetic family access | Pending is distinguished from confirmed. A confirmed withdrawal closes the caregiver view. | |

## Companion observations

Use the [signed private pair guide](private-pair.md) and a private blank copy of this sheet. Use fictional marks only. Record **pass**, **fail** or **not tested**. For transport, use **nearby**, **remote**, **fully disconnected** or **unknown**. Never infer the route from a Bluetooth icon.

| Check | Observation to record | Result |
| --- | --- | --- |
| Installation and consent | Matching build roles, normal phone pairing, relay disclosure, cancellation, confirmation on each device | |
| Authentication | Cancel phone authentication once. Approval must require a fresh credential or strong biometric and a separate watch confirmation. | |
| Nearby delivery | Number of taps and entries, approximate delay, original offset and separate receipt visible | |
| Offline capture | Two waiting marks, no success until a phone response, count after watch restart and first unlock | |
| Reconnection | Approximate delay, whether Retry was needed, no duplicates after another restart | |
| Unlink | An old watch cannot add another mark. Past phone entries remain. Waiting copies can be cleared on the watch. | |
| Independence | No health permission needed to mark a time. No automatic report or family entry. | |
| Usability | One-handed reach, large text, TalkBack, feedback, locked surface and off-wrist behavior | |

### Power comparison

Keep ordinary watch settings and use comparable periods without charging. Record the approximate duration, start and end percentages, tap count, charging interruptions, connection conditions and any unusual activity. Leave a row untested if this would interfere with normal use. A difference in percentage points divided by hours gives an approximate hourly rate. Repeat comparable periods before drawing a conclusion. A charged or dissimilar period is not comparable.

| Period | Duration | Start and end battery | Taps and retries | Connectivity and differences |
| --- | --- | --- | --- | --- |
| Day without companion | | | | |
| Day with companion | | | | |
| Night without companion | | | | |
| Night with companion | | | | |

## What still needs the actual hardware

Use an isolated test profile and a reviewed device build for companion tests. Check one-handed input, haptic feedback, large text, TalkBack, screen-off privacy and ordinary daytime and overnight battery impact. Exercise direct Bluetooth delivery and complete disconnection separately. The [Wear OS Data Layer](https://developer.android.com/training/wearables/data/overview) may route traffic through Google when direct Bluetooth is unavailable. A successful emulator cable exchange cannot establish which physical path worked.

Keep private findings on the device owner's side. A sanitized project note can describe software versions, whether a category was available, an approximate delay bin and a reproducible issue using invented values. No single result establishes clinical accuracy, permanent compatibility, Google Play approval or permission to share personal records. See the [wearable release checks](../architecture/wear-os.md#release-evidence).
