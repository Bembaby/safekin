plugins {
    java
    id("org.springframework.boot")
}

group = "dev.safekin"

version = "0.1.0"

java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }

repositories { mavenCentral() }

dependencies {
    implementation(platform("org.springframework.boot:spring-boot-dependencies:4.2.0"))
    implementation(project(":host"))
    implementation("org.springframework.boot:spring-boot-starter")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.postgresql:postgresql")
    testImplementation(
        "org.springframework.boot:spring-boot-starter-security-oauth2-resource-server"
    )
    testImplementation("org.springframework.boot:spring-boot-starter-security-oauth2-client")
    testImplementation("com.nimbusds:nimbus-jose-jwt:10.11.1")
    implementation(project(":local-postgres"))
    testImplementation(project(":database-roles"))
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.security:spring-security-test")
    testImplementation(project(":family-client"))
    testImplementation("com.google.code.gson:gson:2.15.0")
    testImplementation("org.springframework.boot:spring-boot-starter-jdbc")
    testImplementation("org.flywaydb:flyway-core")
    testImplementation("io.micrometer:micrometer-core")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.modulith:spring-modulith-starter-test:2.2.0")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test { useJUnitPlatform() }

tasks.bootJar { archiveFileName = "safekin-family.jar" }

// One integration test starts the packaged service jar the way a container would: from environment
// variables only.
tasks
    .withType<Test>()
    .matching { it.name == "integrationTest" }
    .configureEach {
        dependsOn(":host:bootJar")
        systemProperty(
            "safekin.host.jar",
            project(":host").layout.buildDirectory.file("libs/safekin-host.jar").get().asFile.path,
        )
    }
