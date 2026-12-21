# Google Play Console answers for SafeKin 1.0

**Drafted December 21, 2026 for the first internal test.** These are proposed answers for the publishing account owner to review and enter. Google decides how its policies apply. Recheck each form in Play Console, because the questions change. Nothing has been submitted.

The release is the phone app only, `dev.safekin.app`, built by [Build-PlayRelease.ps1](../../android/Build-PlayRelease.ps1). It keeps every record on the phone and has no internet permission. The watch app, file export and online family sharing are not in this release.

## Account and app

| Field | Answer |
| --- | --- |
| Account type | Organization, using the LLC's legal name and address exactly as in its D-U-N-S record. See [S25](../research/evidence.csv) for the health app rule. The 12-tester closed test applies to personal accounts (S55). |
| App name | SafeKin |
| Default language | English (United States) |
| App or game | App |
| Free or paid | Free |
| Category | Health & Fitness |
| Countries | United States only |
| Privacy policy | https://safekin-demo.vercel.app/privacy |
| Contact | Website https://github.com/Bembaby/safekin. Play also requires a contact email and phone number, and shows developer contact details publicly. |

## Store listing

**Short description (80 characters at most)**

> A private health journal that prepares your history for a doctor's visit.

**Full description**

> SafeKin turns the steps, sleep and heart rate your phone and watch already record into a clear history you can show at your next doctor's visit.
>
> • Import steps, sleep and heart rate from Health Connect, one category at a time. Samsung Health and other apps can supply Health Connect.
> • Add journal notes and blood pressure cuff readings yourself, with or without Health Connect.
> • See daily trends with gaps shown as unknown, never filled in.
> • Choose what goes into a visit summary, then hand your phone to your clinician in Visit Mode.
>
> Private by design
> • No account and no sign-in.
> • Your records stay in an encrypted database on your phone. The app has no internet access and contains no ads or analytics.
> • Excluded from cloud backup. Erase everything from Settings at any time.
>
> Requirements
> Health Connect and a source that writes to it, such as Samsung Health with a Galaxy Watch, are needed for imported measurements. The journal works without them.
>
> SafeKin is for adults 18 and older in the United States. SafeKin is not a medical device and does not diagnose, treat, cure, or prevent any medical condition. It does not detect illness or send alerts. Always consult a healthcare professional for medical advice, diagnosis or treatment. In an emergency, call 911.

**Graphics.** Play needs a 512 x 512 icon, a 1024 x 500 feature graphic and at least two phone screenshots. Keep the image files outside the repository, next to the signed bundle. Make the screenshots from fictional records only.

## App content

| Section | Proposed answer |
| --- | --- |
| Privacy policy | The URL above. |
| Ads | No ads. |
| App access | All functionality is available without special access. See the reviewer instructions below. |
| Content rating | Complete the IARC questionnaire as a non-game app with no violence, sexual content, profanity, controlled substances, gambling, user interaction or location sharing. Answer no to sharing personal information. |
| Target audience | 18 and over only. The app is not designed for children. |
| News app | No. |
| Government app | No. |
| Financial features | None. |
| Data safety | See below. |
| Health apps declaration | See below. |
| Health Connect permissions | See below. |

### Data safety

Google's guidance says data processed only on the device, and never sent off it, need not be declared as collected ([S53](../research/evidence.csv)). This release sends nothing off the phone.

| Question | Answer |
| --- | --- |
| Does your app collect or share any of the required user data types? | No. |
| Is all user data encrypted in transit? | Not applicable, because no data is transmitted. |
| Do you provide a way for users to request that their data is deleted? | Users delete data in the app from Settings or by uninstalling. No data is held by the developer. |

Before answering, confirm again that the merged release manifest has no `INTERNET` permission. The build script refuses any permission outside its list.

### Health apps declaration

Declare the features the app actually offers:

- **Activity and Fitness**, for step and heart-rate history.
- **Sleep Management**, for sleep session and stage history.
- **Healthcare Services and Management**, because the app prepares a personal health history to show at medical appointments.

Do not select **Medical Device Apps**. SafeKin makes no diagnostic claim. This position rests on the wellness review in the [research ledger](../research/evidence.csv) (A01). It is not a regulatory determination.

### Health Connect permissions

Request only these three. Extended history and background reading are removed from this release.

| Permission | Feature visible in the app | Justification to enter |
| --- | --- | --- |
| `READ_STEPS` | Activity history and visit summary | Shows the user's daily step totals and walking intervals, so they can review activity trends and include them in a summary they show their clinician. |
| `READ_SLEEP` | Sleep history and visit summary | Shows sleep session timing, duration and stages, so the user can review sleep patterns and include them in a visit summary. |
| `READ_HEART_RATE` | Heart-rate history and visit summary | Shows heart-rate sample counts, ranges and medians for each source, so the user can review them and include them in a visit summary. |

Use case: personal health tracking that the user reviews and shows at medical appointments. Data stays on the device, is never transferred, and is used only for these in-app features. The rationale screen is **Settings, Health privacy notice**. Android's Health Connect permission screen links to it too. It shows the privacy policy address.

## Reviewer instructions

> SafeKin needs no account. Open the app and choose "Start without permissions" to use the journal: add a note or a cuff reading in Journal, then open Reports to prepare and preview a visit summary and enter Visit Mode. To review Health Connect, open Settings, turn on Steps, Sleep or Heart rate and accept the Android permission prompt. Health Connect data from any source, including test data, then appears in the history. The app has no internet permission, so it works offline.

## Release order

1. Create the app in Play Console with package name `dev.safekin.app`. Accept Play App Signing. The first upload's key becomes the upload key.
2. Build and sign the bundle with `android\Build-PlayRelease.ps1`. Upload it to the **Internal testing** track.
3. Add the tester's Google account email and share the opt-in link. Install from Play on the test phone.
4. Complete every App content section above. The Health Connect declaration is reviewed separately and can take longer.
5. After physical testing passes, promote to a closed track, then production.

## Build record

**December 21, 2026, emulator evidence only.** [Build-PlayRelease.ps1](../../android/Build-PlayRelease.ps1) built version 1.0.0 (code 1). Module boundaries, phone unit tests and release lint passed. The merged manifest names `dev.safekin.app` and requests the three health reads, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` and its own receiver permission. The script matched the signature to the pinned upload certificate.

An install made from that bundle with a throwaway key ran on an Android 16 emulator in airplane mode. The first screen showed the disclaimer. Settings offered steps, sleep and heart rate with no older history or background switch. The privacy notice opened the policy address in the browser. After the system permission screen, one fictional step record from the test writer appeared as 3,210 steps, with the other days shown as missing. Two sentences were reworded after this run.

No physical phone, Play-delivered install, sleep import or heart-rate import was tested with this package. The key and bundle stay in `%LOCALAPPDATA%\SafeKin`, outside the repository. Raise the version code for every upload after the first.
