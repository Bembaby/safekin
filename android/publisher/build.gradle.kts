plugins {
    alias(libs.plugins.app)
    alias(libs.plugins.compose)
}

android {
    namespace = "dev.safekin.publisher"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    buildToolsVersion = "37.0.0"
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig {
        applicationId = "dev.safekin.publisher"
        minSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }
    buildTypes {
        // A second emulator sender with its own application ID. Only this one can read Health
        // Connect.
        create("health") {
            initWith(getByName("debug"))
            matchingFallbacks += "debug"
            applicationIdSuffix = ".health"
            versionNameSuffix = "-health"
        }
    }
    // Device tests cover one build type per run. Pass -Psafekin.senderTests=health for the reader.
    testBuildType =
        if (providers.gradleProperty("safekin.senderTests").orNull == "health") "health"
        else "debug"
    buildFeatures { compose = true }
    packaging {
        resources.excludes +=
            setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE.md", "META-INF/LICENSE-notice.md")
    }
}

androidComponents { beforeVariants(selector().withBuildType("release")) { it.enable = false } }

dependencies {
    implementation(project(":family-client"))
    implementation(project(":core:designsystem"))
    "healthImplementation"(project(":core:domain"))
    "healthImplementation"(project(":core:data"))
    "healthImplementation"(project(":core:healthconnect"))
    implementation(platform(libs.bom))
    implementation(libs.activity)
    implementation(libs.androidcore)
    implementation(libs.material)
    implementation(libs.lifecycle)
    implementation(libs.state)
    implementation(libs.coroutines)
    implementation(libs.zxing)
    androidTestImplementation(libs.testrunner)
    androidTestImplementation(libs.testjunit)
}
