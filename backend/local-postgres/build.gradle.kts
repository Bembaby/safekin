plugins { java }

group = "dev.safekin"

version = "0.1.0"

java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }

repositories { mavenCentral() }

dependencies {
    implementation(platform("org.springframework.boot:spring-boot-dependencies:4.2.0"))
    implementation("org.postgresql:postgresql")
    implementation(project(":database-roles"))
    implementation("io.zonky.test:embedded-postgres:2.2.3") {
        exclude(group = "io.zonky.test.postgres")
    }
    val os = System.getProperty("os.name").lowercase()
    val system =
        when {
            os.contains("windows") -> "windows"
            os.contains("mac") -> "darwin"
            else -> "linux"
        }
    val arch = if (System.getProperty("os.arch") == "aarch64") "arm64v8" else "amd64"
    runtimeOnly("io.zonky.test.postgres:embedded-postgres-binaries-$system-$arch:18.7.0")
}
