# GitHub Actions hardening review

| Severity | Findings |
| --- | ---: |
| Critical | 0 |
| High | 0 |
| Medium | 0 |
| Low | 0 |
| Informational | 0 |

The static review of [verify.yml](../../.github/workflows/verify.yml) found no open findings in the five areas below. This is a local workflow draft. It has passed actionlint and a Bash syntax check. GitHub-hosted jobs, fork permissions at runtime and the final result on a proposed merge still need a real GitHub run.

| Area | Control checked |
| --- | --- |
| Events | The proposed merge runs on `pull_request`. Pushes to `main` run the full suite too. There is no privileged PR event, downstream workflow or deployment. |
| Injection | No title, body, ref, label, changed file or other contributor text enters a shell expression. The final job reads four fixed job outcomes through environment variables. |
| Privileges | The workflow starts with no permissions. Source, mobile, family and reporting jobs request only read access to contents. The result job needs no checkout or token permissions. Checkout persistence is off. |
| Versions | The four GitHub-owned actions use full commit IDs and release comments. SHA-256 checks cover gitleaks, actionlint, uv and Terraform before extraction. Gradle checks the distribution hash. The reporting job requires locked Python dependencies, image digests and a read-only provider lock. |
| Secrets and isolation | No repository secrets, write token, environment, OIDC token, saved build cache or artifact upload. Each job uses a disposable GitHub-hosted runner. All runtime identities and records are synthetic. |

## Operating limits

A pull request can change its own code and tests. Review changes to the workflow, scripts, wrapper pins, dependency locks and test minimums in the diff. A successful check cannot authorize a merge. Never reuse test runner outputs, credentials or build caches to deploy.

The source job exercises the local verification record with synthetic fixtures, rejects co-author trailers and AI tool credit in the commit messages of the proposed merge, checks the proposed dependency changes on pull requests and runs a redacted history and source scan. The Windows job checks the locked npm dependency tree. These controls depend on the registries and the manifests GitHub recognizes. They cannot rule out vulnerabilities or secret exposure. Review the [GitHub secure use guidance](https://docs.github.com/en/actions/reference/security/secure-use) and [dependency review limits](https://github.com/actions/dependency-review-action/tree/v5.0.1) when changing the jobs.

The runner image, current JDK 25 and Node 24 patches, Android SDK packages and installed browser can change. Confirm that the hosted runners have the required SDK licenses and virtualization support. Reproduce failures on a clean checkout before promoting the result to a required rule. The [Android test script](../../infra/ci/android-tests.sh) uses KVM only on the hosted Linux runner. It does not grant a device permission or change an SDK license. On December 21, 2026 the hosted phone suites passed 66 tests, then the watch emulator exited because the runner had lost access to KVM. A one-time grant did not last past the first emulator. The script now installs a udev rule for the runner account on that disposable machine. If an emulator does not boot, the job stops and prints its log.

The reporting job tests an empty PostgreSQL database before running the browser against a second disposable database. A pipe carries local access codes to the browser. CI checks the shape of application logs without printing them. Terraform uses a mocked provider with no cloud credentials. This checks configuration and leaves AWS behavior unverified.

All four jobs are required by **SafeKin checks**. A failure, cancellation, missing result or skipped job cannot yield a successful combined result. No live repository rule was changed by this review.
