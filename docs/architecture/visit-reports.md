# Doctor visit reports and data export

The [local walkthrough](../../TESTING.md) includes read-only Visit Mode and review of generated files. SafeKin Private and both debug builds can preview a file. Only the synthetic lab registers a temporary provider and permits exporting. Keep real records out of file handoffs until [accessible document structure](ui-and-accessibility.md#verification-and-release), provider behavior and the separate privacy review are complete.

The lab accepts `visit.pdf` or one of the seven [CSV datasets](../../android/feature/reports/src/main/kotlin/dev/safekin/reports/Csv.kt). A save opens the system picker at Downloads. A single in-memory request expires after two minutes and cannot be reused for an equal-looking replacement. Require one local document, a trusted system provider, a read and write grant, an empty file and the original name or a system duplicate suffix. Reject directory grants, selectors, alternate clips, extra URI parameters and mismatched media types. The Android 16 emulator reported `text/comma-separated-values` for a requested `text/csv` file. Accept that alias for CSV only. Recheck the visit before and after writing, sync the descriptor and compare its length with the preview. A canceled or rejected selection can leave an empty document. Sharing is a separate lab action that grants temporary read access to one exact URI. A recipient can retain bytes it has already read.

During Visit Mode a revised history, changed day or failed reload clears the outdated view. The app shows a pause screen with an explicit exit. A background change cannot return the screen directly to the journal or navigation. The pause screen does not authenticate whoever is holding an unlocked phone.

[Decisions 36 to 44](README.md#architecture-decisions) · [Reports tab in the system map](system-map.html) · [Measurement rules](health-data.md) · [Visit snapshot](android-database.md#visit-snapshot) · [Research and sample report](../research/README.md)

**Visit design and development build, December 15, 2026.** The wearer can open the report on the Android phone in airplane mode and show it to a clinician. Start with the wearer's question, what changed, the dates and the limits of the evidence. No account, remote service, fresh watch connection or clinician login is required.

Only the wearer can generate or export a SafeKin report in V1. A caregiver grant permits the approved dashboard view only. This applies even when the caregiver also has a wearer profile of their own. Spring Boot receives no report request, file, visit question or appointment date. This design adds no API route, server table or report archive.

For development, the [fixture-only task](../../TESTING.md#generate-visit-examples) exercises the PDF and CSV renderers directly from test sources outside the installed app. It writes only to a fresh directory outside the checkout. The generator has no account, phone database or network input.

## What the wearer chooses

1. **Pick a template and dates.** Show available history, the last successful import and late, missing or expired detail. Let the wearer change individual sections. Never expand permissions or start a new import just to render a report.
2. **Choose context.** Offer a question in the wearer's own words. Leave name, age and other personal identifiers off by default. Choose each identifier and journal entry explicitly for this report. Preview the selected wording since it may identify someone. A symptom template or comprehensive report never selects all private notes. A [watch mark](wear-os.md#what-the-wearer-gets) can help the wearer recall an event. Include only the separately saved and explicitly selected journal context. Keep raw marks out of the PDF and CSV.
3. **Review the result.** Highlight the selected profile, dates, metrics, detail level, identifiers, notes and exclusions. Explain any suppressed comparison. Let the wearer inspect the exact pages or selected CSV files, fields and rows before release.
4. **Show, share or save.** Showing the phone screen is the default. Sharing a file with an app and saving a persistent copy are separate deliberate actions. Neither changes caregiver access, upload consent or hosted retention.

### Templates

| Template | Suggested sections |
| --- | --- |
| General doctor visit | Question, selected recent changes, activity, sleep, available vital measurements and gaps |
| Cardiovascular | Heart rate by context, individual paired cuff readings and selected symptoms |
| Sleep | Session durations, timing, naps, available stages and gaps |
| Activity and mobility | Combined steps, changes across comparable periods and selected limitations |
| Symptom history | Only chosen events and measurements on a chronological timeline |
| Comprehensive | All selected available categories, supporting tables and exclusions |
| Custom | Individual sections, dates, metrics and level of detail |

Templates control presentation. They all use the same [daily and comparison rules](health-data.md#daily-rules). An unavailable metric gets a reason when requested. Add further sources only after permission, device and measurement review.

### Reporting periods

Offer 7, 14, 30 or 90 days, 6 or 12 calendar months, custom dates and **Since the previous appointment**. Show explicit start and end dates and the reporting zone. Allow the wearer to remember, edit or clear one optional previous appointment date in the protected local profile. Never infer a visit from a generated report or silently advance that date.

For the appointment shortcut, propose the saved date through the last closed day, inclusive. Confirm or adjust the range before generation. If the date is absent, ask for it or let the wearer choose another range. Explain an empty interval. Show the earliest usable date without shifting requested dates. Keep current-day observations provisional and out of closed-day comparisons.

A display range alone does not authorize older observations in an export. Preview both periods for a comparison. The [default comparison](health-data.md#historical-comparisons) uses seven recent and 28 preceding closed days with at least five and 20 comparable days respectively. Keep counts and exclusions visible when a change is withheld. Never silently add earlier detail. Explain sessions assigned by end date that begin before the selected range and preview the actual times included before exporting detail. In the local builds, keep heart samples inside the chosen dates and show just their times. Omit any activity interval that falls partly outside those dates. Its total cannot be split reliably. The independent daily aggregate is unchanged. Warn in the preview if an included sleep session started before the first day.

## Four levels of detail

| Level | Contents |
| --- | --- |
| Visit summary | One printable page with the selected question and identifiers, reporting period, supported changes, selected vitals, activity and sleep, chosen symptom context, sources and material gaps. |
| Detailed report | Optional appendix with charts, equivalent tables, comparable days, methods, counts, exclusions, source changes and calculation versions. |
| Measurement history | Drill down to retained observations, original times, known offsets, units, method and source. Show which detail has expired and where an aggregate has no identifiable contributing rows. |
| Structured export | Selected, versioned CSV datasets for analysis. Show scope and available rows independently for each file. |

Show preparation time separately from the latest observation and last successful import. The phone and PDF show a source end time only if the latest end falls inside the selected, verified dates. If it falls outside, leave that value out. The last successful import time describes a refresh and may be later. Use the reported device only when known. [Samsung synchronization](https://developer.samsung.com/health/health-connect-faq.html) can lag. The paired watch still needs [physical verification](../research/README.md#what-to-verify-on-the-actual-devices). A missing value is never evidence of zero, continuous wear or good health. Leave clinical interpretation to the reader. Exclude experimental baselines, diagnoses and predictions.

### Charts and print

| Section | Presentation and limits |
| --- | --- |
| Heart rate | Timestamped points and daily ranges with sample counts. Separate exercise, explicitly reported resting and other sources or contexts. Never connect unknown intervals or infer wear time. |
| Blood pressure | Keep systolic and diastolic together at the same measurement time. Show mmHg, manual origin and selected context. |
| Activity | Daily step bars with period medians and source changes. Identify combined totals that may include the phone. Keep underlying activity intervals distinct from [Health Connect aggregates](https://developer.android.com/health-and-fitness/health-connect/aggregate-data). |
| Sleep | Show session duration and a separate daily breakdown of estimates. The phone can plot one selected phase across dates. The daily PDF table shows durations. Exact stage intervals require the retained detail and stage choices. Include naps, missing stages, gaps and overlaps. Recorded session duration can include awake time. |
| Symptoms and events | Dated entries in chronological order with their source. Preserve the distinction between event time and entry time. Timing alone cannot establish a cause. |
| Comparisons and availability | Side-by-side periods with dates, units, counts, exclusions and a calendar of usable, partial and missing days. |

Label axes, dates, units and sources. Use symbols or text alongside color. Provide equivalent numerical tables and accessible reading order on the phone. Test large text, TalkBack and grayscale printing. The phone layout can reflow. The printed summary must remain legible on one page on both A4 and US Letter. Move overflow to a named appendix with page references. If a summary-only selection would omit requested content, explain the overflow and let the wearer include the appendix or revise the selection. Never silently clip, shrink or disclose more.

## One immutable snapshot

| Component | Responsibility |
| --- | --- |
| Report request and template selection | `:feature:reports` captures the wearer's selections. `:core:domain` resolves scope, date boundaries and eligibility. |
| Snapshot builder | `:core:data` coordinates a consistent, bounded read through `:core:database`. Capture selected inputs, their revisions, source policy, rule versions and availability. Release database reads before rendering. |
| Report model | `:core:domain` assembles immutable results, dates, units, sources, exclusions and chosen context once. Provide each renderer only its permitted fields. |
| Phone view, PDF renderer and CSV writer | `:feature:reports` presents the model. Renderers format supplied results. They cannot query Health Connect or Room, recompute statistics or request new permissions. |
| Export coordinator and cleanup | `:feature:reports` coordinates preview, confirmation and release using `:core:security` for protected file access. The existing [CleanupWorker](android.md#background-work-and-consent) sweeps abandoned or expired staging files. |
| Test fixtures | `:core:testing` supplies a fixed clock, fake sources and synthetic inputs for every renderer. |

Freeze the selected profile, inputs, reporting zone, reference periods, selection and generation time together. For dense histories, use bounded reads with a stable revision check across pages. Restart if the inputs changed. Render large files in bounded chunks from frozen data without holding a write lock. If the requested output cannot fit safely, offer a smaller selection and require a new preview. Never silently drop rows.

The phone [pages the journal](android-database.md#journal-and-report-reads) independently. For a visit it fetches the selected note IDs in groups of at most 400, bounded by dates and retention. Cuff rows are read only when included. Raw marks never enter the snapshot. Each visit allows up to 1,000 notes and 1,000 cuff readings. A larger request stops before rendering. Keep the date choice for this report separate from remembering a previous appointment.

Recheck the selected profile, data and rule versions, retention, chosen fields and applicable authority before handing off a file or writing to a selected destination. A correction, erasure, expiry or selection change that affects the output invalidates the preview and staged bytes. Rebuild and confirm again. A saved or delivered copy cannot be updated or recalled.

### PDF

The Android renderer uses a fixed PDF 1.7 writer with embedded [Noto Sans](../../android/feature/reports/FONTS.md), tagged headings, table rows, column headers and Unicode maps. The immutable visit model is its only input. Android PdfRenderer displays each actual page alongside an optional text equivalent. Unsupported text and excessive size fail closed. A summary that overflows requires a new choice. JVM tests inspect structure and extracted text using PDFBox. This is not certification of PDF accessibility. Verify reading order with assistive technology and physical copies at both sizes.

## CSV datasets

Use UTF-8, stable headers, comma delimiters, consistent field counts and [RFC 4180 quoting](https://datatracker.ietf.org/doc/html/rfc4180). Version each dataset independently of calculation rules and the REST API. Use machine-readable dates, timestamps with an explicit UTC offset or UTC marker, known original offsets, the IANA reporting zone and unambiguous units. Keep unavailable original offsets unknown. Use a decimal point and no thousands separators.

| File | Row meaning |
| --- | --- |
| `daily.csv` | One selected daily result per reporting date, metric and applicable source group or statistic. Include gap rows for requested days without usable totals. |
| `heart_rate.csv` | One retained timed sample, bpm, source category, measurement context and quality. |
| `blood_pressure.csv` | One manual systolic and diastolic pair with timestamp, mmHg and method. |
| `wearable.csv` | One selected, retained [additional measurement](health-data.md#wearable-readings-on-the-phone) or point of a series. Include the time, an interval end when applicable, units, source reference and relevant qualifier. Keep imported pressure pairs and skin temperature changes with their optional baseline intact. |
| `sleep_sessions.csv` | One session with start, end, elapsed seconds, reporting date, source and a reference unique within this export for its stages. |
| `sleep_stages.csv` | One retained stage interval with stage code, boundaries and the matching session reference. Never infer a missing stage. |
| `activity.csv` | One selected recorded activity interval with its metric, units, source and quality. These rows may overlap. Never add them to the combined daily total. |

Include schema version, preparation time, reporting date and zone, source category, applicable calculation versions, quality, eligibility and exclusion reasons as appropriate. Use a blank numeric field and an explicit status for a gap. A missing sleep day has a blank session count. A reported zero is numeric. Keep unavailable or expired detail visible in the preview. File-local references must not expose provider IDs, database keys or stable device identifiers.

Exclude patient identifiers, questions, unrestricted text and journal contents in V1, even when selected for the PDF. Use validated numbers, dates and controlled codes. Map incoming labels to approved values. Reject unexpected cells or unsafe text before writing the file. Quoting alone cannot prevent [spreadsheet formula interpretation](https://owasp.org/www-community/attacks/CSV_Injection). Treat all files as sensitive, including those without a name.

### Sleep and additional measurements

The Sleep template starts with estimated stages selected. The wearer can turn them off independently. General visits keep the original categories and leave stages off. Selecting a new measurement in Settings never adds it to a visit automatically. Selecting a report section never grants a read. Stage totals require sleep and the stage choice. Raw stages also require retained detail. Show coverage by date, the latest available session date and its stage times when available. Use the daily appendix to inspect other dates. Keep unspecified sleep separate from light, deep and REM. Preserve gaps and conflicts.

`daily.csv` uses schema 2 when the report includes estimated stages or additional measurements. Otherwise it keeps schema 1. Schema 2 adds stage status, per-stage and unclassified seconds, measurement qualifier, baseline, latest value, optional diastolic value and first and last sample instants. A blank stage field means the stage had no usable reported duration. A pressure quantity is the systolic member of the last actual pair. Other additional quantities are medians of samples or of individual intervals for that group. When detail expires, stage seconds and additional measurement times are blank. The daily result can still show the latest value or pressure pair until the daily summary expires.

`wearable.csv` uses its own schema 1 and requires retained detail. Both files exclude writer names and stable IDs. The private phone previews these reports locally.

## File handoff and privacy

| Action | Authority and lifetime |
| --- | --- |
| Show on phone | Render locally without creating a shared file. The clinician needs no account. |
| Share a copy | After preview and explicit confirmation, grant the selected receiving app temporary read access to the exact requested files. The receiving app may retain a copy. |
| Save a copy | In the lab, use the Android [document picker](https://developer.android.com/training/data-storage/shared/documents-files) with `ACTION_CREATE_DOCUMENT` and [local-only selection](https://developer.android.com/reference/android/content/Intent#EXTRA_LOCAL_ONLY). Independently validate the system Downloads or primary storage destination. The wearer manages this unencrypted copy. Other apps or backups may retain it. |

- The development build keeps a single reviewed artifact in process memory. For seekable PDF preview and authorized reads, it opens a private file, unlinks the filename **before writing**, and closes descriptors after use. The provider only issues a random marker inside the narrow grant path. It stores no file there. Process loss denies new reads. The two-minute expiry check uses the monotonic clock. Existing readers can finish.
- Use a non-exported [FileProvider](https://developer.android.com/reference/androidx/core/content/FileProvider) configured for temporary URI grants and a [narrow directory](https://developer.android.com/privacy-and-security/risks/file-providers). Use a fresh content URI per staged file, the correct MIME type and read-only permission. Never grant directory, write or persistent access to staged content. External requests cannot select a profile or start an export. Validate returned picker data against the outstanding request.
- A picker result or share sheet dismissal cannot prove that a recipient read the file. Never promise delivery. Revoke grants and remove private copies at the end of authorized use or expiry. Remove cancelled and failed staging files. Sweep abandoned files on launch and with cleanup work. Do not interrupt an active authorized read. Validate grant lifetime and expiry handling on supported devices before release.
- On a failed save, report the failure, remove any partial destination file where possible and warn if a copy may remain. Never silently retry to another destination. A saved copy, printout, screenshot or file retained by a recipient can outlive the original. Revoking a caregiver or deleting a local profile cannot recall it.
- SafeKin's hosted end-to-end encryption does not protect an ordinary PDF or CSV once released. Review each external handoff under [Health Connect Limited Use](https://support.google.com/googleplay/android-developer/answer/16558241?hl=en) and [distribution requirements](access-and-operations.md#release-boundary). Resolve eligibility for the specific flow before enabling it with real data.

## Acceptance evidence

These are planned exercises. Use synthetic data only. Keep generated reports and test artifacts outside the repository.

| Exercise | Expected result |
| --- | --- |
| Offline appointment | With no account, host or fresh sync, reproduce the [visit example](../research/README.md#what-could-go-on-the-first-page). A clinician can locate the question, comparison dates, sources, gaps and limitations. Record usability findings before claiming the format works. |
| Same inputs everywhere | Use the [35-day fixture](health-data.md#synthetic-acceptance-cases). Screen and PDF show 5,200 and 3,900 steps with 26 of 28 and 6 of 7 usable days. Selecting daily steps alone produces 35 rows in `daily.csv`. The eligible rows reproduce both medians. November 12, November 22 and December 4 are gaps. A reported zero remains distinct. |
| Correction or erasure | Correct December 2 after preview. Block release of the old snapshot. The new recent median is 4,050. Recheck after a deleted note, expired detail, rule change, profile switch and cancelled selection. |
| Scope | Test all templates, a missing or edited previous appointment date, overnight boundaries, a year of dense history and unavailable dates. No unchecked identifier or note appears in any output, filename or PDF metadata. A selected note can appear on screen and in the PDF, never in CSV. |
| Format and accessibility | Check each CSV schema, quoting, timestamps, paired fields and safe handling of formula-like source text. Inspect searchable PDF text, page references, long labels and tables on both paper sizes. Verify enlarged text, TalkBack, grayscale and numerical alternatives. |
| Interrupted export | Simulate low storage, cancellation, process death, a failed provider write and slow reads. Verify explicit status, cleanup on restart and no unexplained truncation. |
| Isolation | Run the [export security checks](security-verification.md#visit-report-exports). No caregiver, other profile or unapproved app can use SafeKin to obtain report files. Local report generation causes no SafeKin network traffic. |

## Later reviews

Evaluate JSON portability and ZIP packaging for a later release. Review FHIR R4 separately with the intended receiving system, agreed profiles, units and validation examples. See [evidence A40, S11 and S12](../research/evidence.csv). Review [encrypted recovery](access-and-operations.md#lost-devices-and-recovery) independently. A personal export cannot restore device trust, credentials or grants. A caregiver request for individual wearer-approved exports would require a new authorization design.
