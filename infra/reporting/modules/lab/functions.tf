resource "aws_cloudwatch_log_group" "lab" {
  for_each          = local.functions
  name              = "/aws/lambda/${local.name}-${each.key}"
  retention_in_days = 7
  tags              = local.tags
}

resource "aws_lambda_function" "lab" {
  for_each         = local.functions
  function_name    = "${local.name}-${each.key}"
  role             = aws_iam_role.runtime[each.key].arn
  runtime          = "python3.13"
  architectures    = ["x86_64"]
  filename         = var.package
  source_code_hash = filebase64sha256(var.package)
  handler          = "safekin_reporting.aws.${each.value}"
  memory_size      = 256
  timeout          = 20
  tags             = local.tags
  environment {
    variables = merge(
      { RECEIPT_BUCKET = aws_s3_bucket.lab["receipts"].id },
      each.key == "ingest" ? tomap({ INPUT_BUCKET = aws_s3_bucket.lab["input"].id }) : tomap({
        API_ID                                    = aws_apigatewayv2_api.lab.id
        REVIEWER_ARN_PREFIX                       = "arn:aws:sts::${local.account}:assumed-role/${aws_iam_role.client["reviewer"].name}"
        OBSERVER_ARN_PREFIX                       = "arn:aws:sts::${local.account}:assumed-role/${aws_iam_role.client["observer"].name}"
      })
    )
  }
  depends_on = [aws_iam_role_policy.runtime]
}

resource "aws_lambda_function_event_invoke_config" "ingest" {
  function_name                = aws_lambda_function.lab["ingest"].function_name
  maximum_event_age_in_seconds = 3600
  maximum_retry_attempts       = 2
}

resource "aws_cloudwatch_metric_alarm" "ingest" {
  alarm_name          = "${local.name}-processing-errors"
  alarm_description   = "Check the ingest log for INGEST_FAILED and compare the file catalog."
  namespace           = "AWS/Lambda"
  metric_name         = "Errors"
  dimensions          = { FunctionName = aws_lambda_function.lab["ingest"].function_name }
  statistic           = "Sum"
  comparison_operator = "GreaterThanOrEqualToThreshold"
  threshold           = 1
  period              = 300
  evaluation_periods  = 1
  treat_missing_data  = "notBreaching"
  tags                = local.tags
}

resource "aws_cloudwatch_metric_alarm" "api" {
  alarm_name          = "${local.name}-api-errors"
  alarm_description   = "Check API outcomes and receipt permissions for this sandbox."
  namespace           = "AWS/ApiGateway"
  metric_name         = "5xx"
  dimensions          = { ApiId = aws_apigatewayv2_api.lab.id }
  statistic           = "Sum"
  comparison_operator = "GreaterThanOrEqualToThreshold"
  threshold           = 1
  period              = 300
  evaluation_periods  = 1
  treat_missing_data  = "notBreaching"
  tags                = local.tags
}
