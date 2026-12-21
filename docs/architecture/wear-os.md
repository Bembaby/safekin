# Wear OS companion

The [local trial](../../TESTING.md) connects a dedicated phone emulator and watch emulator. The synthetic build uses a fixed fictional date. With the Android developer connection removed, two marks survived app restarts and a cold Wear OS boot from the same temporary disk. On reconnect, both were acknowledged and present once in the encrypted phone journal. After revocation a further mark stayed pending on the watch. Unlinking there cleared the queue and left both phone entries intact. This verifies the application flow over a test transport. The Google Wear network and physical Galaxy Watch Ultra remain unverified.

### Private phone and watch

The [private pair](../verification/private-pair.md) uses the same local-only health, report and journal implementation as the standalone pilot. The phone APK upgrades that installation in place. The non-standalone watch APK belongs on the watch. Both use `dev.safekin.local.pilot` and the original private signer, satisfying the [Data Layer identity requirement](https://developer.android.com/training/wearables/data/overview). Keep the separate phone-only option for anyone who declines the companion. Neither private build has a family sender, report provider or internet permission.

The private watch uses the current instant and the watch offset at the tap, including after travel. Only lab variants use the fictional date. A new note from an unchanged mark preserves the precise instant, including the second occurrence of a repeated clock hour in the phone profile zone. A deliberate time or offset edit can change that instant. The private release library contains no local socket transport. The test phone at `dev.safekin.local.paircheck` exercises the receiver and real encrypted journal with synthetic requests. Receiver tests use a simulated approval callback. An additional UI test cancels and completes the Android credential prompt on a disposable emulator, then requires a separate watch confirmation. The Wear OS network, Galaxy Watch pairing, OEM background behavior and battery costs remain open.

### Implemented trial boundary

- The applications share the pure Kotlin `:checkin-contract` and an Android `:core:link` transport. The latter uses the platform [TLS 1.3 implementation](https://datatracker.ietf.org/doc/html/rfc8446), fresh installation certificates per setup, non-exportable Android Keystore private keys, and mutual certificate pinning. [The Android TLS stack hashes the handshake before requesting a signature](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder#setDigests(java.lang.String...)). The transport key is dedicated to TLS.
- Public fingerprints can be exchanged only during a three-minute setup window. Compare both 20-character codes on the two screens. The full certificate fingerprints are checked in each handshake. A route cannot approve a pairing. A secure phone requires a fresh local credential or a strong biometric. Only the synthetic, debuggable virtual route substitutes explicit emulator confirmation. A lost key requires a new link. Revoking the phone binding takes effect locally even when the watch is missing.
- On the two named emulators, `Connect-Lab.ps1` carries those same TLS records over an ADB forward and reverse connection through a port on 127.0.0.1. The lab phone process must be running. The private pair uses capability discovery and targeted MessageClient requests. The phone advertises `safekin_receiver_v1` and receives requests only at `/safekin/checkin/v1`. SafeKin Local and the standalone private phone have no listener.
- Android lint flags the exported listener on both linked phone variants. The [Wear OS event API](https://developer.android.com/training/wearables/data/events) needs a service reachable by Play services. The listener accepts only the exact request path, a bounded nonvirtual node ID and a supported frame shape. It refuses local emulator traffic through Play services, admits at most four concurrent calls and stops waiting at nine seconds. These checks limit work. They do not authenticate a peer. Pair approval and mutually authenticated TLS still apply. Check the real transport on paired hardware before enabling it for real users.
- The watch commits a 64-mark maximum queue and sequence counter with Android Keystore AES-GCM and AtomicFile under no-backup storage. A full queue refuses new marks. After a verified local write, a visible and focused screen can request [system confirmation feedback](https://developer.android.com/develop/ui/views/haptics/haptic-feedback). It respects system settings, adds no vibration permission and never stands for phone delivery. Unreadable storage cannot be overwritten by another tap. A missing or replaced watch identity stops delivery before discovery and leaves the encrypted queue in place. WorkManager tries a delivery up to four times per work request with exponential backoff. A new queue replaces a finishing worker. Subsequent taps and reconnects coalesce into pending work. Capability events for an unrelated phone or an empty queue schedule nothing. A user can retry. An unlinked worker checks the binding again before another TLS exchange. An already transmitted frame cannot be recalled. Room schema 2 adds phone receipt time and a per-profile replay checkpoint. An authenticated deletion outcome retires a retry. Pairing, queue, receipt and raw mark fields stay out of local reports, CSV and the browser.
- Test before production with actual devices, process loss during setup, attacks on pairing, clock and certificate expiry, independent review of the protected channel, and device power measurements. Capacity, retry counts and timing are test choices.


[Decisions 102 to 113](README.md#architecture-decisions) · [Wear OS tab](system-map.html) · [Android app](android.md#watch-companion) · [Phone storage](android-database.md#optional-watch) · [Privacy choices](privacy-and-publishing.md#consent-decisions) · [Research](../research/README.md#what-the-galaxy-watch-ultra-can-contribute)

**Approved design, December 14, 2026.** The optional watch app lets a wearer tap **Mark this moment** and add context on the phone later. It works with one approved Android installation. Once paired, it can record while disconnected. The phone can import history and show a visit report without the companion, a SafeKin account or a backend. No hardware behavior or delivery guarantees have been established.

## What the wearer gets

**Synthetic example.** At 2:34 PM the wearer marks a moment on a walk. The phone is at home. The watch says “Saved. Waiting for phone” after saving locally. At 3:10 PM the phone receives and saves the mark. After confirmation the watch says “Saved on phone”. The timeline shows 2:34 PM as the event time and keeps 3:10 PM as the separate receipt time.

On the phone, let the wearer inspect nearby observations with their sources, sample times and gaps. Offer to start a journal entry using the marked time. Save it only after the wearer confirms the text and time. It remains an independent entry with its own deletion and [report selection](visit-reports.md) controls. Explain this before deleting a mark. No automatic inclusion in a report, extra CSV dataset, interpolation or causal interpretation.

| Path | Source and destination | Meaning |
| --- | --- | --- |
| Health history | Galaxy Watch Ultra to Samsung Health on Android, then Health Connect and the phone's [import pipeline](health-data.md) | Measurements or estimates, subject to permission, availability and delay. |
| Mark this moment | Watch queue through the Wear OS Data Layer to the approved phone profile | A deliberate tap at the time reported by the watch. A mark or its absence says nothing about a person's condition. |
| Family sharing | Separately approved phone summaries to an encrypted host and verified browser | Check-ins, journal notes and pairing state never enter this path. No family notification or emergency call follows a tap. |

[Samsung documents](https://developer.samsung.com/health/health-connect-faq.html) the first path. Records, granularity and timing on the actual devices remain open in [S01, S02 and S23](../research/evidence.csv). First verify the phone report. Then add pairing, marking, delivery status and recovery. Revisit shortcuts, widgets, reminders and richer input after usability testing. Revisit Health Services or Samsung SDKs only for a verified gap with an approved use, data quality, permission, battery and distribution review.

## Application boundaries

Use the existing Android Gradle build. Keep the watch application small. The boundaries below are responsibilities within modules.

| Owner | Responsibility |
| --- | --- |
| `:wear` presentation | Kotlin and [Wear Compose Material 3](https://developer.android.com/training/wearables/compose). A lifecycle-aware ViewModel exposes immutable StateFlow. The screen sends actions and observes durable state. Restore pending status after recreation. |
| `:wear` domain and data | Record, retry and unlink use cases. Serialize queue changes and delivery. Inject the clock, persistence, pairing, transport and scheduler through Hilt. Keep Android SDK calls outside domain rules. |
| `:wear` security and work | Protect pairing keys and the local queue, discover the approved phone, verify replies and schedule bounded retries. A worker can resume an approved operation only. |
| `:checkin-contract` | Pure Kotlin request, response, supported versions and validation rules with synthetic compatibility fixtures. Exclude device keys, UI, transport clients, Room entities, phone health models and hosted API dependencies. |
| Phone | Own pairing approval, the receiving service, profile selection at setup, transactional storage, privacy controls, local timeline and journal. Use separate adapters for check-ins and Health Connect. |

Use the [stable Wear Compose release](https://developer.android.com/jetpack/androidx/releases/wear-compose) compatible with the build. The review found 1.7.2. Recheck library, Kotlin, build tools and SDK requirements before implementation. Select the minimum supported watch OS from tested devices independently of the phone minimum and Play target.

## Interaction and accessibility

Keep one large central action on the round display. Show connectivity separately from delivery. Identify how many marks are waiting when more than one is pending. A confirmation for an earlier mark must never imply that a later mark arrived.

| State | Visible example | Behavior |
| --- | --- | --- |
| No approved binding | Connect your phone | Explain the companion requirement. Offer setup without a watch login. |
| Ready | Mark this moment | One deliberate activation creates one event. Prevent accidental duplicate activation while saving. Allow distinct later marks even while offline. |
| Writing | Saving on watch | Do not claim success or vibrate for success before the local commit. |
| Local write failed | Couldn't save. Try again | No durable mark yet. Explain storage or unlock requirements. Never evict a pending mark silently. |
| Pending | Saved. Waiting for phone | Retain the protected event through loss of connectivity, process death and restart. |
| Request in progress | Sending to phone | The screen can close. Leave the mark pending while the outcome is unknown. |
| Confirmed | Saved on phone | Show briefly for the matching mark only. Remove its pending payload. |
| Retry required | Couldn't send. Try again | Retry the same event. For a version mismatch, offer an update instead. For a retired pairing, stop and explain how to reconnect. |
| Already removed | Removed on phone | Retire the matching pending copy after an authenticated removal response. Never recreate the mark. |

Use at least 48 dp touch targets, scalable type, sufficient contrast, visible text with icons, logical TalkBack focus and spoken changes. Support swipe to dismiss, enlarged text, one-handed use and round-screen edges. Respect haptic settings and distinguish local save from phone confirmation. Avoid always-on mode. Hide sensitive content on inactive or locked surfaces and verify transitions on the device. Follow the [Wear OS quality requirements](https://developer.android.com/docs/quality-guidelines/wear-app-quality) and [ambient guidance](https://developer.android.com/training/wearables/apps/always-on).

## Pairing and privacy

1. **Explain the route.** Require the wearer's separate watch decision under the [US adult launch scope](privacy-and-publishing.md). Explain before setup that [Google Play services](https://developer.android.com/training/wearables/data/overview) can relay traffic through Google servers outside Bluetooth range. A person helping with installation receives no authority. No SafeKin login or health sensor permission is needed to mark a time.
2. **Confirm both devices.** Check matching package and signing identity. Use [CapabilityClient](https://developer.android.com/training/wearables/data/discover-devices) to discover compatible installations. Have the wearer confirm the selected pair on both devices with fresh local authentication on the phone. Bind one watch installation to one local profile and one phone installation for the initial release. Do not choose the nearest or first responding device automatically.
3. **Protect the binding.** Use a fresh opaque pairing ID and installation keys protected by [Android Keystore](https://developer.android.com/privacy-and-security/keystore). Pin the approved counterpart and verify possession and freshness on both sides. Authenticate the destination before disclosing a mark. Protect the payload and response for those endpoints and bind the protocol version, pairing and event identity. A node ID is routing information. Select a reviewed protocol and library and verify key loss, substitution and replay before release. Do not invent a cryptographic protocol.
4. **Limit storage.** Keep only protected pairing and sequence state, a bounded encrypted pending queue and minimal local delivery diagnostics on the watch. Use authenticated encryption and credential-protected private storage. Keep pairing secrets and pending work out of cloud backup and device transfer. Resume protected work only after first unlock and key availability. Never fall back to plaintext. No phone database, health history, reports, account tokens or caregiver keys on the watch.
5. **Unlink from either end.** Immediately stop local use of the binding, cancel related work and reject new traffic on the side that knows about withdrawal. From the phone, disable a lost watch without needing that watch online. A disconnected device cannot be wiped remotely on demand. Explain pending events before clearing them. Prevent any queued or in-flight request from being accepted under a replacement binding. Require new approval after reinstall, replacement, migration or key loss. Existing phone history has [separate deletion controls](android-database.md#local-retention).

## Delivery contract

**Decision 107.** [DataClient](https://developers.google.com/android/reference/com/google/android/gms/wearable/DataClient) persists and synchronizes data items across the wearable network. SafeKin keeps its own encrypted queue and targets one approved phone with [MessageClient.sendRequest](https://developers.google.com/android/reference/com/google/android/gms/wearable/MessageClient). This makes SafeKin responsible for retries. Keep event content and identifiers out of routing paths, scheduler inputs, telemetry, exceptions and notifications.

| Field | Meaning |
| --- | --- |
| `contractVersion` | Supported format and semantics. Reject incompatible messages without modifying history. |
| `pairingId` | Opaque current installation binding. The phone resolves its approved profile locally. |
| `eventId` | Stable unique identity for a deliberate tap, reused on every retry. |
| `sequenceNumber` | Strictly increasing within the pairing. Persist allocation atomically with the pending event. Never reuse a sequence after restart. |
| `occurredAt`, `utcOffset` | Original watch instant and local offset. Preserve both if delayed or crossing a day boundary. Flag suspicious clock differences for review. |
| `eventType` | Allow only a timestamped mark in the first contract. No notes, measurements, user names or location. |

The phone assigns `receivedAt` on first successful storage. A reply identifies the version, pairing, sequence, event and outcome. Validate the entire reply against the in-flight event and active binding. Reject malformed, oversized, conflicting and unknown messages. Distinguish stored, previously removed, temporarily unavailable, incompatible and unauthorized outcomes. Do not reveal profile or event existence to an unauthorized caller.

### Commit and recovery

1. Save the event and next sequence in one durable watch operation. Drain oldest first with one outstanding event per pairing. Before sending, verify the same active binding and compatible phone capability. Retrying preserves the original event fields. Fresh transport protection may change the transmitted bytes.
2. Use a narrowly scoped phone [WearableListenerService](https://developers.google.com/android/reference/com/google/android/gms/wearable/WearableListenerService) to handle requests even when the phone screen is closed. Reject misrouted requests. If protected storage or keys are unavailable, leave the event pending. A background receiver cannot select another profile.
3. Inside one encrypted phone transaction, serialize against unlinking, deletion and other deliveries. Recheck the active binding, validate the event, insert one [CheckInEvent](android-database.md#optional-watch) and advance the replay record together. Return a stored response only after commit. A crash before commit leaves neither change. After commit a lost response is safe to retry.
4. Accept only a verified response for the current pending event. Retire it atomically on the watch before advancing to the next. A late reply for an earlier request cannot clear a different mark. On timeout the phone may already have committed. Keep the event pending.

**Proposed storage detail for the first trial.** With one active watch per profile and ordered delivery, keep the current binding, highest committed sequence, last event ID and a protected content fingerprint with the encrypted profile. Retain no event text or observation time in this replay record. Reject older sequences, reused IDs with conflicting content and unexpected gaps. For the last sequence, return the same acknowledgement for an identical retry if the event remains. If it was deleted or expired, return the authenticated removed outcome. Never reinsert it. A fresh pairing has a new identity and rejects the old one. Discard the old replay record when that pairing is retired. If ordering or the number of active watches changes, revisit this model before expanding support.

**Power and retries.** Attempt delivery on a new tap, approved capability becoming reachable, app resume or explicit retry. Coalesce triggers into one drain. Use unique, bounded WorkManager retries with backoff for temporary failures. Resume from durable state after restart. Stop automatic attempts at the retry limit and keep the pending state visible. Do not require public internet when the paired route is available. Avoid permanent services, periodic pings, continuous GPS and sensor polling. Google documents [reconnection delays](https://developer.android.com/training/wearables/data/discover-devices) and [power costs](https://developer.android.com/training/wearables/apps/power). Set queue capacity, retry limits and power budgets from physical trials before release.

## Release evidence

Publish the companion on its own Wear OS track as a [non-standalone bundle](https://developer.android.com/training/wearables/packaging). Use the same package and signing identity, declare the phone dependency and provide setup instructions, watch screenshots and isolated reviewer access. Under the [December 2026 target requirements](https://developer.android.com/google/play/requirements/target-sdk), new Wear OS submissions target at least API 35. Verify 64-bit support, native dependencies, signing, manifests and [Play declarations](privacy-and-publishing.md#google-play-submission) again on the actual artifacts.

| Exercise | Pass condition |
| --- | --- |
| Synthetic contract tests | Current and supported older phone and watch pairs agree on fixtures. Unsupported versions, wrong keys, stale replies, changed fields and invalid sequence numbers cause no unauthorized mutation. |
| Restart and interrupted storage | Kill either process around local save, phone commit, reply and queue removal. Test low space, a full queue and reboot before unlock. No false confirmation, silent overwrite or duplicate phone event. |
| Reconnect and replay | Send several marks offline, cross a time zone and reconnect. Lose a response, retry, delete the latest entry before another retry and verify it stays deleted. Check a delayed reply against the next mark. |
| Identity and revocation | Exercise two watches, multiple profiles, a replaced phone, reinstall, key loss and unlink during delivery. Only the approved pairing may write. A retired request never moves to another profile. |
| Privacy and independence | Inspect synthetic traffic, backup, transfer, diagnostics and ambient UI. Verify no check-in reaches the API, caregiver dashboard or automatic export. Disable the SafeKin backend. Exercise Bluetooth delivery without internet separately from the possible Google relay and full disconnection. |
| Actual Galaxy Watch Ultra and phone | Record system and app versions, connection conditions, observed delivery and retry delays, one-handed usability, TalkBack, enlarged text and haptics. Compare similar daytime and overnight periods with and without the companion, including wakeups, retries and battery drain. Keep personal readings private. |

Use [security exercises](security-verification.md#wear-os-exercises) and [release decisions](testing.md#release-decisions) for sign-off. Independent protocol review, hardware compatibility, power cost and release clearance remain outstanding. Keep distribution private until those checks pass. The phone report has a separate release decision.
