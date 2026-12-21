plugins {
    java
    application
}

group = "dev.safekin"

version = "0.1.0"

java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }

repositories { mavenCentral() }

dependencies {
    implementation(platform("org.springframework.boot:spring-boot-dependencies:4.2.0"))
    implementation(project(":family-client"))
    implementation("com.google.zxing:core:3.5.4")
    implementation("com.formdev:flatlaf:3.8")
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application { mainClass = "dev.safekin.publisher.TrialPublisher" }

tasks.test { useJUnitPlatform() }

tasks.register<JavaExec>("verifySender") {
    group = "verification"
    description = "Exercise the local Java publisher with the isolated browser trial."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "dev.safekin.publisher.SenderScenario"
    workingDir = rootProject.file("../web")
}

// Compile the synthetic desktop sender and its client together with fixed staging origins.
// Do not put any loopback jar on this classpath or include these sources in an Android variant.
val externalLibraries =
    configurations.runtimeClasspath
        .get()
        .incoming
        .artifactView {
            componentFilter { it !is ProjectComponentIdentifier }
        }
        .files
val stagingClasses =
    tasks.register<JavaCompile>("compileStagingSender") {
        source(sourceSets.main.get().java)
        source(fileTree("src/staging/java"))
        source(
            fileTree("../../tools/family-client/src/main/java") { exclude("**/TrialTargets.java") }
        )
        classpath = externalLibraries
        options.encoding = "UTF-8"
        destinationDirectory.set(layout.buildDirectory.dir("classes/stagingSender"))
    }
val installStaging =
    tasks.register<Sync>("installStaging") {
        group = "distribution"
        description = "Build the separate desktop sender for fictional hosted sharing."
        into(layout.buildDirectory.dir("install/staging"))
        into("lib") { from(externalLibraries) }
        into("classes") {
            from(stagingClasses.flatMap { it.destinationDirectory })
            from("../../contracts/fixtures/visit.json")
        }
    }

// Explicitly invoked only. This uses the staging classes, never the local application's runtime.
tasks.register<JavaExec>("verifyStaging") {
    group = "verification"
    description = "Pair two reserved synthetic QA identities on the hosted staging deployment."
    dependsOn(installStaging, tasks.testClasses)
    classpath =
        files(sourceSets.test.get().output, layout.buildDirectory.dir("install/staging/classes")) +
            externalLibraries
    mainClass = "dev.safekin.publisher.SenderScenario"
    environment("SAFEKIN_HOSTED_CHECK", "1")
    workingDir = rootProject.file("../web")
}
