plugins { alias(libs.plugins.app) }

android {
    namespace = "dev.safekin.testwriter"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    buildToolsVersion = "37.0.0"
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig {
        applicationId = "dev.safekin.testwriter"
        minSdk = 34
        targetSdk = 37
        versionCode = 1
        versionName = "1"
    }
}

androidComponents { beforeVariants(selector().withBuildType("release")) { it.enable = false } }

dependencies {
    implementation(libs.healthconnect)
    implementation(libs.coroutines)
    implementation(libs.activity)
    implementation(libs.lifecycleruntime)
}
