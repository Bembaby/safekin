rootProject.name = "safekin-local"

include("host", "trial", "publisher", "local-postgres", "database-roles")

include(":family-client")

project(":family-client").projectDir = file("../tools/family-client")
