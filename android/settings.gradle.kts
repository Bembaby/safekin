pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "SafeKin"

include(":phone", ":wear", ":core:domain", ":checkin-contract")

include(":core:database", ":core:data", ":core:healthconnect")

include(":test-writer", ":feature:reports", ":core:security", ":core:link")

include(":core:designsystem", ":publisher", ":family-client")

project(":family-client").projectDir = file("../tools/family-client")
