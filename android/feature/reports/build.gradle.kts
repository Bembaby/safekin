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

sourceSets.test { resources.srcDir(rootProject.file("../contracts/fixtures")) }

dependencies {
    implementation(project(":core:domain"))
    testImplementation(libs.junit)
    testImplementation(libs.pdfbox)
}

tasks.register<JavaExec>("renderVisit") {
    group = "verification"
    description = "Generate synthetic example reports and CSVs outside the checkout."
    dependsOn(tasks.test)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "dev.safekin.reports.RenderVisitKt"
    workingDir = rootProject.projectDir.parentFile
}
