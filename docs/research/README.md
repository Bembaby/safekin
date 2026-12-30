# SafeKin research review

This review records the December 14, 2026 planning baseline. The [December 15 verification record](../verification/README.md) covers synthetic software tests and emulators. No observation from a physical Galaxy Watch Ultra, paired Samsung phone or patient is established here. The [December 16 check](#december-16-policy-and-provider-check) added policy, provider and regulator findings read from live pages on that date.

## Proposed first milestone

Give the wearer a visit report they can open on their phone without a network connection. Start with the measurements the paired phone actually receives. Let the wearer add context, inspect each finding, and choose what to share. Develop the self-hosted Spring Boot service against the same data contract using synthetic records.

## What could go on the first page

The first page should help a clinician see what changed, when it changed, and how much information supports the comparison. The rest of the data can travel in a separate appendix or CSV. Here is a fictional example for testing the layout.

> **Question for the visit**
>
> I've been walking less since the beginning of the month. What should we look into?
>
> **Activity**
>
> Median daily steps fell by 25%. The median was 5,200 steps from November 3 through 30 and 3,900 steps from December 1 through 7. There were usable totals on 26 of 28 earlier days and 6 of 7 recent days. Both periods used the same Health Connect source settings. Phone steps may be included.
>
> **Context and gaps**
>
> The wearer recorded knee discomfort on December 2. December 4 has no usable activity total. The report leaves that day out of the median. The records do not establish why activity changed.

Include the last successful import, dates and time zone. Name the source, device if known, and the inclusion rule behind each statistic. Report missing periods even when nothing can be compared. A day with some observations may still be incomplete. Put the daily values, exclusions, device changes and calculation details in the appendix. Validate the format with the intended reader before investing in EHR integration.

## What the Galaxy Watch Ultra can contribute

[Samsung's sync FAQ](https://developer.samsung.com/health/health-connect-faq.html) describes how the watch sends data to Samsung Health on the paired phone. Samsung Health can write [supported records](https://developer.samsung.com/health/blog/en/accessing-samsung-health-data-through-health-connect) to Health Connect, where an authorized Android app can read them. Watch-to-phone sync can lag.

| Measurement | First implementation decision | What remains to check |
| --- | --- | --- |
| Heart rate | Preserve sample times and separate exercise readings. Show a resting value only with a defensible source or a documented derivation. | Does the phone receive a distinct resting series? How sparse are the samples? |
| Steps and movement | Use the activity aggregate for combined totals. Label it as combined when the phone can contribute. | Compare phone-only, watch-only and overlapping periods. Check whether enabling step access changes the sources. Record the selected data priority when available. |
| Sleep | Keep sessions separate from estimated stages. State how nights crossing midnight are assigned. | Check nights with gaps, naps, edits and delayed synchronization. |
| Oxygen | Label point readings and overnight summaries separately. | Does Samsung export either or both, and at what granularity? |
| Blood pressure and glucose | Preserve device, method and entry source. Allow a labeled manual reading from an appropriate cuff or glucose meter. | A supported record type alone establishes nothing about the watch's ability to measure it. |
| ECG and rhythm events | Keep the original report with its source. Samsung Health Monitor can produce an [ECG PDF on eligible setups](https://www.samsung.com/us/support/answer/ANS10003433/). | Confirm phone, region and model eligibility. Automatic ECG and alert imports remain unverified. |
| HRV, respiration and temperature | Check each writer and method first. Keep RMSSD separate from SDNN and wrist skin temperature separate from body temperature. | Verify actual exports, units and whether each value is a sample, nightly estimate or deviation. |

### What the phone can show about sleep

**Documented support.** Samsung lists sleep sessions and stages in its [Health Connect mapping](https://developer.samsung.com/health/blog/en/accessing-samsung-health-data-through-health-connect). Android describes stage intervals within [sleep sessions](https://developer.android.com/health-and-fitness/health-connect/features/sleep-sessions). A record type alone cannot establish whether this watch and its paired phone supply those intervals or any specific overnight vital signs.

**SafeKin behavior.** The [phone rules](../architecture/health-data.md#wearable-readings-on-the-phone) separate session time, estimated stages and individual measurements. Only a light, deep or REM interval counts toward specific stage coverage. A missing interval supplies no stage estimate. A respiratory rate reading supplies no count of breathing pauses. Review the separate [fictional example](../../TESTING.md#generate-visit-examples) to see how these gaps appear. The software does not calculate an apnea index, assess frailty or recommend treatment. See [A29, A32, S01, S02 and S09](evidence.csv).

**Physical observations.** No result from the target hardware is established here. Record availability, source and delay separately using the [device checklist](../verification/device-check.md). Keep personal results off the checklist and outside this repository.

### Limits on collection

Three limits affect the architecture.

1. **A watch app has a separate job.** The proposed [Mark this moment](../architecture/wear-os.md) action records a time for later context on the phone. S26 and S27 describe transport and power guidance. S28 records the design for testing. Wear OS [passive monitoring](https://developer.android.com/health-and-fitness/health-services/compatibility) can batch readings. Samsung's [advertised sampling rates](https://developer.samsung.com/health/sensor/guide/data-specifications.html) describe specific trackers. They cannot predict Health Connect cadence. Both the [watch Sensor SDK](https://developer.samsung.com/health/sensor/guide/developer-mode.html) and the [phone Data SDK](https://developer.samsung.com/health/data/process.html) have partner requirements for distribution.
2. **Local storage and local transport are different promises.** Google says the [Wear OS Data Layer](https://developer.android.com/training/wearables/data/overview) can route through Google servers without Bluetooth. Document vendor routes separately from SafeKin's own traffic. Test offline access to already imported data separately from fresh watch synchronization.
3. **History can be incomplete.** The [default history window](https://developer.android.com/health-and-fitness/health-connect/read-data) reaches 30 days before the first permission grant for other apps' data. Check extended history and background access separately. A proposed 42-day baseline may be unavailable at installation. Always show the earliest usable date.

## What the report gets right and where to tighten it

The evidence supports preserving measurements and showing changes with their limitations. A change in a person's history can prompt a useful question. It cannot establish a diagnosis or show that an alert would improve care.

| Report topic | Finding for SafeKin |
| --- | --- |
| Personal baselines | The report proposes using 42 to 90 days of history and median absolute deviation. Compare periods that do not overlap, show which days qualify and withhold a comparison after an unexplained source change. Never assume the initial weeks represent good health. |
| Predictive claims | [LINK-HF](https://pubmed.ncbi.nlm.nih.gov/32093506/) used a chest patch. In [LINK-HF2](https://pubmed.ncbi.nlm.nih.gov/42853165/) the rehospitalization analysis was exploratory and imprecise. Neither validates a Galaxy Watch alert. |
| Sleep and falls | The [Galaxy Watch sleep study](https://pubmed.ncbi.nlm.nih.gov/42661136/) involved a selected population. Keep its tuned cutoff out of SafeKin. [Future fall prediction](https://pubmed.ncbi.nlm.nih.gov/41889634/) and detection of an actual fall require different evidence. |
| Glucose | The [FDA warning](https://www.fda.gov/medical-devices/safety-communications/do-not-use-smartwatches-or-smart-rings-measure-blood-glucose-levels-fda-safety-communication) concerns standalone noninvasive watch and ring claims. The report's CGM-only rule would unnecessarily discard a traceable finger-stick meter result. |
| Interoperability | For the [US Core R4 heart rate example](https://hl7.org/fhir/us/core/Observation-heart-rate.json.html), use LOINC `8867-4`, display `beats/min` and UCUM code `/min`. The report uses `{beats}/min`. Match the recipient's profile and validate the exported resource. |
| Pricing | The Pixel Watch example subtracts $70 from $329.99 and gives $299.99. The arithmetic gives $259.99. The promotion remains unverified and has no bearing on the Galaxy Watch plan. |

## First engineering tests

These are proposed acceptance tests. The [synthetic lab](../../TESTING.md) exercises a subset. Hardware findings require a separate record. The [synthetic calculation cases](../architecture/health-data.md#synthetic-acceptance-cases) supply the complete step series for the visit example and expected changes after late or missing readings.

| Scenario | Expected result |
| --- | --- |
| The phone sends the same batch twice after a timeout | One logical observation per source record. A correction updates the affected day. Two independent readings with the same timestamp survive. |
| A record is deleted after a report was calculated | An ID-only deletion invalidates dependent results. A regenerated report excludes the record. An already shared PDF cannot be recalled. |
| A change token expires or access is revoked | Reconcile only the authorized interval. Keep inaccessible history distinct from deletion. Show unresolved gaps. Stop unauthorized transfers, including queued work. |
| Two sensors overlap or a phone starts counting steps | Use [Health Connect aggregation](https://developer.android.com/health-and-fitness/health-connect/aggregate-data) for combined activity. Priority deduplication applies to activity and sleep. Select comparable sources for vitals. |
| Three HR samples arrive across 14 hours | Report three samples with unknown wear coverage. Avoid assigning 14 hours of wear or filling the gaps with zero. |
| A clock changes, a watch is replaced, or readings arrive late | Preserve event time, original offsets when available, import time, source and calculation version. Recompute the correct local day and flag a possible break in comparability. |
| The server is offline or a caregiver loses access | The wearer can still inspect local data and prepare a report. Enforce authorization again on each server request. Test two separate households against the same endpoints. |

For Spring Boot, the first demonstration could replay a synthetic week through a versioned import API backed by PostgreSQL, correct a reading, revoke a caregiver grant and show the resulting report and access decisions. Check transactions, schema migrations and authorization with integration tests against a real database container. Keep identifiers and health values out of logs, tracing, CI artifacts and public demos.

Before enabling remote sharing, map every recipient, transfer, backup and retention period. Make each grant specific, visible and revocable. Review [Google Play's Health Connect Limited Use rules](https://support.google.com/googleplay/android-developer/answer/16558241?hl=en) for the exact flow. Permission to read on the phone alone cannot authorize caregiver access. The [US release review](../architecture/privacy-and-publishing.md#family-sharing-review) also separates the adult monitoring question from care support eligibility. Entries S14, S24 and S25 record the first policy findings and S29 to S38 record the December 16 reading. SafeKin has no Play determination yet.

## What to verify on the actual devices

With the wearer's agreement, check Samsung Health and Health Connect before waiting for a SafeKin build. Record device and software versions, enabled permissions, measurement settings and the earliest available date. Keep any real readings private. The [blank device checklist](../verification/device-check.md) separates observations on the phone from the synthetic SafeKin exercises.

- For a normal day and an overnight period, compare the records visible in Samsung Health with Health Connect. Check the writer, record count, units, timestamps and delay. Record unavailable fields explicitly.
- Repeat after a normal disconnection and reconnection. Distinguish late arrivals from missing data. Check battery use and whether overnight wear is comfortable.
- Once an importer exists, test permission loss, deletion and duplicate recovery with synthetic data on a test profile. Do not erase the wearer's records for a test.
- Try large text, TalkBack and a one-handed watch interaction. Verify that the wearer can tell when data last arrived, who has access and how to stop sharing.

Keep any future disease-specific alerts separate from the first release. Before presenting alerts, define an endpoint and reference standard, evaluate unseen people and future time periods separately, and measure missed events, false alerts per person-month, abstentions and subgroup performance. Review applicable research oversight and intended use before starting a study. A disclaimer alone cannot settle [FDA device questions](https://www.fda.gov/regulatory-information/search-fda-guidance-documents/clinical-decision-support-software).

## December 16 policy and provider check

Phase 3 prepares an emulator sender and a staging design that use synthetic data only. Before that work, the family sharing review needed current sources. Rows S29 to S52 record what each page said on December 16, 2026. The [transfer inventory and step analysis](../architecture/privacy-and-publishing.md#transfer-inventory) apply them. This is an engineering reading. It is not legal advice.

| Question | Rows | Finding |
| --- | --- | --- |
| Does the Health Connect policy allow sending a user's data to a relative's browser? | S29 to S33, S36, S37 | Not established. Care support is listed and undefined. Limited Use names explicit consent for transfers and human access in sentences whose scope is unclear. No page names a caregiver, relative or family viewer. |
| Does Play allow one adult to receive another adult's data on a recurring basis? | S34, S35, S37, S38 | Not established. Monitoring apps are limited to parents of children and employers. They cannot track anyone else even with permission. No page separates user-directed sharing from monitoring. |
| Can real health data run on Railway? | S39 to S42 | Not on published Hobby or standard Pro terms. The DPA lists no sensitive data. A HIPAA BAA starts at a $1,000 per month committed tier. |
| Can real health data run on Vercel? | S43 to S46 | Not on published Hobby or standard Pro terms. The DPA prohibits sensitive data and applies only to Pro and Enterprise. Hobby content may be used for model training. A HIPAA BAA is a paid Pro add-on. |
| What does Keycloak require outside development? | S47, S48 | The `start` command with a hostname and TLS, an external database, trusted proxy headers and private admin and management paths. |
| How would the FTC breach rule treat a host of encrypted summaries? | S49, S50, with A34 | It depends on whether the operator is a vendor of personal health records and whether the data counts as secured. Counsel decides. |

Open after this check:

- Google Play has not been asked. The [drafted question](../architecture/privacy-and-publishing.md#question-for-google-play) covers care support, Limited Use, monitoring and incompatible platforms (S37).
- No provider agreement has been requested or reviewed. Published pages are not a contract (S52).
- The FTC compliance page, the current HHS breach guidance page and the Railway trust center refused automated retrieval (S51). Recheck them in a browser.
- [Synthetic staging](../verification/hosted-staging.md) is deployed. A successful sign-in does not verify the full contents or retention of provider logs, regional processing boundaries, backups or subprocessors. No real records may be processed there.
- No physical device observation exists for any sharing step.

The ledger now holds 99 rows: 48 Confirmed, 38 Qualified, 3 Corrected, 4 Unverified and 6 Proposal.

## How to read the evidence

The [evidence ledger](evidence.csv) maps A01 to A44 to the 44 appendix entries in the supplied December 14 re-audit. S01 to S55 cover additional findings and proposals. S29 to S52 carry the date December 16, 2026. S25 was corrected and S53 to S55 were added on December 21, 2026. The line number for an additional finding identifies the closest related passage. The supplied copy contains 145 internal citation markers, with direct web links in only eight appendix rows. The ledger supplies independently located sources. It cannot reconstruct the original author's browsing history.

- **Confirmed** means the cited material supports the specific finding.
- **Qualified** means the conclusion depends on a population, implementation, version or legal context.
- **Corrected** records a specific change to a claim or example.
- **Unverified** identifies an open factual or device test.
- **Proposal** identifies a design choice that needs evaluation.

The review covers the appendix and selected high-impact claims in the body. It does not certify clinical performance, legal compliance, current promotions or third-party software behavior. Recheck changing policies, SDKs and profiles before release.
