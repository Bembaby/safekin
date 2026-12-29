terraform {
  required_version = "= 1.17.3"
  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "= 6.75.0"
    }
  }
}

variable "sandbox" {
  description = "Only set after cost approval. Use a dedicated account, operator role and matching workspace."
  type = object({
    name              = string
    operator_role_arn = string
  })
  default = null

  validation {
    condition = var.sandbox == null ? true : (
      contains(["sandbox", "rehearsal"], var.sandbox.name) &&
      terraform.workspace == var.sandbox.name &&
      can(regex("^arn:aws:iam::[0-9]{12}:role/[a-zA-Z0-9_+=,.@/-]+$", var.sandbox.operator_role_arn))
    )
    error_message = "Use the matching sandbox or rehearsal workspace and a dedicated IAM role ARN."
  }
}

provider "aws" {
  region              = "us-east-1"
  allowed_account_ids = var.sandbox == null ? null : [split(":", var.sandbox.operator_role_arn)[4]]
}

module "lab" {
  count             = var.sandbox == null ? 0 : 1
  source            = "./modules/lab"
  environment       = var.sandbox.name
  operator_role_arn = var.sandbox.operator_role_arn
  package           = "${path.module}/../../reporting/build/lambda.zip"
}

output "deployment" {
  description = "Empty by default. An enabled workspace exposes names and role ARNs, never credentials."
  value       = one(module.lab[*].details)
}
