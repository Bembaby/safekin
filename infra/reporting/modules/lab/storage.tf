resource "aws_s3_bucket" "lab" {
  for_each      = toset(["input", "receipts"])
  bucket_prefix = "${local.name}-${each.key}-"
  force_destroy = false
  tags          = local.tags
}

resource "aws_s3_bucket_ownership_controls" "lab" {
  for_each = aws_s3_bucket.lab
  bucket   = each.value.id
  rule {
    object_ownership = "BucketOwnerEnforced"
  }
}

resource "aws_s3_bucket_public_access_block" "lab" {
  for_each                = aws_s3_bucket.lab
  bucket                  = each.value.id
  block_public_acls       = true
  ignore_public_acls      = true
  block_public_policy     = true
  restrict_public_buckets = true
}

resource "aws_s3_bucket_server_side_encryption_configuration" "lab" {
  for_each = aws_s3_bucket.lab
  bucket   = each.value.id
  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}

resource "aws_s3_bucket_versioning" "lab" {
  for_each = aws_s3_bucket.lab
  bucket   = each.value.id
  versioning_configuration {
    status = "Enabled"
  }
}

resource "aws_s3_bucket_lifecycle_configuration" "lab" {
  for_each = aws_s3_bucket_versioning.lab
  bucket   = each.value.bucket
  rule {
    id     = "expire-fixtures"
    status = "Enabled"
    filter {}
    expiration {
      days = each.key == "input" ? 1 : 7
    }
    noncurrent_version_expiration {
      noncurrent_days = 1
    }
    abort_incomplete_multipart_upload {
      days_after_initiation = 1
    }
  }
}

resource "aws_s3_bucket_policy" "lab" {
  for_each = aws_s3_bucket.lab
  bucket   = each.value.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = concat([{
      Sid       = "DenyInsecureTransport"
      Effect    = "Deny"
      Principal = "*"
      Action    = "s3:*"
      Resource  = [each.value.arn, "${each.value.arn}/*"]
      Condition = { Bool = { "aws:SecureTransport" = "false" } }
      }], each.key == "receipts" ? [{
      Sid       = "RequireConditionalCreation"
      Effect    = "Deny"
      Principal = "*"
      Action    = "s3:PutObject"
      Resource  = "${each.value.arn}/receipts/*"
      Condition = { Null = { "s3:if-none-match" = "true" } }
    }] : [])
  })
  depends_on = [aws_s3_bucket_public_access_block.lab]
}

resource "aws_lambda_permission" "upload" {
  statement_id   = "InputBucketOnly"
  action         = "lambda:InvokeFunction"
  function_name  = aws_lambda_function.lab["ingest"].function_name
  principal      = "s3.amazonaws.com"
  source_arn     = aws_s3_bucket.lab["input"].arn
  source_account = local.account
}

resource "aws_s3_bucket_notification" "uploads" {
  bucket = aws_s3_bucket.lab["input"].id
  lambda_function {
    lambda_function_arn = aws_lambda_function.lab["ingest"].arn
    events              = ["s3:ObjectCreated:Put"]
    filter_prefix       = "incoming/"
    filter_suffix       = ".json"
  }
  depends_on = [
    aws_lambda_permission.upload,
    aws_s3_bucket_versioning.lab,
    aws_s3_bucket_server_side_encryption_configuration.lab,
    aws_s3_bucket_policy.lab,
    aws_lambda_function_event_invoke_config.ingest
  ]
}
