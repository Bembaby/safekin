# SafeKin Private on one Android phone

**Private test, December 15, 2026.** Start with a fictional journal entry. No SafeKin account, backend, watch app or caregiver browser is needed. The signed pilot has its own encrypted history. It cannot send data to family, diagnose illness or issue alerts.

This page covers the standalone **version 3** phone APK. The [optional version 4 upgrade and watch](private-pair.md) keep the original private signing identity and phone history. Choose that step only for manual watch marks. It is unnecessary for Samsung Health measurements. Never downgrade or uninstall to switch modes.

The standalone phone source now builds `0.2.1-pilot` and the paired phone source builds `0.3.1-pilot`. They offer a [wider selection of local readings](../architecture/health-data.md#wearable-readings-on-the-phone). The original `0.2.0-pilot` and `0.3.0-pilot` phone packages keep their five-read permission sets. A source build does not change an installed APK.

## Before connecting a watch

1. Ask the adult phone owner whether they want to try it. They can decline any category or stop. Use a personal Android profile with a screen lock. Anyone holding an unlocked phone may see the app.
2. Check the [existing Samsung Health link](device-check.md) first. On the phone, search Settings for Health Connect. Android 14 and later integrate it into Settings. For earlier supported devices check [Health Connect availability](https://developer.android.com/health-and-fitness/health-connect/get-started). SafeKin requires Android 9 or later. The current emulator check covers Android 16.
3. For an existing Galaxy Watch, the intended path is **watch to Samsung Health on the phone, then Health Connect, then SafeKin Private**. [Samsung documents the indirect route](https://developer.samsung.com/health/health-connect-faq.html) and variable timing. Availability on this particular watch and phone is unverified. Never install the emulator writer, family sender, lab phone or lab watch on a personal device.

## Install the private package

On the prepared Windows workstation, use the existing verified file or run [Build-PrivatePhone.cmd](../../Build-PrivatePhone.cmd). The build never installs or publishes anything. It writes just the APK and checksum into `%LOCALAPPDATA%\SafeKin\private-phone`. Keep the separate signing directory on the workstation.

Before transferring the APK, run [Check-SafeKin.cmd](../../Check-SafeKin.cmd). Look for **SafeKin Private APK and checksum verified**. The check needs the original public certificate fingerprint and the local build tools. It never unlocks the signing key. Stop if the private result is missing or fails. The full workstation check has a separate date and source comparison.

1. In Explorer, open `%LOCALAPPDATA%\SafeKin\private-phone`. Transfer only **SafeKin-Private.apk** over a trusted local connection such as USB file transfer. Never put the signing directory, passwords or a report on a transfer service.
2. Open the transferred file using the phone's file manager. Confirm the expected name **SafeKin Private**. Use Android's normal installation controls. Respect any administrator, device security or Play Protect block. If Android requires permission to install from this specific file manager, remove that permission afterward. USB debugging is unnecessary.
3. If a different signer, downgrade or existing package conflict appears, stop and verify the build. Uninstalling or clearing storage can permanently erase the local history. An update signed with the same key is the intended path.

## First session

| Try | Expected result |
| --- | --- |
| Choose **Start without permissions**. | The overview opens with no account or Health Connect grant. |
| Add a fictional note or cuff reading in **Journal**. | The new entry is available offline. Keep identifiers and real measurements out of test evidence. |
| In **Settings**, open **Steps** and cancel the disclosure or decline the Android request. | No read starts. The journal and manual visit remain available. |
| With the wearer's agreement, allow one category at a time. | Steps, sleep sessions and heart rate have separate disclosures. In a build with the additional controls, expand the group you want, for example **Show vital signs**, and choose individual readings. Older history and background refresh remain optional. The watch needs no SafeKin installation. |
| Under **Measurement**, choose **Sleep sessions**. | Check the end date of the most recent session, including any naps. Review the estimated phases, awake time, gaps and the number of closed dates with specific stages. Missing stages leave the duration available. |
| Choose **Review sleep history**, then **Sleep view** and one phase. | Compare durations by date. Bars use the same scale across the selected range. An absent value has no bar. Return to **All stages** for the complete breakdown. |
| Choose a second measurement, for example **Blood oxygen**, if available. | Check the recording source, unit, count and times. Keep gaps visible. Do not infer what happened between samples. |
| Choose **Sleep** in the visit template list. | Review the dates. **Include estimated sleep stages** is on. Turn it off to omit stages. Use **Choose sections and context** to select any additional records. **Include retained detail** is a separate choice. |
| Check **Today so far**, **History** and **Import status**. | Distinguish a new day's partial results, a closed day, the last successful read and the latest observation. The current day never enters closed-day comparisons. A missing record is a gap. |
| Choose **Prepare visit report**, select the dates and sections, then **Review selection**. | Only individually selected notes are included. Check dates, units, writers, counts, gaps and exclusions. Avoid adding identifiers for a rehearsal. |
| Choose **Save preview on phone**, then reopen it offline. | The encrypted store keeps the selection. **Enter Visit Mode** hides editing, navigation and export actions. If the history changes, the report pauses until exit. |
| Exit Visit Mode and choose **Preview PDF or CSV**. | Inspect the actual PDF and switch to text, or inspect CSV rows. No private file is saved to Downloads or shared with another app. |

## Check the first day and night

Use the blank [device sheet](device-check.md) privately. Confirm what Samsung Health currently shows and what it allows Health Connect to read before interpreting an empty SafeKin view. Compare equivalent dates in the saved reporting zone. Combined steps can include phone sources. Look for timed heart rate samples, sleep session boundaries and the availability of stages. Session duration can include awake time. A missing stage or sample is unknown.

The first ordinary import requests up to 29 closed days and today. **Older history** needs a separate supported [history permission](https://developer.android.com/health-and-fitness/health-connect/read-data). A 35-day comparison can be withheld if there is too little usable history. **Refresh enabled categories** rechecks the current window. It cannot force Samsung Health or the watch to sync.

For a battery check, compare similar periods of ordinary use with background refresh off and then, if the owner chooses, on. Leave Android battery management unchanged. Check the phone's app battery screen, the watch battery screen and **Last success** before a manual refresh. Record only approximate delay and battery change privately. Low battery, low storage, system scheduling and the upstream sync can all delay a result. No battery figure from the emulator predicts physical use.

To stop new imports, turn the relevant switches off and remove the matching access in Health Connect. Existing saved data stays on the phone. **Erase local history** is a separate destructive action. Read its confirmation carefully. It never deletes the upstream Samsung Health or Health Connect records. Android permissions may remain. SafeKin asks before you restart each import, even if Android already permits it.

## What was checked locally

On December 15, 2026, the following checks used signed pilot builds and disposable Android 16 phone emulators. A separate test writer supplied only fictional Health Connect records. No physical watch, Samsung Health connection, patient file or real caregiver account was used.

| Check | What happened |
| --- | --- |
| Clean installation | The installed APK digest matched the verified package. Android refused debug access. All five Health Connect permissions started off. Starting without permissions and declining a category left the app usable. |
| Category controls | Steps, sleep and heart rate imported separately. The example showed 3,210 steps, a seven-hour session and a median of 76 bpm from three samples. Older history and background access required separate choices. |
| Background correction | After enabling background access, the operator saved a visit selection, changed an example in the test writer and left SafeKin in the background. Android scheduled the first eligible refresh after 30 minutes. The job ran about 40 minutes after scheduling, just after screen-off. The next open showed 4,570 steps and a new last success. The old preview was gone. No manual refresh or forced job was used in this check. |
| Same-signer replacement | Installing the updated pilot over the earlier test build kept the encrypted history, category grants and separate background choice. The new overview showed the corrected closed day and a separate **Today so far** card. This exercised two builds with the same version code. A future schema migration still needs its own test. |
| Offline appointment | After saving a selection, stopping the app and starting it again in airplane mode, the preview reopened in Visit Mode without other navigation. The PDF preview showed one page and a text equivalent. The daily CSV had 108 rows. Both remained preview-only. |
| Stopping access | Turning off background refresh in SafeKin removed the two import jobs and kept cleanup. In a second check, revoking the Android background grant also cancelled the import jobs when the app resumed. The local record remained. |
| Deleted source | Removing only the test writer's step record and refreshing removed the total, displayed **No record** and cleared the saved preview. |
| Journal and report scope | A second signed replacement preserved a fictional note and the same Android grants. A new entry used the time the form opened, even without an intervening import. The report started with zero selected notes and no identifiers. Selecting one note changed the count to one. |
| Local erasure | Cancelling left the fictional note intact. Confirming returned to setup. The new profile had no note, saved selection or enabled imports. Android grants were unchanged. Cancelling a new sleep request left imports off. Explicitly enabling sleep retrieved the original seven-hour example from Health Connect. |

The time above is one observation on a virtual phone. [Android controls when periodic work runs](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work). Measure actual delivery and battery behavior separately using the [device sheet](device-check.md).

To repeat only the clean installation check on the prepared workstation, run the following from the repository in Windows PowerShell. The [runner](../../android/Verify-Instrumentation.ps1) requires the locally signed build, starts its own read-only test profile, checks the installed digest and first screen, then closes that profile. It does not request grants, open an existing emulator or use a connected phone.

```powershell
.\android\Verify-Instrumentation.ps1 -Scope Private
```

## Build and verification notes

The [builder](../../android/Build-PrivatePhone.ps1) uses the local Android SDK, Build Tools 37.0.0, command-line tools, JDK 25 and Python. Add `-Offline` to the PowerShell script when the dependencies are already cached. A fresh workstation generates a dedicated test key outside Git. The passphrase is random and protected for the [current Windows user](https://learn.microsoft.com/en-us/dotnet/api/system.security.cryptography.dataprotectionscope). Loss of that user profile or the signing directory can prevent updates. This key is separate from the device database keys and any future Play signing identity.

The [APK verifier](../../android/Verify-PrivateApk.ps1) checks the pinned signer with [apksigner](https://developer.android.com/tools/apksigner), [alignment](https://developer.android.com/tools/zipalign) and the actual [packaged permissions and backup rules](../../tools/verify_android.py). The application ID is `dev.safekin.local.pilot`. There is no network permission, Health Connect write permission or report provider. The local checksum can identify a changed file. The signing certificate establishes continuity with the original build.

Use [TESTING.md](../../TESTING.md) for the isolated export rehearsal. The lab exercises local Downloads and temporary sharing with examples. A public release, real file handoff, hosted enrollment and a physical Wear OS companion have separate [review requirements](../architecture/privacy-and-publishing.md). Keep any real health records, screenshots, account details and exports off GitHub.
