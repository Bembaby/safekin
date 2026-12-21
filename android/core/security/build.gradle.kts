plugins { alias(libs.plugins.library) }

android {
    namespace = "dev.safekin.security"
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
    implementation(libs.androidcore)
    androidTestImplementation(libs.testrunner)
    androidTestImplementation(libs.testjunit)
}
