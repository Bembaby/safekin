import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

plugins {
    alias(libs.plugins.jvm)
    alias(libs.plugins.kover)
}

kotlin {
    jvmToolchain(25)
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(libs.coroutines)
    testImplementation(libs.junit)
    testImplementation(libs.coroutinestest)
}

// Measure the calculation subset by source file so related Kotlin data classes and top-level
// functions count.
val verifyDomainCoverage =
    tasks.register("verifyDomainCoverage") {
        group = "verification"
        dependsOn("koverXmlReport")
        val report = layout.buildDirectory.file("reports/kover/report.xml")
        inputs.file(report)
        doLast {
            val calculationFiles =
                setOf(
                    "Comparison.kt",
                    "DailyRules.kt",
                    "Measurements.kt",
                    "Visit.kt",
                    "Wearable.kt",
                )
            val parser =
                DocumentBuilderFactory.newInstance().apply {
                    setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                    setFeature("http://xml.org/sax/features/external-general-entities", false)
                    setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                }
            val files =
                parser
                    .newDocumentBuilder()
                    .parse(report.get().asFile)
                    .getElementsByTagName("sourcefile")
            val seen = mutableSetOf<String>()
            var all = 0
            var covered = 0
            var rules = 0
            var rulesCovered = 0
            for (index in 0 until files.length) {
                val file = files.item(index) as Element
                val name = file.getAttribute("name")
                val lines = file.getElementsByTagName("line")
                val hits =
                    (0 until lines.length).count {
                        (lines.item(it) as Element).getAttribute("ci").toInt() > 0
                    }
                all += lines.length
                covered += hits
                if (name in calculationFiles) {
                    check(lines.length > 0 && seen.add(name)) {
                        "Missing or duplicate calculation source: $name"
                    }
                    rules += lines.length
                    rulesCovered += hits
                }
            }
            check(seen == calculationFiles) { "Calculation source missing from Kover report" }
            println("Domain lines $covered/$all, calculation lines $rulesCovered/$rules")
            check(all > 0 && covered * 100 >= all * 85) { "Domain line coverage below 85%" }
            check(rules > 0 && rulesCovered * 100 >= rules * 95) {
                "Calculation coverage below 95%"
            }
        }
    }

tasks.check { dependsOn(verifyDomainCoverage) }
