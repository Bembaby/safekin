resource "aws_apigatewayv2_api" "lab" {
  name          = local.name
  protocol_type = "HTTP"
  tags          = local.tags
}

resource "aws_apigatewayv2_integration" "lab" {
  api_id                 = aws_apigatewayv2_api.lab.id
  integration_type       = "AWS_PROXY"
  integration_uri        = aws_lambda_function.lab["api"].invoke_arn
  integration_method     = "POST"
  payload_format_version = "2.0"
  timeout_milliseconds   = 22000
}

resource "aws_apigatewayv2_route" "lab" {
  for_each           = toset(["GET /v1/exports", "GET /v1/exports/{id}/report"])
  api_id             = aws_apigatewayv2_api.lab.id
  route_key          = each.key
  authorization_type = "AWS_IAM"
  target             = "integrations/${aws_apigatewayv2_integration.lab.id}"
}

resource "aws_lambda_permission" "gateway" {
  for_each      = toset(["v1/exports", "v1/exports/*/report"])
  action        = "lambda:InvokeFunction"
  function_name = aws_lambda_function.lab["api"].function_name
  principal     = "apigateway.amazonaws.com"
  source_arn    = "${aws_apigatewayv2_api.lab.execution_arn}/$default/GET/${each.key}"
}

resource "aws_apigatewayv2_stage" "lab" {
  api_id      = aws_apigatewayv2_api.lab.id
  name        = "$default"
  auto_deploy = true
  tags        = local.tags
  default_route_settings {
    throttling_burst_limit = 5
    throttling_rate_limit  = 2
  }
  depends_on = [aws_lambda_permission.gateway, aws_apigatewayv2_route.lab]
}
