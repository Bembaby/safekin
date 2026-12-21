plugins {
    alias(libs.plugins.library)
}

android {
    namespace = "dev.safekin.data"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    buildToolsVersion = "37.0.0"
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig {
        minSdk = 28
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}

dependencies {
    implementation(project(":checkin-contract"))
    implementation(project(":core:domain"))
    implementation(libs.coroutines)
    testImplementation(libs.junit)
    testImplementation(libs.coroutinestest)
    androidTestImplementation(libs.testrunner)
    androidTestImplementation(libs.testjunit)
    implementation(project(":core:database"))
}
