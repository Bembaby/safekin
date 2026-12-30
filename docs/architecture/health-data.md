# Health data ingestion, normalization and calculations

[Decisions 29 to 35](README.md#architecture-decisions) · [Android](android.md) · [Local database](android-database.md) · [Data and sync](data-and-sync.md) · [Processing tab in the system map](system-map.html) · [Evidence ledger](../research/evidence.csv)

**First implementation, December 15, 2026.** A separate synthetic writer exercised initial reads, a step correction and deletion through the Android 16 emulator's Health Connect service. This does not establish Samsung Health or physical watch coverage. SafeKin Local requests read permissions individually. SafeKin Lab exercises the same rules with fixed examples. The following design also covers planned acceptance work and use on physical devices.

## Processing path

Use the [existing Android modules](android.md#module-plan). Keep measurement definitions, validation, normalization, source selection, calculations, coverage and comparisons in separate packages in `:core:domain`. Use pure Kotlin with explicit inputs, a reporting zone and an injected clock. Keep SDK classes, SQL and network access inside adapters.

| Stage | Responsibility | Output |
| --- | --- | --- |
| 1. Ingestion | `:core:healthconnect` reads permitted types. `:core:data` coordinates source adapters, manual entry, journal and optional watch input. | Typed observations, edits or deletions with source identity and read status. |
| 2. Validation | Check structure, units, required fields, interval order and source identity. | Accepted fields or a specific reason to exclude an input. |
| 3. Normalization | Map equivalent units and preserve the original meaning. | Original and canonical values, method, provenance and normalization version. |
| 4. Reconciliation | Resolve replay, corrections and source overlap by metric. Commit each page through `:core:database`. | Consistent local records, checkpoint and affected dates. |
| 5. Daily calculation | Recompute affected days through SummaryWorker and check the input version at commit. | Current daily result or explicit gap with quality indicators. |
| 6. Historical analysis | Evaluate fixed windows from one consistent local snapshot on demand. | Eligible observations, counts, exclusions and supported comparisons. |
| 7. Presentation | `:feature:reports` renders the [visit snapshot](visit-reports.md#one-immutable-snapshot). Independently, `:core:sync` may deliver approved encrypted daily results. | Offline summary, PDF or CSV. Optional sharing requires its own policy and approval. |

A report never triggers a publication. The first hosted trial covers **combined daily steps and sleep session duration only**. Keep raw records, source IDs, manual readings, notes, check-ins, report files and experimental analyses out of the hosted flow. Spring Boot checks authorization, metadata, expiry and revisions. It has no health calculation role. Follow the [encrypted delivery contract](data-and-sync.md#encrypted-delivery) and [release checks](access-and-operations.md#release-boundary), including [Google Play Limited Use](https://support.google.com/googleplay/android-developer/answer/16558241?hl=en) review before enabling real transfers.

## Inputs and repair

[Samsung documents](https://developer.samsung.com/health/health-connect-faq.html) a path from the watch through Samsung Health on the paired phone to Health Connect. Timing varies. The [record mapping](https://developer.samsung.com/health/blog/en/accessing-samsung-health-data-through-health-connect) cannot establish what a particular watch exports. Verify the Galaxy Watch Ultra and phone using [the device exercise](../research/README.md#what-to-verify-on-the-actual-devices). Evidence S01, S02 and S23 distinguish documented support from open checks.

- Start with read-only Health Connect, manual cuff readings and symptom history. Keep the optional watch check-in separate. Evaluate Samsung Health Data SDK, Wear OS Health Services, Samsung Sensor SDK or external device adapters only for a verified gap. Review each source's distribution rules and permissions first.
- Use one import path for setup, foreground refresh, manual refresh, authorized background attempts about every 30 minutes and daily reconciliation. Follow the [worker rules](android.md#background-work-and-consent). Separate the latest observation, last attempt and last successful import. A successful read can return no measurements.
- Capture one [changes token per type](https://developer.android.com/health-and-fitness/health-connect/sync-data) before paging. Replay changes after the initial read. Scope IDs by local profile, store and type. An unchanged replay is a no-op. An update replaces its series atomically. Distinct observations at the same instant survive. A deletion may supply only the source ID.
- Before replacement or removal, find prior dates and known contributors. Invalidate affected old and new days, dependent previews and obsolete queued deliveries. Save changes, dirty dates and checkpoint together. Resolve an ambiguous update or expired token against an equivalently readable range. Permission loss or a failed read cannot prove deletion.
- Run [repair and revision checks](android-database.md#transactions-and-repair) before committing results. Stop affected reads, uploads and key releases on permission loss. Keep withdrawal available. If a previously published result becomes invalid and cannot be replaced, request authenticated removal. Routine [detail expiry](android-database.md#local-retention) alone can leave a valid daily result with limited supporting detail.

## Measurement contract

Use a common source identity and provenance header with typed observations. Preserve original value and unit, source record identity, writer, device and method when known, source version when supplied, observed instants and original offsets, import time, quality flags and the normalization rule version. Keep unknown fields unknown. The [writer](https://developer.android.com/health-and-fitness/health-connect/metadata) can represent multiple devices.

Retain original and canonical representations under the same encrypted storage and deletion rules. Store one value when the representations coincide. Keep only needed fields from the source. Reject ambiguous units, nonfinite values, overflow and malformed intervals from calculation. Preserve an exclusion reason locally. If a page cannot be safely accounted for, leave its checkpoint unchanged and show an incomplete refresh. An unusual value alone is never a reason to discard, clamp or replace it.

| Measurement | Canonical unit | Meaning and initial scope |
| --- | --- | --- |
| Steps | count | Combined aggregate for the reporting day. |
| Heart rate | bpm | Timed samples. Separate ordinary, exercise, unknown context and any explicitly supplied resting values. |
| Sleep | seconds | Session spans and recorded stages are separate. |
| Blood pressure | mmHg | Preserve systolic and diastolic together. Manual cuff entries and imported measurements stay separate. |
| Symptoms | No numeric unit | Wearer wording, event time and entry time. Preserve corrections. |
| Heart rate variability | ms | Imported RMSSD only. Keep other methods separate. |
| Oxygen saturation | % | Individual reported points. A gap says nothing about oxygen levels between points. |
| Respiratory rate | breaths/min | Individual reported points with recording method. |
| Temperature | °C | Skin differences carry a site and an optional baseline. Keep absolute body temperature separate. |
| Blood glucose | mg/dL | Future. Keep original unit, device, measurement method and context. |
| Weight | kg | Preserve source and method. |
| Distance | meters | Retain the source and interval supplied. |
| Energy expenditure | kcal | Keep active and total energy separate. |

Use explicit, reviewed conversions within the same measurement and method. Retain calculation precision and round only for display. Switching display units must leave stored observations and results unchanged. Future units reserve meanings only. They grant no collection or publishing permission.

## Wearable readings on the phone

The wearer chooses each measurement separately. The Play phone requests steps, heart rate and sleep only. [Health Connect sleep sessions](https://developer.android.com/health-and-fitness/health-connect/features/sleep-sessions) can already carry stages under the sleep grant. In the private phone builds, the following [additional record types](https://developer.android.com/health-and-fitness/health-connect/data-types) are available for local history and selected visit reports. They start off. One Android permission may cover both steps and step cadence, or exercise and cycling cadence. SafeKin checks each switch independently. Skin temperature also needs platform feature support.

| Type of record | Readings and units | Date used |
| --- | --- | --- |
| Vital signs | Oxygen saturation (%), respiratory rate (breaths/min), resting heart rate (bpm), RMSSD (ms), body temperature (°C), blood pressure (mmHg) | Measurement instant |
| Timed series | Skin temperature changes (°C), step cadence (steps/min), speed (m/s), power (W), cycling cadence (rpm) | Each timestamped point |
| Activity intervals | Distance (m), floors climbed, elevation gain (m), exercise session duration (min), active or total energy (kcal), wheelchair pushes | Interval start, including a span crossing midnight |
| Fitness and body measurements | VO2 max (mL/kg/min), weight, lean body mass, body water mass and bone mass (kg), body fat (%), basal metabolic rate (kcal/day) | Measurement instant |

Use the reporting zone for dates. Keep recording app, device where supplied, method, context, measurement site, posture, activity type and any skin temperature baseline distinct as applicable. Show count, observed range, median, first and last timestamps and latest value for each group. For blood pressure, keep the latest actual pair and count. Never combine two readings into a new pair. Interval summaries describe individual records. They can overlap, and elapsed exercise can include pauses. Keep these descriptive results out of daily comparisons.

The phone displays estimated light, deep and REM durations, unspecified sleep, awake states and time out of bed as reported. Unknown intervals and gaps stay unclassified. Group nights and naps by end date and use elapsed time. Sum durations before converting to whole seconds. Distribute any leftover whole seconds to the largest fractional remainders among the observed phases and gaps. The components then reconcile to the session duration. A session alone supplies no evidence for any particular stage. Overlapping or invalid stage intervals suppress the affected breakdown. Conflicting sources prevent pooling. Separate the date coverage of detailed stages from the coverage of sessions. Keep stage totals and raw intervals subject to detail expiry.

These are records available to SafeKin, with no guarantee of a particular writer or device. A reading can come from another app, a phone, a scale or a manual entry. Check both [documented mappings](../research/README.md) and [the actual devices](../verification/device-check.md). SafeKin does not infer breathing pauses, an apnea index, frailty, fall risk or treatment advice. It does not request exercise routes or import clinical reports, proprietary scores or alerts. No additional category enters the family sender, dashboard or a server.

## Quality and eligibility

Keep independent indicators with reasons on the applicable observation, day or comparison. Never collapse these into a single confidence score.

| Indicators | Effect |
| --- | --- |
| Valid, invalid | Describe structural checks only. Exclude a malformed value from calculations. Keep any reviewable original protected. |
| Missing, partial | Distinguish an empty result from known incomplete input. Never fill a gap with zero. Exclude known incomplete totals from comparisons and numeric publication. |
| Stale | Show last successful refresh and observation dates. A delayed refresh cannot establish what happened during the gap. |
| Conflicting | Keep alternatives visible. Withhold the affected combined result until resolved. |
| Manual, estimated | Label the method. Do not silently pool incompatible methods. |
| Source changed, unverified | Mark the affected range. Withhold a comparison across an unresolved change in source, device or method. |

Track read permission, provider availability, history limits, pending repair and wear coverage separately. Valid and manual can coexist. A closed day with an eligible reported total may still have unknown wear time. A genuine reported zero counts. An absent aggregate, unreadable interval or invalidated day cannot supply a new numeric total. Distinguish a saved, still-valid result from a fresh read. Label its last successful refresh. A withheld comparison never hides otherwise usable observations.

## Daily rules

Construct each reporting day from the start of that local date up to, but excluding, the start of the next date in the selected IANA zone. Measure elapsed time between instants. Days can span 23 or 25 hours. Preserve original offsets for travel. Use [the zone rebuild procedure](data-and-sync.md#which-values-count) after a reporting zone change. Keep the current day provisional.

| Input | Daily result and reconciliation |
| --- | --- |
| Steps | Query the [Health Connect activity aggregate](https://developer.android.com/health-and-fitness/health-connect/aggregate-data) for the day. Preserve query bounds, policy and available origins. Never add raw rows to that total or invent contributing records. Refresh affected and visible dates to detect possible priority changes. |
| Sleep sessions | Select one writer. Assign each session, including naps, to the date it ends. Record count, start and end times and total elapsed duration of nonoverlapping sessions. Withhold a total for unresolved overlaps. Recorded sessions may include awake time. |
| Sleep stages | Count only supported intervals inside the parent session. Sum elapsed duration by stage, report unclassified gaps and withhold conflicting stage totals. Missing stages leave the parent session usable. |
| Heart rate | For each comparable source, method and context, calculate minimum, maximum, median, sample count and elapsed span from first to last sample. Keep distinct writers separate. These describe the samples. Never infer wear duration or derive a resting value from the minimum. Android defines separate [sampled](https://developer.android.com/reference/androidx/health/connect/client/records/HeartRateRecord) and [resting](https://developer.android.com/reference/androidx/health/connect/client/records/RestingHeartRateRecord) records. |
| Cuff readings and symptoms | Present individual pairs and timestamped entries as context. Keep corrections attached to their own entries. A similar imported measurement stays separate. Never infer a cause from the timing of a note. |

**Check step sources at setup.** On [supported phones](https://developer.android.com/health-and-fitness/health-connect/features/steps), granting step access can start phone counting. Unfiltered totals can include the phone. After permission is granted, compare the available origins in readable historical dates with those after setup. A new origin is a reason to check comparability. An attribution label alone cannot establish a new device. Label combined totals and withhold an unexplained cross-source change. See evidence S07 to S09.

## Historical comparisons

Offer 7, 14, 30 and 90 days, 6 and 12 calendar months and custom dates. A display range alone does not define a comparison. Use two fixed, nonoverlapping periods in one reporting zone. Evaluate each metric separately. Compare compatible daily results with equal weight per eligible day. Keep the underlying dates visible.

1. Default to the last seven closed days and the preceding 28. Require at least **5 of 7** and **20 of 28** comparable days. For custom comparisons require at least 70 percent of each window, rounded up to a whole day, and at least two eligible days per window. Never shift a window to replace missing days.
2. Show actual coverage and exclusions. [Default history access](https://developer.android.com/health-and-fitness/health-connect/read-data) for other apps may reach only 30 days before the first permission grant. Request extended history separately. Count a partial boundary date only when completeness is established.
3. Withhold the change if either window fails or sources, methods or calculation versions are incompatible. Preserve independently usable results with their own labels. Explain the reason in the report.
4. Sort eligible daily values. Take the middle value for an odd count and average the middle two for an even count. Report the recent median minus the earlier median in the same unit for both periods. Divide that difference by the earlier median and multiply by 100 for percentage change. With a zero earlier median, show only the difference in units.
5. Where useful, show the interquartile range as the 75th percentile minus the 25th. For reproducible trial examples, use linear interpolation at zero-based position `(n - 1) × p` in sorted values for percentile fraction `p`. Version any change in this convention.

These are display rules. Use one [visit snapshot](android-database.md#visit-snapshot) for the summary, PDF and CSV. Include dates, reporting zone, sources, last successful import, coverage, exclusions and calculation version. Apply the [chart and print rules](visit-reports.md#charts-and-print). Keep patient identifiers and journal text out of structured exports.

### Experimental personal baselines

Evaluate rolling medians, median absolute deviation (the median distance from the median), historical percentile ranges, changes in variability and sustained changes across comparable days. Test the proposed 42 to 90 days of prior history separately from the recent period. Keep this analysis experimental and outside first-release reports and sharing. A personal reference period cannot establish good health. No diagnostic cutoffs, predictive claims, treatment advice or emergency alerts. See [research review](../research/README.md#what-the-report-gets-right-and-where-to-tighten-it) and evidence S21 to S23.

## Versioning and correction

| Version | When it changes |
| --- | --- |
| Normalization version | Mapping from original fields to canonical meaning or units changes. Reprocess affected originals when available. |
| Input version | An observation, source selection or applicable input to a day changes. Increment DayState and reject stale work. |
| Calculation version | A formula, inclusion or coverage rule changes. Record the exact rule versions used, independently of the API. |
| Publication revision | A shared result is replaced or withdrawn. Advance independently for each destination, generation, metric, kind and date. |

Start daily steps, sleep session duration, heart rate sample statistics, period comparison and coverage assessment at version **1.0** each. Keep the local summary revision separate from the formula version. A report-only change can regenerate the comparison without rewriting every daily result. On a rule upgrade, identify affected results and rebuild where allowed. If detail has expired, label the previous method and limits. Never relabel an old result as recalculated, compare incompatible versions or keep a known invalid result available. A late acknowledgement cannot authorize an obsolete revision.

## Synthetic acceptance cases

These are expected results for the first implementation. Use a fixed clock on December 8, 2026 in America/New_York, the same combined step policy and complete date boundaries. The following totals are in chronological order within each row. Each gap represents a missing total.

| Dates in 2026 | Seven daily step totals |
| --- | --- |
| Nov 3 to 9 | 4700, 5400, 5100, 5900, 5000, 6200, 4500 |
| Nov 10 to 16 | 5700, 4600, gap, 5300, 4900, 5600, 4800 |
| Nov 17 to 23 | 6100, 4300, 5800, 5000, 5500, gap, 4400 |
| Nov 24 to 30 | 4800, 5900, 4200, 5400, 5000, 6000, 5700 |
| Dec 1 to 7 | 4100, 3600, 4000, gap, 5100, 3200, 3800 |

Start each variation from the original inputs.

| Case | Expected result |
| --- | --- |
| [Visit example](../research/README.md#what-could-go-on-the-first-page) | 26 of 28 and 6 of 7 usable. Medians 5,200 and 3,900. Down 1,300 steps or 25 percent. Under the trial percentile rule the recent quartiles are 3,650 and 4,075, for an interquartile range of 425 steps. |
| Late correction | Replace December 2 with 5,600. Recent median 4,050. Down 1,150 steps or 22.1 percent at one decimal. Replaying the edit changes nothing. Invalidate the prior preview. |
| More gaps | Remove December 2 and 6. Four recent days remain. Withhold the comparison. Test 19 of 28 separately and verify that exactly 5 of 7 and 20 of 28 pass together. |
| Changed source | Phone counting may have begun December 1. Despite adequate day counts, withhold the cross-period change until comparability is resolved. |
| Reported zero | Replace the December 4 gap with a reported zero. Count seven days. The median becomes 3,800. Test a separate zero earlier median and omit the percentage. |
| Sample statistics | For one writer at 06:00, 12:00 and 20:00 on December 1 with 72, 88 and 76 bpm, expect min 72, median 76, max 88, count 3 and span 14 hours. Wear time remains unknown. Keep a second writer at 12:00 separate. |
| Sleep correction | A session from 23:00 to 06:00 ending December 2 plus a 30-minute nap yields two sessions and 27,000 seconds on December 2. Missing stages remain unknown. Add a conflicting overlap and withhold the session total. |
| Units and version changes | Convert a 90-minute duration to 5,400 seconds and retain the source unit. Test unknown units, rounding, incompatible versions, a rule change after detail expiry and a stale worker. |
| Recovery | Run the [database exercises](android-database.md#indexes-and-verification) for interrupted imports, ID-only deletions, permission loss, travel, clock changes, expired inputs and stale receipts. Confirm that local reporting works without a server. |

Keep each rule's synthetic inputs and expected results together under the [development standards](../../CONTRIBUTING.md#evidence-required-for-a-change). Physical measurements and exported reports stay out of the repository.
