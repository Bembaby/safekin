# SafeKin

Open source health and safety tracking for aging parents.

SafeKin is a caregiver dashboard for one person you care about. It pulls together everything a modern smartwatch and connected health device already measures, puts it in one place, shows the trend over weeks and months instead of just today, and tells you when something actually needs your attention.

## Why this exists

My dad is almost 70 and his health is declining. The data already exists. His watch counts his steps, tracks his heart rate, and knows if he falls. His blood pressure cuff stores readings. His phone knows where he is. None of it talks to each other, none of it tells me the story over time, and none of it reaches me when it matters.

Most of the products that solve this are subscription services that own your parent's most sensitive data, lock the useful features behind a monthly fee, and shut down when the company gets acquired. Health data about your family should not work that way. SafeKin is built to be self-hosted, portable, and free.

## What it will track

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
- Walking speed, step length, and double support time (early indicators of decline)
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

## Where the data comes from

Nothing here reinvents the sensor. SafeKin integrates with what your parent already wears and owns.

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

**Privacy first.** Self-hostable from day one. Your parent's health data lives on hardware you control. No analytics, no ad tech, no third party data sharing, ever.

**The parent consents.** This is not surveillance software. The person being tracked gets to see exactly what is shared and with whom, and gets to turn any of it off. Building this any other way is not acceptable.

**Signal, not noise.** An alert that fires constantly gets ignored, and the one time it matters, it will be ignored too. Alerts are tuned to a personal baseline, not to a population average.

**Trends over snapshots.** A single resting heart rate reading means almost nothing. A resting heart rate that has climbed nine beats over three weeks means something. The whole point is the second thing.

**Low friction for the older adult.** If it requires your dad to open an app every day, it will fail. Data collection should be passive. Anything he has to do himself should be one tap or one text message.

**No lock-in.** Export everything, any time, in an open format.

## Status

Pre-alpha. This repository is a README and nothing else. There is no code yet, no releases, and no install path. Star or watch the repo if you want to follow along.

## Roadmap

**Phase 0: Foundation**
- Data model for a single tracked person
- Self-hosted backend and local storage
- Apple HealthKit and Health Connect ingestion

**Phase 1: Dashboard**
- Caregiver web dashboard
- Trend views across days, weeks, and months
- Manual entry for vitals and medications

**Phase 2: Alerts**
- Personal baselines and deviation detection
- Fall, SOS, and missed check-in alerts
- Push, SMS, and email delivery
- Escalation chains for multiple caregivers

**Phase 3: Coverage**
- Fitbit, Garmin, Withings, and Oura integrations
- Location, geofencing, and wandering detection
- Medication adherence
- Shared access for siblings and other caregivers
- Exportable summary for doctor visits

## Contributing

Contributions are welcome once there is code to contribute to. In the meantime, the most useful thing you can offer is experience. If you are caring for an aging parent, open an issue and tell me what you actually need, what you tried, and where it failed you. If you have built against HealthKit, Health Connect, Fitbit, or Garmin APIs, opinions on approach are welcome now, before any of it is locked in.

If you work in geriatrics, home care, or nursing, input on which metrics genuinely predict decline (and which are just noise on a marketing page) would shape this more than any code.

## License

MIT.

## Disclaimer

SafeKin is not a medical device. It does not diagnose, treat, or prevent anything, and it is not a substitute for professional medical care or a monitored emergency response service. Do not rely on it for emergencies. If something is wrong, call your local emergency number.
