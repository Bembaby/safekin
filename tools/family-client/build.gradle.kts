plugins { `java-library` }

layout.buildDirectory.set(layout.projectDirectory.dir("build/" + rootProject.name))

group = "dev.safekin"

version = "0.1.0"

java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }

tasks.withType<JavaCompile>().configureEach { options.release = 17 }

if (rootProject.name == "safekin-local") repositories { mavenCentral() }

dependencies {
    implementation("com.nimbusds:nimbus-jose-jwt:10.11.1")
    implementation("com.google.code.gson:gson:2.15.0")
    testImplementation("org.junit.jupiter:junit-jupiter:6.1.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:6.1.3")
}

tasks.test { useJUnitPlatform() }

sourceSets.main {
    resources.srcDir("../../contracts/fixtures")
    resources.include("visit.json")
}
