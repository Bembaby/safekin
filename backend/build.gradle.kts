import com.diffplug.gradle.spotless.SpotlessExtension
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension

plugins {
    java
    jacoco
    id("org.springframework.boot") version "4.2.0"
    id("com.diffplug.spotless") version "8.12.0"
}

group = "dev.safekin"

version = "0.1.0"

java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }

repositories { mavenCentral() }

dependencies {
    implementation(platform("org.springframework.boot:spring-boot-dependencies:4.2.0"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    runtimeOnly("org.flywaydb:flyway-database-postgresql")
    implementation("org.postgresql:postgresql")
    implementation(project(":local-postgres"))
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.modulith:spring-modulith-starter-test:2.2.0")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test { useJUnitPlatform() }

tasks.bootJar { archiveFileName = "safekin-local.jar" }

allprojects {
    pluginManager.withPlugin("java") {
        pluginManager.apply("com.diffplug.spotless")
        extensions.configure<SpotlessExtension> {
            lineEndings = com.diffplug.spotless.LineEnding.UNIX
            java {
                target("src/**/*.java")
                googleJavaFormat("2.0.0").aosp().maxLineLength(110)
                removeUnusedImports()
                endWithNewline()
            }
            kotlinGradle {
                target("*.gradle.kts")
                ktfmt("0.64").kotlinlangStyle()
            }
        }
    }
}

// Exercise both Spring applications. Tests in :trial run the host against an ephemeral PostgreSQL
// cluster.
val springProjects = listOf(rootProject, project(":host"))
val testProjects = springProjects + project(":trial")

testProjects.forEach { module ->
    module.pluginManager.apply("jacoco")
    module.extensions.configure<JacocoPluginExtension> { toolVersion = "0.8.16" }
    module.tasks.withType<Test>().configureEach {
        extensions.configure<JacocoTaskExtension> {
            includes = listOf("dev.safekin.*")
        }
    }
}

val springSources = files(springProjects.map { it.file("src/main/java") })
val springClasses = files(springProjects.map { it.layout.buildDirectory.dir("classes/java/main") })
val databaseProjects = listOf(rootProject, project(":trial"))

databaseProjects.forEach { module ->
    module.pluginManager.withPlugin("java") {
        val suite =
            module.extensions.getByType<TestingExtension>().suites.create<JvmTestSuite>(
                "integrationTest"
            ) {
                useJUnitJupiter("6.1.3")
                dependencies { implementation(project()) }
                targets.configureEach {
                    testTask.configure { shouldRunAfter(module.tasks.named("test")) }
                }
            }
        // Reuse the managed versions, Spring test support and application classpath.
        for (scope in listOf("Implementation", "RuntimeOnly")) {
            module.configurations.named("integrationTest" + scope) {
                extendsFrom(module.configurations.getByName("test" + scope))
            }
        }
        module.tasks.named("check") { dependsOn(suite) }
    }
}

val springData =
    files(
        springProjects.map { it.layout.buildDirectory.file("jacoco/test.exec") },
        databaseProjects.map { it.layout.buildDirectory.file("jacoco/integrationTest.exec") },
    )
val coverage =
    tasks.register<JacocoReport>("springCoverage") {
        group = "verification"
        description = "Combined unit and integration coverage for the Spring services"
        dependsOn(":test", ":host:test", ":integrationTest", ":trial:integrationTest")
        sourceDirectories.setFrom(springSources)
        classDirectories.setFrom(springClasses)
        executionData.setFrom(springData)
        reports {
            xml.required.set(true)
            html.required.set(true)
        }
    }
val coverageCheck =
    tasks.register<JacocoCoverageVerification>("verifySpringCoverage") {
        group = "verification"
        dependsOn(coverage)
        sourceDirectories.setFrom(springSources)
        classDirectories.setFrom(springClasses)
        executionData.setFrom(springData)
        violationRules {
            rule {
                limit {
                    counter = "LINE"
                    value = "COVEREDRATIO"
                    minimum = "0.80".toBigDecimal()
                }
                limit {
                    counter = "LINE"
                    value = "TOTALCOUNT"
                    minimum = "1".toBigDecimal()
                }
            }
        }
    }

tasks.check {
    dependsOn(coverageCheck)
    doLast {
        check(springData.all { it.isFile && it.length() > 0 }) {
            "Missing Spring test execution data"
        }
        check(coverage.get().reports.xml.outputLocation.get().asFile.isFile) {
            "Missing Spring coverage report"
        }
    }
}
