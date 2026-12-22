plugins {
    id("com.diffplug.spotless") version "8.12.0"
    alias(libs.plugins.library) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.kover) apply false
    alias(libs.plugins.app) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.jvm) apply false
}

spotless {
    lineEndings = com.diffplug.spotless.LineEnding.UNIX
    kotlin {
        target("*/src/**/*.kt", "*/*/src/**/*.kt")
        ktlint("1.8.0").setEditorConfigPath(file(".editorconfig"))
    }
    kotlinGradle {
        target("*.gradle.kts", "*/*.gradle.kts", "*/*/*.gradle.kts")
        ktfmt("0.64").kotlinlangStyle()
    }
}

// Keep the read-only phone, synthetic sender and Wear companion in separate dependency graphs.
val verifyModuleBoundaries =
    tasks.register("verifyModuleBoundaries") {
        group = "verification"
        description = "Checks project edges, including Android flavor-specific dependencies."
        doLast {
            val expected =
                mapOf(
                    ":core:data" to setOf(":checkin-contract", ":core:domain", ":core:database"),
                    ":core:database" to setOf(":checkin-contract", ":core:domain"),
                    ":core:healthconnect" to setOf(":core:domain"),
                    ":core:link" to setOf(":checkin-contract"),
                    ":feature:reports" to setOf(":core:domain"),
                    ":wear" to setOf(":checkin-contract", ":core:link", ":core:designsystem"),
                    ":publisher" to
                        setOf(
                            ":family-client",
                            ":core:designsystem",
                            ":core:domain",
                            ":core:data",
                            ":core:healthconnect",
                        ),
                    ":phone" to
                        setOf(
                            ":checkin-contract",
                            ":core:domain",
                            ":core:data",
                            ":core:database",
                            ":core:security",
                            ":core:designsystem",
                            ":feature:reports",
                            ":core:link",
                            ":core:healthconnect",
                        ),
                )
            val isolated =
                mapOf(
                    ":phone" to
                        mapOf(
                            ":core:healthconnect" to
                                setOf("deviceImplementation", "pairedImplementation"),
                            ":core:link" to setOf("labImplementation", "pairedImplementation"),
                        ),
                    // The plain sender must never gain a path to phone records.
                    ":publisher" to
                        mapOf(
                            ":core:domain" to setOf("healthImplementation"),
                            ":core:data" to setOf("healthImplementation"),
                            ":core:healthconnect" to setOf("healthImplementation"),
                        ),
                )
            val graph =
                project.subprojects.associate { module ->
                    val children = mutableSetOf<String>()
                    module.configurations.forEach { configuration ->
                        configuration.dependencies
                            .withType(ProjectDependency::class.java)
                            .forEach { dependency ->
                                val target = dependency.path
                                if (module.path != target) {
                                    children += target
                                    val scoped = isolated[module.path]?.get(target)
                                    if (scoped != null) {
                                        check(configuration.name in scoped) {
                                            "$target must be scoped to $scoped in ${module.path}"
                                        }
                                    }
                                }
                            }
                    }
                    module.path to children.toSet()
                }
            graph.forEach { (name, children) ->
                check(children == expected[name].orEmpty()) {
                    "$name project dependencies $children differ from ${expected[name].orEmpty()}"
                }
            }
            check(graph.keys.containsAll(expected.keys))
            fun visit(name: String, chain: List<String>) {
                check(name !in chain) { "Cyclic dependency ${chain + name}" }
                graph.getValue(name).forEach { visit(it, chain + name) }
            }
            graph.keys.forEach { visit(it, emptyList()) }
            logger.lifecycle(
                "Verified ${graph.values.sumOf { it.size }} Android project dependencies."
            )
        }
    }

tasks.named("check") { dependsOn(verifyModuleBoundaries) }
