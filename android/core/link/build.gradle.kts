plugins { alias(libs.plugins.library) }

android {
    namespace = "dev.safekin.link"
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
    implementation(libs.coroutines)
    implementation(libs.playtasks)
    implementation(libs.services)
    testImplementation(libs.junit)
    androidTestImplementation(libs.testrunner)
    androidTestImplementation(libs.testjunit)
}
