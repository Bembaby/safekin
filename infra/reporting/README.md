# Optional AWS rehearsal

**Design and local checks only. No deployment or cloud end-to-end result.** The [Compose lab](../../reporting/README.md) is the full SQL demo. The AWS variant tests event delivery and read authorization with the same four fixtures. No phone, family host, public file form, database, VPC, NAT gateway or external model is involved.

## Decision 165

**December 29, 2026. Proposed sandbox.** A worker needs durable replay protection even when Lambda stops after committing and before returning. Running PostgreSQL continuously for four immutable examples adds cost and private network setup. Keep relational storage local. In AWS, hold an outcome and approved digest per fixture in a separate private bucket. Only the packaged, digest-checked examples can be reconstructed. This deliberately trades arbitrary queries and new input sources for low idle cost. Revisit if the catalog becomes mutable, a reviewer needs persisted SQL in AWS, or retention changes. Any real records require a separate design and approval.

1. An operator assumes the uploader role. Only four exact `incoming/*.json` keys are permitted. The [notification](modules/lab/storage.tf) covers single-part PUTs. S3 may deliver the [same event more than once](https://docs.aws.amazon.com/AmazonS3/latest/userguide/EventNotifications.html), including after a newer version arrives. The worker reads the event's **version ID**, checks size and approved bytes, and validates the source and dates.
2. The [ingestion Lambda](../../reporting/src/safekin_reporting/aws.py) attempts [conditional creation](https://docs.aws.amazon.com/AmazonS3/latest/userguide/conditional-writes.html) with `If-None-Match: *`. The winner writes a receipt. A 412 is a replay. A 409 or storage failure raises a fixed exception for [asynchronous retries](https://docs.aws.amazon.com/lambda/latest/dg/invocation-async-error-handling.html). Function errors get up to two retries with a one-hour event age limit. Throttling and platform retries follow Lambda's own backoff. Unapproved bytes have no effect. The approved duplicate-day example gets a failed receipt.
3. [API Gateway](https://docs.aws.amazon.com/apigateway/latest/developerguide/http-api-access-control-iam.html) verifies a SigV4 signature and route permission before invoking the read Lambda synchronously. The handler checks the gateway ID, default stage and assumed-role ARN in the trusted request context. It ignores identity headers. Only the SDK client survives between warm requests. The function compares each receipt with the fixture before returning the [same contract](../../contracts/reporting.openapi.json). Missing receipts mean pending. Storage denials fail closed.
4. Two CloudWatch alarms track ingestion errors and gateway 5xx responses in five-minute periods. They have no notification destination. An operator must watch them. Lambda log groups expire entries after seven days. Application events include a fresh request reference and a fixed code. No raw event destination, API access log, payload tracing or log export is configured. Provider-generated signals and retention still need a live review.

[Roles](modules/lab/access.tf) are separate. The ingest function can get specific input versions and create receipts. The API can get the four receipts and list only the receipt bucket, so a [missing key is distinguishable from denied access](https://docs.aws.amazon.com/AmazonS3/latest/API/API_GetObject.html). Each function can write only to its own log group. The observer can list status, the reviewer can also read reports and the uploader can only put inputs. The trusted lab operator can assume all three for testing. Allow no unrelated principals direct Lambda invocation. A principal able to invoke a function directly could fabricate a gateway event.

## Check without AWS access

From the repository root with uv 0.14.0 and Terraform 1.17.3. These steps fetch locked dependencies, build the ZIP, check imports in isolation, validate the pinned provider schema and run [mock plans](https://developer.hashicorp.com/terraform/language/tests/mocking). They need no AWS credentials.

```sh
cd reporting
uv run --locked python package_lambda.py
cd ../infra/reporting
terraform fmt -check -recursive
terraform init -backend=false -lockfile=readonly
terraform validate
terraform test
```

## Cost envelope

Estimate for one day in US East (N. Virginia), checked December 29, 2026, before free tiers. Round up to **$0.03** for the example. No hard budget limit applies. Recheck current rates, account-level logging, network transfer, taxes and other charges before approval.

| Assumed use | Approximate USD |
| --- | ---: |
| [Lambda](https://aws.amazon.com/lambda/pricing/), 1,000 x86 invocations at 256 MiB for 0.5 seconds, $0.00001667 per GB-second and $0.20 per million requests | 0.0023 |
| [HTTP API](https://aws.amazon.com/api-gateway/pricing/), 1,000 small requests at $1 per million | 0.0010 |
| [S3 Standard](https://aws.amazon.com/s3/pricing/), 20 writes, 4,000 reads and under 1 MB retained | 0.0018 |
| [CloudWatch](https://aws.amazon.com/cloudwatch/pricing/), about 10 MB logs and two standard alarms at $0.10 each per month, prorated | 0.0120 |

## Only after explicit cost and deployment approval

Use a dedicated sandbox account, temporary credentials and a reviewed operator role. Keep Terraform's local state in an access-controlled encrypted directory **outside any synced checkout**. For example, copy the reviewed source tree and built ZIP to a private, unsynced work directory preserving relative paths. A shared deployment needs a separate locked and encrypted remote backend. Keep state, backups, plans and variable files private. [State](https://developer.hashicorp.com/terraform/language/state/sensitive-data) maps Terraform resources to real IDs and can include sensitive values even when output is hidden.

1. Select a clean `sandbox` or `rehearsal` workspace with `terraform workspace new sandbox` on the first run. Keep separate accounts and state for each. Create a private variable file outside the tree with `sandbox = { name = "sandbox", operator_role_arn = "<approved IAM role ARN>" }`. The provider restricts the account to the ARN's account. Use `aws sts get-caller-identity` to verify it privately. The role and environment are required together. The empty configuration creates nothing in a fresh workspace. Applying it over an existing workspace would propose removals.
2. Run `terraform plan -var-file=/private/lab.tfvars -out=/private/lab.tfplan`. Inspect the proposed differences with `terraform show /private/lab.tfplan`, including trust, region, public access, actions and resource names. Stop on an unexpected change. Only apply the reviewed plan with explicit authorization using `terraform apply /private/lab.tfplan`. No CI job can apply it.
3. `terraform output -json deployment` identifies the endpoint, input and receipt buckets, assumed roles, alarm names and log groups. Check that both buckets enforce TLS, encryption, owner-only control and public access blocks. Wait for versioning to propagate before uploading. Under the uploader role, PUT only the four exact [packaged files](../../reporting/src/safekin_reporting/fixtures) with `aws s3api put-object --bucket "$INPUT_BUCKET" --key incoming/week.json --body week.json` from their directory, changing both names together. Never substitute local exports. IAM restricts keys, not file contents. An operator can put unintended bytes into S3 before Lambda can reject them.
4. With a SigV4-capable client scoped to `execute-api` in `us-east-1`, exercise both GETs as reviewer. Repeat a PUT and verify a single receipt and unchanged report. Check observer denial on reports, uploader denial on GET, unsigned denial, cross-account denial and denied writes by the API. Check alarms and log fields before claiming live evidence. There is no web client hosted by this stack.
5. If a file remains pending, check `REJECTED`, `INGEST_FAILED`, Lambda errors, throttles and event age. For a 503, match the request ID to `UNAVAILABLE` and check receipt permissions or digest drift. Fix the cause and resend the approved file. Inspect both buckets for unknown objects and stop the trial if any appear. There is no automated dead-letter store. Inputs expire after one day, receipts after seven, and old versions after one more day. Replay protection lasts while the receipt exists.

## Teardown

Stop test traffic, wait for in-flight work and confirm the account, workspace, tags and two output bucket names. Use S3's **Empty** action on those two sandbox buckets, including noncurrent versions and delete markers. Check for pending deliveries and newly created receipts. Terraform refuses to destroy a nonempty bucket. Review `terraform plan -destroy -var-file=/private/lab.tfvars -out=/private/remove.tfplan`, then apply only the approved removal plan. Confirm `terraform state list` is empty and verify the named buckets, functions, HTTP API, roles, alarms and log groups are gone. Check billing after its reporting delay. Retire credentials and remove private plan copies. Recreate only from reviewed code and fixtures.
