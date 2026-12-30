# SafeKin Private on a phone and Galaxy Watch Ultra

**Phase 2 private test, December 15, 2026.** The companion adds a single action, **Mark this moment**. A tap saves the watch time for later review on the wearer's phone. The watch requests no sensor access. Samsung Health and Health Connect remain the separate measurement route. No SafeKin account, family connection or health permission is needed to mark a time. There is no emergency response, diagnosis or caregiver notification.

Use fictional entries for the first check. The physical phone, watch, Google transport and battery behavior still need observation. A successful emulator demonstration does not establish delivery on that hardware. Use the [phone-only guide](private-phone.md) if the wearer only wants measurements and Visit Mode.

## Decide together

- Start with a consenting adult in the US. A helper can install the apps. The wearer decides whether to pair, verifies the codes and enters their own phone credential privately. Check that the phone has a secure screen lock and runs Android 11 or later for pairing. The watch build requires API 30 or later.
- Start with a watch already paired normally to its phone. Keep the normal Samsung Health connection. No reset, new Google account, extra measurement or change to safety settings is needed.
- Explain the [Wear OS Data Layer](https://developer.android.com/training/wearables/data/overview) first. Google Play services can relay encrypted messages via Google servers outside Bluetooth range. There is no Bluetooth-only guarantee. The private builds have no direct internet permission and no SafeKin host connection. Choose the standalone phone if this relay is unacceptable.
- The watch retains up to 64 encrypted pending marks. A phone copy can remain after unlinking. Clear each end separately. Anyone with an unlocked device may see its screen.

## Check the files on the prepared PC

Run [Check-PrivatePair.cmd](../../Check-PrivatePair.cmd). Use the folder printed after **both** package checks pass. This check uses the pinned public certificate. It does not need to unlock the private signer. If the files have never been built, [Build-PrivatePair.cmd](../../Build-PrivatePair.cmd) builds, signs and verifies them locally. Each successful build has its own folder under `%LOCALAPPDATA%\SafeKin\private-pair`. Use the two files from the same folder.

| File | Destination | Version code | Purpose |
| --- | --- | --- | --- |
| `SafeKin-Private-Phone.apk` | Android phone | 4 | Fresh install or in-place update of the private phone. Includes the optional watch receiver. |
| `SafeKin-Private-Watch.apk` | Wear OS watch | 5 | The non-standalone companion. Requires the phone for setup and confirmation. |

The original pair uses **SafeKin Private 0.3.0-pilot** on both devices. The updated phone source builds **0.3.1-pilot** with [additional readings](private-phone.md). The watch stays on **0.3.0-pilot** and still requests no sensor access. Both devices use the original private signing identity under `dev.safekin.local.pilot`. Keep the files on their intended devices. Leave the signing directory, debug builds, emulator writer and lab sender on the PC.

## Install the phone app

1. From the checked pair folder, transfer only **SafeKin-Private-Phone.apk** over a trusted local connection such as USB file transfer. Keep the watch APK on the PC. No phone USB debugging is required.
2. Open that file in the phone's file manager and confirm the app is **SafeKin Private**. Use the normal Android installer. If the wearer temporarily permits this file manager to install apps, restore the previous setting afterward. Stop if device policy or a security warning prevents installation.
3. If version 3 of SafeKin Private is installed, expect an **update**. Keep the existing installation and verify the journal after updating. SafeKin Lab and SafeKin Local have different IDs. Their records do not migrate. Reject any request to uninstall, clear storage, downgrade or replace an unexpected signer. Reserve the version 3 APK for the standalone choice.
4. On a fresh installation, choose **Start without permissions** and add a fictional journal entry. For instance, write “What would I like to ask at my next visit?” Confirm it survives closing and reopening the app. No Health Connect permission is required for the rest of this guide.

## Install the watch app

Use a trusted PC and the same private Wi-Fi network. Follow [Google's Wear OS debugging guide](https://developer.android.com/training/wearables/get-started/debugging) and [wireless ADB instructions](https://developer.android.com/tools/adb#wireless). Stop if the wearer declines or device policy prevents installation. The installer never changes debugging settings.

1. With the wearer's agreement, enable developer options and wireless debugging **on the watch** for installation only. Use the watch's **Pair new device** option. Pairing the PC to the watch is separate from Bluetooth phone pairing and SafeKin approval.
2. In Windows PowerShell at the repository root, use the commands below. Replace the two example endpoints with the current ones shown on the watch. The temporary pairing port and the connection port can differ. Enter the wireless pairing code only at the local ADB prompt. Do not put it in the command, a chat, a file or an issue.

```powershell
$adb = "$env:LOCALAPPDATA\SafeKin\tools\android-sdk\platform-tools\adb.exe"
& $adb pair 192.0.2.10:37001
```

Continue only after the watch confirms pairing with this PC. Keep Windows PowerShell open. Check the connection address on the watch again.

```powershell
$watch = '192.0.2.10:37002'
try {
    & $adb connect $watch
    if ($LASTEXITCODE) {throw 'Check the watch connection.'}
    .\android\Install-PrivateWatch.ps1 -Device $watch -WhatIf
    .\android\Install-PrivateWatch.ps1 -Device $watch
} finally {
    & $adb disconnect $watch
}
```

3. The [watch installer](../../android/Install-PrivateWatch.ps1) requires the explicitly selected, already authorized transport to report watch hardware. It checks the API level and signed package and compares the installed digest. It never uninstalls, grants permissions or forces a downgrade. On any failure, stop and keep the existing data.
4. Disconnect, remove the PC from the watch's paired debugging devices and turn off wireless debugging even if installation fails. Restore developer settings to their prior state. Open SafeKin Private on both devices.

## Pair inside SafeKin

1. On the phone, open **Settings**, **Companion watch**, **Pair a watch**. Read the relay notice. Cancel once to confirm nothing was enabled. Choose **Start setup** when ready.
2. Within three minutes, choose **Connect phone** on the watch and select the intended phone. A device name alone is insufficient.
3. Compare every group of the **Phone** code across screens, then every group of the **Watch** code. Scroll as needed. If either differs or is unreadable, cancel on both screens. Never share or photograph the codes.
4. Choose **Verify and approve** on the phone. The wearer uses Android's device credential or a strong biometric. Choose **Codes match** on the watch only after both comparisons. Expect **One approved watch** on the phone and **Mark this moment** on the watch.
5. If setup expires, cancel the unfinished setup on both ends and start again. If the phone already shows approval, retry the matching watch confirmation first. Do not discard pending marks to troubleshoot.

## Try the connection

Use the [private results sheet](device-check.md#companion-observations) outside the repository. Leave a row untested when it would require disrupting normal communications or safety functions.

| Try | What to look for |
| --- | --- |
| One fictional tap while nearby | A local save precedes **Saved on phone**. The optional pulse confirms the watch save. Check the screen for phone delivery. In **Journal**, open **Watch moments**. Compare the marked time, original offset and separate receipt time. Record one entry only. |
| A naturally disconnected period | Two taps should remain pending if no route is available. A successful delivery away from Bluetooth may use the Google relay. Bluetooth being off alone cannot prove disconnection. |
| Restart and reconnect | Reopen the watch app after an ordinary restart and unlock. Waiting marks should persist. Reconnect normally, then try **Retry** if needed. Expect two distinct entries with original times. Avoid repeating the tap to resend it. |
| Add context | Choose **Write a note for this moment** and review the time and text. The note is independent. Keep the selected offset during a repeated hour unless you intend to change the instant. Only notes deliberately selected for a report can appear in it. A raw watch mark is excluded from reports and family sharing. |
| Stop sharing with the watch | Choose **Unlink watch** on the phone. A later tap from the old link must not appear in the phone journal. When the wearer is ready to discard waiting marks, choose **Unlink watch**, then **Clear and unlink** on the watch. Remove old phone moments or notes separately. |
| Compare power and usability | Use comparable ordinary daytime and overnight periods with and without the companion. Record approximate drain, charging, connectivity and retries. Try large text, TalkBack, haptics off and one-handed use. A single trial cannot establish battery cost or sensor accuracy. |

If the watch cannot confirm a save or verify its identity, unlock and try **Try again**. Check the pending count and phone journal before marking the same moment again. Do not clear the link to fix a temporary failure. If an installation key is permanently lost, pending marks cannot be delivered with a replacement key. Discuss the loss before clearing and pairing again.

**Stop the trial** if an unexpected phone accepts a mark, an entry duplicates or disappears, successful delivery is shown without a matching entry, or private content appears on a locked screen. Leave health records, addresses, device identifiers, pairing material, logs, screenshots and raw timestamps out of GitHub. Report only a reproduction with invented examples.

## Developer checks

- [Android instrumentation](../../android/Verify-Instrumentation.ps1) with `-Scope Pair` uses isolated API 36 check profiles. The phone tests use a synthetic peer with the real receiver, Keystore, TLS and encrypted journal. A separate test exercises cancel and success through the system credential prompt on an unsecured disposable phone emulator. It does not use the wearer's credential. After approval a fictional mark arrives while Journal is open. Writing a note, removing the mark and retrying the delivery must leave just the independent note.
- `-Scope PairSmoke` inspects the saved signatures, checks a retained fictional entry when version 3 is available, rejects setup without a lock, checks the unpaired watch and verifies both installed digests. The phone uses a read-only emulator instance. The watch gets its own temporary disk for each run.
- `-Scope Delivery` uses the **lab** versions, two synthetic device confirmations, an ADB cable and a disposable watch disk. It exercises a real app restart, cold Wear OS boot, ordered retry and phone-side revocation. The private transport excludes the cable.
- See [the verification record](README.md) and [Wear OS design](../architecture/wear-os.md). These checks do not establish hardware pairing, a particular physical route, actual battery use, clinical suitability or Play release readiness.
