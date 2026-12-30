# UI design and accessibility

[Decisions 114 to 125](README.md#architecture-decisions) · [UX tab](system-map.html) · [Development standards](../../CONTRIBUTING.md) · [Release tests](testing.md#client-verification)

**Approved design, December 15, 2026.** A wearer should be able to record an event, understand a gap, open a report in airplane mode and stop sharing without coaching. A caregiver should be able to identify the selected person, the observation date and the limits of their access. The [local verification record](../verification/README.md) covers the browser and emulators. Accessibility conformance and usability on physical devices still require review.

The local walkthrough uses [synthetic observations](health-data.md#synthetic-acceptance-cases). Its phone, watch, caregiver and visit examples illustrate selected interactions. Use the [local testing guide](../../TESTING.md) for the separate signed-in family trial. The [private phone build](../verification/private-phone.md) works offline and has no sharing connection. No production accounts or real family transfers are available.

## Visual language

SafeKin looks like a home health log, filled in with a pen and marked with a highlighter. The page is the record. A gray tray is where someone does something. The highlighter means "look here": the current page, a pressed choice, the recent week or a selected day. It never reports a health status.

Share named roles and behavior across Android Material 3, Wear Compose Material 3 and the React dashboard. Use native controls for each platform. The Android colors, type and icon live in [`:core:designsystem`](../../android/core/designsystem/src/main/kotlin/dev/safekin/designsystem/Palette.kt) and the web keeps the same values in [one token file](../../web/src/shared/ui/tokens.css). Change both together. Follow the system theme by default and offer light and dark preferences. Verify every foreground and background pair in each supported theme, including high contrast and forced colors.

| Role | Light | Dark | Use |
| --- | --- | --- | --- |
| Page | `#FFFFFF` | `#15171C` | Recorded values and settings, under a rule. No cards. |
| Tray | `#EEF1F6` | `#20242C` | Forms and choices. |
| Ink | `#12161F` | `#F3F4F6` | Headings, measurements and body text. Figures are never blue, so they cannot be mistaken for links. |
| Soft ink | `#4B5466` | `#B8BEC9` | Units, sources and supporting text. Keep essential limits equally legible. |
| Pen | `#1C3FA8` | `#9DC0FF` | Bars, links and primary actions. The earlier period uses a lighter pen, `#6B82C4` or `#6583BD`. |
| Highlighter | `#FFE34D` | `#FFE04A` | The current page or choice, always behind dark text. |
| Alert | `#B3211C` | `#FF9F96` | Errors and destructive actions, always with words. |

Set text in Radio Canada, which keeps I, l and 1 apart and leaves the zero plain so 3,800 never looks struck out. Set pairing codes in Atkinson Hyperlegible Mono, where a slashed zero cannot pass for the letter O. Both are bundled with each client. The [Android copies](../../android/core/designsystem/FONTS.md) record their source and license. Neither client contacts a font service.

On the phone and in the walkthrough, the main reading surface is a five-week sheet with one cell per day. A recorded day shows its figure and a bar along the floor of the cell. A recorded zero is a written 0. A day without a total stays blank. The recent seven closed days are highlighted. When large text leaves no room for figures, the dates, bars and blanks remain and the daily list carries the values.

Label destinations and actions with words. The apps use no decorative icons. The daily chart gives each kind of gap its own symbol beside its text. Use 4 and 8 dp spacing increments on Android and equivalent web spacing, with 6 dp corners and 2 dp control outlines. Destinations on the phone switch at once. Apply only subtle, optional motion and respect reduced-motion settings. Avoid automatic carousels, flashing effects, rewards and streaks.

Every client shares the [sheet mark](../../web/src/shared/ui/Identity.tsx): five rows, one with a missing day and the last one highlighted. Synthetic builds carry a strip that names their data, highlighted in the light theme and gray in the dark one. The browser bar matches it. The walkthrough labels its fictional wearer and simulators. The caregiver view identifies the selected person, access window and reporting zone. Each has separate navigation, styles and session behavior.

At phone widths, navigation moves above the content. Keep the active item visible in both themes and when colors are forced. Allow labels to wrap and stack the delivery steps when the wearer combines larger text with browser magnification. The chart and the table must agree on the selected day. A pointer preview should never displace keyboard selection or announce every bar that the pointer crosses.

## Accessibility baseline

Target [WCAG 2.2 Level AA](https://www.w3.org/TR/WCAG22/) across complete web processes, including sign-in, errors and account recovery. Use [WCAG2ICT](https://www.w3.org/TR/wcag2ict-22/) as informative guidance for software and documents alongside [Android](https://developer.android.com/guide/topics/ui/accessibility/apps) and [Wear OS](https://developer.android.com/docs/quality-guidelines/wear-app-quality) requirements. The following SafeKin defaults extend the minimum requirements in several areas.

| Area | Acceptance criteria |
| --- | --- |
| Contrast | At least 4.5:1 for normal text and 3:1 for qualifying large text. Prefer 7:1 for essential information. Require 3:1 against adjacent colors for meaningful control boundaries, state cues and graphical objects. Check actual rendered pairs, including focus and error states. |
| Touch and pointer | Minimum 48 × 48 dp on Android and Wear OS. Prefer primary phone buttons at least 56 dp tall. Aim for 44 × 44 CSS pixels on the web. Verify the [AA minimum of 24 × 24 CSS pixels and its exceptions](https://www.w3.org/WAI/WCAG22/Understanding/target-size-minimum.html) separately. Keep adjacent targets distinct. |
| Type and layout | Start phone body text at 18 sp and measurements at 28 to 36 sp. Use relative web sizing starting around 18 px at standard settings. Test [Android scaling to 200%](https://developer.android.com/about/versions/14/features#non-linear-font-scaling) where supported and maximum watch text size. Allow wrapping and vertical growth. Keep paired values, units and labels together. |
| Browser resizing | Preserve content and actions at 200% text size. Test reflow at 320 CSS pixels, including 400% zoom at a 1280 CSS pixel starting width. Limit any necessary two-dimensional scrolling to the diagram or data table and provide a readable equivalent. |
| Input and focus | Work with touch, keyboard and assistive technologies. Provide alternatives to precision gestures, dragging and hover. Use labeled native controls, semantic headings, logical order and a visible focus indicator clear of overlays. Return focus to the initiating control when a dialog closes, or a safe destination if that control no longer exists. |

Make readable defaults available to everyone. Offer larger measurements, higher contrast, reduced motion and simpler information density. Preserve dates, gaps, sources, warnings and controls at every density. Retain only non-sensitive presentation preferences on the web.

## Phone navigation and setup

Keep five primary destinations in a consistent order. Use a bar of five labels wherever every label fits complete, including a 360 dp phone at standard text size. Adapt to wider windows with a side rail or multiple panes. When a label would not fit, replace the bar with one **Navigate** menu that names the current page.

| Destination | Primary tasks |
| --- | --- |
| Home | Inspect the latest available readings, their dates, import status and gaps. Offer shortcuts to a report, a new entry and active sharing controls. |
| History | Select a metric and range. Move between summaries, equivalent tables and retained observations with source detail. |
| Journal | Add or correct manual measurements and notes. Review a watch mark and optionally save separate context. |
| Reports | Choose a template and dates, review the exact selection and enter Visit Mode. Keep file actions separate. |
| Settings | Find the privacy center, permissions, display, storage, watch pairing and available family controls. |

**First use.** Explain purpose, limitations and adult eligibility. Show where records stay and what requires a separate choice. Start without a SafeKin account. Offer category-specific Health Connect reads in context, then show the first import, available dates, sync delays and gaps. Let people decline or defer and continue with manual entry and saved reports. Ask separately about extended history, background reads and watch pairing. Offer family sharing only in an eligible build under the [release rules](privacy-and-publishing.md#family-sharing-review).

**Usability targets from an unlocked Home screen.** A primary action is a deliberate activation, including the equivalent keyboard or assistive action. Measure the default path. Record authentication, data entry, corrections and custom selections separately and report the full effort as well.

| Task | Target path | Required safeguard |
| --- | --- | --- |
| Show a standard report | Prepare report, review default scope, enter Visit Mode. At most three primary actions. | Show the actual dates, exclusions and gaps. Never preselect personal identifiers or private notes. |
| Start a cuff entry | Add entry, blood pressure. At most two actions to the form. | Enter both values, unit and time, then review and save. |
| Stop one caregiver's access | Open sharing from Home, choose Stop access on the named grant. At most two primary actions to initiate withdrawal. | Show recipient and scope before action. Count any additional confirmation and authentication in the full task. Show pending until the host confirms. |

Do not remove a safety check to meet a target. Record a miss and revise the layout when the route is confusing.

## Watch and dashboard

**Wear OS.** Keep [Mark this moment](wear-os.md#interaction-and-accessibility) central and reachable with one hand. No essential action requires precise gestures or typing. Provide distinct text, spoken state changes and optional haptics. Distinguish local save, waiting, failure, removal and confirmed phone delivery. Allow another intentional mark while offline. Hide sensitive information when inactive.

**Caregiver.** Keep Overview, History, Family, Access and Account reachable by keyboard. Provide a skip link, landmarks and labeled date filters. Show one authorized person and metric, the value's own date, unit, source, reporting zone and [three distinct time labels](dashboard.md#three-time-labels). This view is read-only. Clear it before entering separate owner controls.

Preserve focus and reading position on ordinary refresh. Make current values available on deliberate inspection. Use discreet status announcements for meaningful transitions without automatically reading measurements or names. Avoid announcing every refresh. On a switch, clear the old person before loading another. On denial, expiry or failed revalidation, follow the [protected view rules](dashboard.md#lifetime-of-a-protected-view), clear charts, tables, tooltips and accessible descriptions, discard late results and move focus to a neutral explanation. A hidden view must revalidate before redisplay.

## Charts and equivalent information

Render the same authorized rows for the chart and its [text or table equivalent](https://www.w3.org/WAI/tutorials/images/complex/). Include the metric, units, source, dates, zone, counts and exclusions. Give tables captions and headers. Place exact numbers within keyboard and screen-reader reach. Never invent a health score, apply an unvalidated normal range or infer a cause. Keep reported zero distinct from missing, provisional, inaccessible and conflicting data.

| Measurement | How to present it |
| --- | --- |
| Steps | Daily bars with a zero baseline. Leave gaps visible. Label combined totals and possible phone contributions. Include period medians and coverage when supported. |
| Heart rate | Timestamped points or ranges with context and sample counts. Leave unknown intervals open. |
| Blood pressure | Keep both values together at one time with mmHg, method and source. |
| Sleep | Separate duration bars and stage timelines. Explain overnight attribution, naps and unknown stages. |
| Oxygen | Only after source review, distinguish point observations from overnight summaries. |
| Symptoms and marks | Chronological wearer entries with dates and sources. A mark is neutral. Only explicitly selected journal context belongs in a report. |

Use the [35-day case](health-data.md#synthetic-acceptance-cases). A reader should distinguish 3,800 steps on December 7 from the 3,900 median across six usable recent days. December 4 has no total. Check the same rows with a reported zero, a correction, insufficient coverage and changed sources.

## Visit Mode and documents

Enter Visit Mode only from a confirmed [wearer preview](visit-reports.md). In airplane mode present the selected question, date ranges, supported changes, sources and gaps first. Allow read-only drill-down within the selection. Keep an obvious Exit Visit Mode action and system Back. Restore focus to the preview on exit. Keep editing, navigation outside the selection and file handoff outside this mode. Respect screen locking and invalidate a stale snapshot. No clinician login, new import or permission prompt.

Require tagged PDFs with language, title, meaningful headings, searchable text, [logical reading order](https://www.w3.org/WAI/WCAG22/Techniques/pdf/PDF3), [structured table headers](https://www.w3.org/WAI/WCAG22/Techniques/pdf/PDF6) and numerical chart alternatives. Inspect tags, screen-reader output and grayscale print on both Letter and A4. Use a referenced appendix for overflow. Keep file export unavailable if the renderer cannot meet these requirements. Preview on the phone remains independent.

## Accessible security

- Support passkeys, password managers, autofill and paste including a complete one-time code. Give every input a persistent label, specific correction and accessible error association. Avoid memory tests. Follow [accessible authentication guidance](https://www.w3.org/WAI/WCAG22/Understanding/accessible-authentication-minimum.html).
- Provide spoken and visual instructions, framing feedback, cancel and retry for [in-person QR verification](access-and-operations.md#adding-a-caregiver). Evaluate a camera-free route with people unable to aim a camera. It must independently authenticate both endpoints and bind the same identities, keys, host, scope and approval. No alternative is approved yet. Never let a helper, short code or server assertion substitute for verification.
- Announce impending idle expiry early enough to respond. Where extension is allowed, offer a simple deliberate action with at least 20 seconds to act and repeatable extensions as required by [WCAG timing rules](https://www.w3.org/WAI/WCAG22/Understanding/timing-adjustable.html). Assess each fixed deadline and document any applicable exception. Enforce [absolute limits](access-and-operations.md#session-limits), device checks, revocation and display deadlines. Background refresh cannot extend a session. On expiry clear protected content and offer sign-in.
- Make withdrawal as findable as consent. Distinguish stopping reads, stopping uploads, revoking one person, deleting an account and removing a file. Verify scope before destructive actions. A cancelled dialog changes nothing.

## State and error wording

Describe what happened, what remains available and the next safe action. Explain loading, empty, partial, stale, denied and failed states separately. Keep recovery actions reachable after an announcement. Never expose HTTP codes, stack traces, internal host details or other people's identities in errors.

| State | Example | Next action |
| --- | --- | --- |
| Missing | No readings were received for this day. | Inspect source coverage. |
| Delayed | Your latest available reading is from December 7. | Refresh on the phone. |
| Permission denied | Allow sleep access to import your sleep history. | Offer settings or continue without it. |
| Offline watch | Saved. Waiting for phone. | Retry the original mark when reachable. |
| Offline report | You can still view your saved history. | Open Visit Mode. |
| Pending withdrawal | Pending. Your caregiver may still have access. | Show status and independent owner controls. |
| Unavailable grant | This view is unavailable. | Clear old content and return to account controls. |
| Insufficient coverage | There are too few recorded days to compare these periods. | Show counts and usable totals. |

## Verification and release

| Surface | Automated checks for each affected change | Manual evidence before release |
| --- | --- | --- |
| Android | Compose semantics, accessibility checks and screenshots for all states at compact and expanded widths | [TalkBack and Switch Access](https://developer.android.com/guide/topics/ui/accessibility/testing), large text, permission denial, offline navigation, correction and safe exit |
| Wear OS | Round-screen previews, semantics and delivery state tests | Physical watch, one hand, maximum type, TalkBack, haptics disabled and inactive surfaces |
| Browser | React Testing Library, Playwright, axe-core, focus and protected content cleanup | Keyboard alone, NVDA and VoiceOver on supported browsers, zoom, forced colors, reduced motion, timed sign-in and interrupted refresh |
| Documents | Tag structure, text extraction, correct data and omitted private fields | Reading order, headings, table navigation, screen reader and grayscale printing on both sizes |

With consent, invite an older adult to find the last import, log a cuff reading, mark a moment, open and exit a report, explain a missing day and stop a synthetic grant without coaching. Ask a reader to find the question, dates and exclusions. Record task success, action counts, confusion and remediation without personal records. Use [A33, S22, S23 and S28](../research/evidence.csv) to separate source facts and unverified workflows. Link sanitized evidence to the artifact, platform, settings and build. Rerun after fixes. Keep a blocked essential action or unsafe disclosure out of release.
