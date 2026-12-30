mock_provider "aws" {
  override_during = plan
  mock_resource "aws_apigatewayv2_api" {
    defaults = {
      id            = "example"
      execution_arn = "arn:aws:execute-api:us-east-1:111122223333:example"
    }
  }
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::111122223333:role/example" }
  }
  mock_resource "aws_lambda_function" {
    defaults = {
      arn        = "arn:aws:lambda:us-east-1:111122223333:function:example"
      invoke_arn = "arn:aws:apigateway:us-east-1:lambda:path/2015-03-31/functions/arn:aws:lambda:us-east-1:111122223333:function:example/invocations"
    }
  }
  mock_resource "aws_cloudwatch_log_group" {
    defaults = { arn = "arn:aws:logs:us-east-1:111122223333:log-group:example" }
  }
}

run "disabled_by_default" {
  command = plan
  assert {
    condition     = length(module.lab) == 0 && output.deployment == null
    error_message = "Default configuration must create no lab."
  }
}

run "reject_unapproved_workspace" {
  command = plan
  variables {
    sandbox = { name = "production", operator_role_arn = "arn:aws:iam::111122223333:role/example" }
  }
  expect_failures = [var.sandbox]
}

run "sandbox_controls" {
  command = plan
  module {
    source = "./modules/lab"
  }
  variables {
    environment       = "sandbox"
    operator_role_arn = "arn:aws:iam::111122223333:role/example"
    package           = "../../reporting/build/lambda.zip"
  }

  override_resource {
    target          = aws_s3_bucket.lab["input"]
    override_during = plan
    values          = { arn = "arn:aws:s3:::incoming-example", id = "incoming-example" }
  }
  override_resource {
    target          = aws_s3_bucket.lab["receipts"]
    override_during = plan
    values          = { arn = "arn:aws:s3:::receipts-example", id = "receipts-example" }
  }

  assert {
    condition = length(aws_s3_bucket.lab) == 2 && alltrue([
      for key, bucket in aws_s3_bucket.lab :
      !bucket.force_destroy && aws_s3_bucket_public_access_block.lab[key].block_public_acls &&
      aws_s3_bucket_public_access_block.lab[key].block_public_policy &&
      aws_s3_bucket_public_access_block.lab[key].ignore_public_acls &&
      aws_s3_bucket_public_access_block.lab[key].restrict_public_buckets &&
      aws_s3_bucket_versioning.lab[key].versioning_configuration[0].status == "Enabled" &&
      one(aws_s3_bucket_server_side_encryption_configuration.lab[key].rule).apply_server_side_encryption_by_default[0].sse_algorithm == "AES256" &&
      strcontains(aws_s3_bucket_policy.lab[key].policy, "aws:SecureTransport")
    ])
    error_message = "All buckets must be private, encrypted, versioned and protected against deletion."
  }
  assert {
    condition = (
      strcontains(aws_s3_bucket_policy.lab["receipts"].policy, "s3:if-none-match") &&
      aws_s3_bucket_notification.uploads.bucket == "incoming-example" &&
      one(aws_s3_bucket_notification.uploads.lambda_function).filter_prefix == "incoming/" &&
      aws_lambda_function_event_invoke_config.ingest.maximum_retry_attempts == 2 &&
      aws_lambda_function_event_invoke_config.ingest.maximum_event_age_in_seconds == 3600
    )
    error_message = "Require create-only receipts, input-only triggers and bounded retries."
  }
  assert {
    condition = (
      length(aws_apigatewayv2_route.lab) == 2 &&
      alltrue([for route in aws_apigatewayv2_route.lab : route.authorization_type == "AWS_IAM" && startswith(route.route_key, "GET ")]) &&
      length(jsondecode(aws_iam_role_policy.client["observer"].policy).Statement[0].Resource) == 1 &&
      length(jsondecode(aws_iam_role_policy.client["reviewer"].policy).Statement[0].Resource) == 5 &&
      jsondecode(aws_iam_role_policy.client["uploader"].policy).Statement[0].Action == "s3:PutObject"
    )
    error_message = "Clients must have distinct capabilities and every read must require IAM."
  }
  assert {
    condition = (
      !strcontains(aws_iam_role_policy.runtime["api"].policy, "incoming-example") &&
      !strcontains(aws_iam_role_policy.runtime["api"].policy, "s3:PutObject") &&
      !strcontains(aws_iam_role_policy.runtime["ingest"].policy, "s3:ListBucket") &&
      jsondecode(aws_iam_role_policy.runtime["ingest"].policy).Statement[1].Action == "s3:GetObjectVersion" &&
      alltrue([for group in aws_cloudwatch_log_group.lab : group.retention_in_days == 7]) &&
      alltrue([for fn in aws_lambda_function.lab : fn.runtime == "python3.13" && fn.timeout <= 20])
    )
    error_message = "Separate the two runtime roles and bound logging and execution."
  }
}
