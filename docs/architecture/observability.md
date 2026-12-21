# Observability and incident response

[Decisions 78 to 89](README.md#architecture-decisions) · [Operations tab](system-map.html) · [Deployment](deployment.md) · [Security verification](security-verification.md#operations-exercises) · [Release evidence](testing.md#evidence-and-defects)

**Approved design, December 14, 2026.** The thresholds below are starting points for a hosted synthetic trial. They describe intended behavior and internal response targets. No hosted monitoring system, responder coverage or provider logging configuration has been verified.

The operator needs to know whether families can use the service and stop sharing. A successful probe cannot establish that a watch is connected, that an import is current or that someone is well. Operational alerts go to maintainers. The caregiver sees only the [approved view and its three time labels](dashboard.md#three-time-labels).

## Local trial evidence

Decision 137 applies to the [signed-in trial](family-trial.md). The local system exercises a small part of the hosted design.

- [RequestSignals](../../backend/host/src/main/java/dev/safekin/service/RequestSignals.java) creates a random request reference inside the two family security chains. It ignores client correlation headers. A [Micrometer timer](https://docs.micrometer.io/micrometer/reference/concepts/timers.html) records initial dispatch up to completion or asynchronous handoff. Its labels come from a fixed operation list and a bounded outcome. Requests rejected before MVC use `ingress`. Unknown templates use `other`. No stream lifetime or record count is implied.
- Service errors produce one JSON event per dispatch when capacity permits. Its only fields are UTC time, level, local environment, operation, random request ID, numeric status, duration in milliseconds and a fixed code. The [Logback configuration](../../backend/host/src/main/resources/logback-spring.xml) sends this event separately from framework warnings. The launcher replaces the local error file on the next start. Treat the whole run directory as private. Release log retention and redaction in framework, issuer, proxy and hosting logs remain unverified.
- The [browser](../../web/src/core/api/client.ts) can display the same UUID for a matching 500 or 503 problem. It retains no server description. Retry, dismissal or leaving the session removes the displayed reference. A reference cannot authorize a request or confirm a withdrawal.
- A single daemon worker accepts up to 64 waiting events. Saturation, a throwing sink or a failed timer increments `safekin.telemetry.dropped` without changing the HTTP outcome. A successful queue submission cannot prove delivery. The [database withdrawal test](../../backend/trial/src/integrationTest/java/dev/safekin/client/FamilyFlowTest.java) instead requires a failed audit write to roll back access changes and return 503. The [result reader](../../tools/verify_results.py) checks the serialized failure events. [Filter tests](../../backend/host/src/test/java/dev/safekin/service/RequestSignalsTest.java) exercise injected markers and backpressure.
- [Check-SafeKin](../../infra/local/Check-Lab.ps1) inspects the [Actuator metrics](https://docs.spring.io/spring-boot/reference/actuator/metrics.html) on the verified loopback management port. It checks the denied request count, the dropped counter, selected identifier patterns and refusal on the family application port. Any local user able to reach the management port can read aggregate metrics. This setup requires a trusted development computer. It has no remote collector or alert delivery.

## Client diagnostics

- **Phone and watch.** Keep a bounded, clearable history of sanitized error codes locally. Show permission, import, pending work and local database status to the wearer. Keep the watch limited to its own delivery state. Local-only use sends zero requests to SafeKin, including after a crash, restart or failed export. Document [vendor transfers](android.md#watch-companion) separately.
- **Support.** Offer a wearer-initiated preview of a minimal diagnostic export containing approved error codes and software versions. Require explicit confirmation for each handoff. Exclude records, exact import dates, identifiers, report files, credentials and raw device logs. Reuse the [private file handoff controls](visit-reports.md#file-handoff-and-privacy). Keep diagnostics separate from visit exports and hosted sync.
- **Browser.** Display a generic error and an opaque request ID when available. Keep diagnostic state in memory. Do not persist or send decrypted content, screenshots, page state or worker payloads. Exclude third-party analytics, session replay and automatic crash uploads from the initial clients.

## Signals and access

| Channel | Purpose and permitted data | Access and lifetime |
| --- | --- | --- |
| Application logs | Diagnose a request using the field list below. | Maintainer, 7 days. |
| Operational metrics | Aggregate counts, durations, saturation and service status. | Private Prometheus and Grafana, 30 days. |
| Security audit | Opaque actor and wearer references, action, decision, time and applicable policy revision. | Restricted security role, 90 days. Keep [audit events](database.md) out of general dashboards. |
| Withdrawal and recovery record | Reconcile withdrawals, erasures, disabled scopes and tighter retention after an interruption or restore. | Independently protected and current across restores. Define and verify the minimum reconciliation lifetime against recoverable backups and delayed work before enrollment. |
| Incident evidence | Minimal timeline, decisions, affected scope and evidence needed for investigation. | Named responders, case-specific access and expiry. Record purpose, review date, any required hold and final deletion. |

Separate permissions by environment and task, even when the same maintainer fills several roles. Require strong administrator authentication, limit who can change alert routes or retention, and review privileged access. Monitoring credentials cannot authorize a family read, edit a grant or reopen sharing. Preserve the separate [receipt, cleanup and backup schedules](access-and-operations.md#operating-the-optional-host).

**Failure behavior matters.** A broken log sink or Grafana outage should raise an operational fault without blocking ordinary service. Bound buffers and count dropped events. A required audit write participates in the protected transaction. If it fails, roll back and return no success acknowledgement. Audit records and telemetry cannot substitute for current access policy or the independent recovery record.

### Structured logging

Use SLF4J and Logback with one reviewed JSON field list. Allow UTC event time, severity, environment, release version, module, operation, server-generated random request ID, HTTP status, duration and a bounded error code. Use the operation name or a fixed route template. Replace untrusted correlation values at ingress. A synthetic event might look like this.

```json
{"time":"2026-12-14T15:00:00Z","level":"ERROR","environment":"staging","version":"demo-1","module":"sharing","operation":"revokeGrant","requestId":"e11b33cf-7b57-4b3a-94f6-3527c9ed1242","status":503,"durationMs":42,"errorCode":"AUDIT_UNAVAILABLE"}
```

Never copy names, account, device, grant or record IDs, addresses, observation dates, measurements, report contents, ciphertext, tokens, cookies, proofs, keys, raw paths, query strings, headers or bodies to operational logs. Exclude request IDs from metric labels and notifications. Avoid raw exception messages, stack traces, SQL parameters and unreviewed logging context in production. [Spring Boot structured logging](https://docs.spring.io/spring-boot/reference/features/logging.html) can include diagnostic context and full exception output. Test the final serialized event, including failures before a controller runs. Follow [OWASP logging guidance](https://cheatsheetseries.owasp.org/cheatsheets/Logging_Cheat_Sheet.html) for untrusted input, access and failure tests.

Defer Loki and distributed tracing. Revisit OpenTelemetry only after documenting a diagnostic gap, fields, sampling, destinations, isolation and deletion. Check provider-generated traces even when the application exports none.

### Provider verification

[Railway HTTP records](https://docs.railway.com/observability/railql/data-sources) can include paths, source IPs and user agents. [Vercel runtime logs](https://vercel.com/docs/logs/runtime) document actual paths and search parameters. These are provider capabilities. Establish what the selected plan and routes actually retain, including metadata captured before Spring receives a request.

Exercise both [public client paths](deployment.md#network-and-credentials) with synthetic markers. Include dynamic grant and record paths, date filters, OIDC callbacks, redirects, errors, rejected requests and event streams. Inspect the edge, Nginx, Keycloak, Spring, database diagnostics, log drains, traces and notification destinations. Record fields, readers, locations, actual deletion windows and accessible copies. Verify expiry independently from dashboard visibility.

**Block real enrollment** if disallowed fields persist, retention cannot be verified or the [provider review](deployment.md#production-review) remains open. Remove sensitive fields before capture or change the route or provider and retest. A change to an API route also needs a contract and map review. Application redaction cannot remove an upstream copy.

## Monitoring architecture

Keep Spring Boot Actuator on private infrastructure. Explicitly authorize only required read-only probes and Prometheus scraping in Spring Security. Deny unmatched paths. Keep configuration, environment, log controls, heap dumps, thread dumps and shutdown off the exposed surfaces. Never publish Actuator, Prometheus, Grafana or Alertmanager through the public gateway.

| Check | Decision |
| --- | --- |
| Liveness | Check the process independently of PostgreSQL, Keycloak and monitoring. Avoid restart loops during dependency outages. |
| Readiness | Use bounded checks for the ability to safely serve the intended traffic. Verify the main application listener separately if management uses another port. Keep withdrawal handling available where still safe. |
| External availability | From outside the hosting environment check the intended web, API and sign-in paths every minute. Use harmless requests with expected responses. Verify an unauthenticated API denial separately from a static page. Never send family credentials or expose management details. |

[Spring Boot probe guidance](https://docs.spring.io/spring-boot/reference/actuator/endpoints.html) describes the risk of an independent management port succeeding while the application cannot handle traffic. [Railway's deployment check](https://docs.railway.com/deployments/healthchecks) covers startup. Exercise authenticated workflows separately with isolated synthetic staging identities.

### Five private dashboards

Instrument Spring with Micrometer. Prometheus scrapes approved aggregate metrics and evaluates alert rules. Grafana reads metrics with restricted credentials. Use bounded dimensions such as environment, service, operation and outcome class. Check default instrumentation too. Never group by wearer, device, health metric, URL, request ID or free text. Keep self-hosted telemetry within the selected installation.

| Dashboard | Signals and first action |
| --- | --- |
| Service | Availability, throughput, latency percentiles and errors. Compare public checks with readiness and the last rollout. |
| JVM | CPU, memory, garbage collection and threads. Check sustained pressure and pause a regressing release. |
| PostgreSQL | Pool saturation, connection count, query latency, storage growth and lock waits. Preserve capacity for withdrawal and deletion. |
| Synchronization | Delivery failures, stale revisions, retries, server backlog, active streams, reconnects and polling fallback. Check the gateway, client compatibility and backpressure. |
| Security and privacy | Authentication failures, denials, throttling, withdrawal failure and delay, oldest pending purge, backup age and last restore exercise. Investigate authority failures immediately. |

Use only signals observable on the host or through synthetic tests. The service cannot see an offline phone's queue or the reason for a gap in someone's history.

## Availability and alerting

Start with a **99.5% monthly availability objective** for the hosted trial. For each public path, divide successful scheduled one-minute checks by all scheduled checks in the UTC calendar month. Track each path separately on the private dashboard. Report missing observations as unknown and give them no success credit. Investigate missing probes independently before declaring a service outage. Count maintenance and safety suspensions as unavailable for affected operations. Never reopen access to improve a percentage.

Use [Alertmanager](https://prometheus.io/docs/alerting/latest/alertmanager/) to group and deduplicate alerts by environment, service and condition. Send the severity, time, approved condition and private runbook reference. Exclude request details and family information. Route the independent monitor through a fallback that still works during a hosting or Alertmanager outage. Test receipt and acknowledgement end to end. Alert on loss of the monitoring heartbeat and review expired or overbroad silences.

| Trial signal | Initial response |
| --- | --- |
| Credible cross-family disclosure, suspected key compromise or confirmed inability to process withdrawals reliably | SEV-1. Notify immediately and contain the affected sharing path. A single credible exposure is sufficient. |
| Three consecutive failed one-minute public API checks | SEV-2. Compare the external route, application listener and dependencies. Pause rollout. |
| Server errors above 5% for five minutes with sufficient traffic | SEV-2. Compare affected operations and releases. Set the minimum request count from staging before enabling percentage alerts. Use synthetic checks at low volume. |
| Scheduled backup failure or purge backlog approaching the 24-hour live cleanup limit | SEV-2. Verify the latest usable backup or retry cleanup. Expired records remain inaccessible. Set the warning lead time from measured repair duration. |
| Database pool above 80% utilization for ten minutes or sustained memory pressure with elevated garbage collection | Warn and investigate capacity. Escalate on user impact or threatened withdrawal capacity. Calibrate memory thresholds under representative load. |

Name the primary responder, fallback contact, delivery channels and coverage periods in a private roster. Verify handoff when the owner is unavailable before public enrollment. The following are internal targets, subject to demonstrated staffing. Publish only support commitments the operator can meet.

| Severity | Typical impact | Target |
| --- | --- | --- |
| SEV-1 Critical | Possible disclosure, compromised viewer delivery, unreliable access isolation or withdrawal | Immediate notification and containment. Escalate through the independent fallback if unacknowledged. |
| SEV-2 High | Unavailable service, failed backup or substantial delivery interruption | Acknowledge within one hour. |
| SEV-3 Medium | Recoverable degradation with access controls operating correctly | Investigate within one business day. |
| SEV-4 Low | Minor operational issue | Schedule maintenance. |

## Emergency suspension

Give an authorized responder a private, independently authenticated way to suspend online sharing even when the application or its normal sign-in path is impaired. Keep that authority separate from monitoring, deployment and permission to resume. Require the gateway and application to enforce the pause. Test restart, rollback and loss of the control path. If the current state cannot be established, keep protected operations closed.

1. **Stop delivery.** Deny uploads, protected reads, freshness checks, new grants, expanded permissions, pairing approvals and wrapped-key delivery. End active streams and block reconnects. Fence in-flight and queued operations before release. If the web bundle is suspect, stop serving it through a trusted control independent of the affected deployment.
2. **Protect wearer control.** Reserve a narrow authenticated path for revocation, scope reduction and deletion while identity and storage remain trustworthy. Preserve verified requests independently of the service backup. If verification or durable recording fails, retain the local pending request. Never bypass proof or the audit requirement. Show **“Pending. Your caregiver may still have access.”** Confirm only after the [required state change](api.md#http-responses) is durable.
3. **Preserve local use.** Keep the offline report available. A cooperating browser clears protected content on known denial or suspension and observes the existing [display deadline](api.md#display-deadline) during transport loss. Previously delivered copies cannot be recalled.

## Incident procedures

For suspected disclosure, start the [US notification assessment](privacy-and-publishing.md#us-regulatory-review) immediately. Include unintended recipients and exposed metadata. Record discovery, affected jurisdictions, the earliest deadline and the responsible decision maker in the restricted incident record.

Keep operational runbooks private. Use the [NIST incident response guidance](https://csrc.nist.gov/pubs/sp/800/61/r3/final) to review preparation, detection, response and recovery. The public design describes responsibilities and evidence. Keep contacts, credentials, emergency access instructions and investigation material outside the repository.

| Situation | Immediate action | Evidence needed to resume |
| --- | --- | --- |
| Required audit write fails | Roll back and keep the withdrawal pending. Investigate immediately. Suspend sharing if withdrawal cannot be processed reliably. | Reconcile outstanding requests and prove the next read and delayed key delivery fail for the revoked grant. Test unrelated grants. |
| Exposure through a provider or client | Block the affected route or release. Restrict access to evidence, establish affected fields, copies, readers and retention. Treat possible real disclosure as critical. | Remove exposure before capture, verify the trusted client and repeat the provider and isolation tests. |
| API, database or monitor outage | Separate a failed probe from a service outage. Pause rollout, verify independent alert delivery and preserve withdrawal capacity. | Recheck public and private paths, safe handling of queued work, alert delivery and the previous compatible client. |
| Compromised key or restored service | Suspend the affected scope, invalidate compromised authority and follow [key recovery](access-and-operations.md#lost-devices-and-recovery) or the [quarantined restore procedure](deployment.md#backup-and-recovery). | Reconcile current controls, reject old sessions and deliveries, verify affected key replacement and require fresh pairing where necessary. |

For every incident record the detection time, severity, responder, decisions and affected interval. Contain the risk, preserve minimal evidence with an access history, identify affected people and data, and promptly assess notification duties and deadlines. Record who made that assessment. Communicate service impact through approved channels without naming families or including health data. Rotate exposed credentials, fix the cause and retest.

**Reopen deliberately.** Reconcile withdrawals, deletion and retention changes before queued uploads or key releases. Keep sharing closed if the recovery record is missing or untrusted. Verify current permissions, denial paths, browser cleanup, monitoring and release integrity. Require documented owner authorization to resume. Monitor the restart and close the incident with corrective actions, assigned owners and regression cases.

## Rehearsal and release

Run synthetic incident exercises quarterly alongside the [recovery drill](security-verification.md#deployment-and-recovery). Test a missing responder, a failed notification route and loss of the main hosting environment. Record detection, acknowledgement, containment and recovery times separately. Compare recovery with the existing 24-hour recovery point and four-hour recovery time objectives.

Require the [operations exercises](security-verification.md#operations-exercises) and sanitized evidence for affected releases. Repeat them after changes to providers, routes, logging fields, roles, alert delivery or emergency controls. Record gaps and retest fixes. Keep real enrollment disabled until privacy, escalation and safe recovery are demonstrated. Local Android release retains its [independent checks](testing.md#release-decisions).
