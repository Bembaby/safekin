terraform {
  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "= 6.75.0"
    }
  }
}

variable "environment" { type = string }
variable "operator_role_arn" { type = string }
variable "package" { type = string }

locals {
  name       = "safekin-visit-${var.environment}"
  account    = split(":", var.operator_role_arn)[4]
  ids        = ["week", "zero", "empty", "invalid"]
  functions  = { api = "on_request", ingest = "on_upload" }
  tags       = { Project = "SafeKin", Environment = var.environment, Data = "FictionalOnly" }
  input_keys = [for id in local.ids : "${aws_s3_bucket.lab["input"].arn}/incoming/${id}.json"]
  receipts   = [for id in local.ids : "${aws_s3_bucket.lab["receipts"].arn}/receipts/${id}.json"]
}

output "details" {
  value = {
    endpoint       = aws_apigatewayv2_api.lab.api_endpoint
    input_bucket   = aws_s3_bucket.lab["input"].id
    receipt_bucket = aws_s3_bucket.lab["receipts"].id
    client_roles   = { for name, role in aws_iam_role.client : name => role.arn }
    log_groups     = { for name, group in aws_cloudwatch_log_group.lab : name => group.name }
    alarms         = [aws_cloudwatch_metric_alarm.ingest.alarm_name, aws_cloudwatch_metric_alarm.api.alarm_name]
  }
}
