resource "aws_iam_role" "runtime" {
  for_each = local.functions
  name     = "${local.name}-${each.key}"
  tags     = local.tags
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Service = "lambda.amazonaws.com" }
      Action    = "sts:AssumeRole"
    }]
  })
}

resource "aws_iam_role_policy" "runtime" {
  for_each = local.functions
  role     = aws_iam_role.runtime[each.key].id
  name     = "runtime"
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = concat([{
      Effect   = "Allow"
      Action   = ["logs:CreateLogStream", "logs:PutLogEvents"]
      Resource = "${aws_cloudwatch_log_group.lab[each.key].arn}:log-stream:*"
      }], each.key == "ingest" ? [
      { Effect = "Allow", Action = "s3:GetObjectVersion", Resource = local.input_keys },
      { Effect = "Allow", Action = "s3:PutObject", Resource = local.receipts }
      ] : [
      { Effect = "Allow", Action = "s3:GetObject", Resource = local.receipts },
      # S3 returns 403 for a missing key without ListBucket. Only this receipt bucket is visible.
      { Effect = "Allow", Action = "s3:ListBucket", Resource = [aws_s3_bucket.lab["receipts"].arn] }
    ])
  })
}

resource "aws_iam_role" "client" {
  for_each = toset(["observer", "reviewer", "uploader"])
  name     = "${local.name}-${each.key}"
  tags     = local.tags
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { AWS = var.operator_role_arn }
      Action    = "sts:AssumeRole"
    }]
  })
}

resource "aws_iam_role_policy" "client" {
  for_each = aws_iam_role.client
  name     = "lab-access"
  role     = each.value.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect = "Allow"
      Action = each.key == "uploader" ? "s3:PutObject" : "execute-api:Invoke"
      Resource = each.key == "uploader" ? local.input_keys : concat(
        ["${aws_apigatewayv2_api.lab.execution_arn}/$default/GET/v1/exports"],
        each.key == "reviewer" ? [
          for id in local.ids : "${aws_apigatewayv2_api.lab.execution_arn}/$default/GET/v1/exports/${id}/report"
        ] : []
      )
    }]
  })
}
