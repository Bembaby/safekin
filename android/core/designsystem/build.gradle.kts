plugins {
    alias(libs.plugins.library)
    alias(libs.plugins.compose)
}

android {
    namespace = "dev.safekin.designsystem"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    buildToolsVersion = "37.0.0"
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig { minSdk = 28 }
    buildFeatures { compose = true }
}

dependencies {
    // Each phone app brings its own Material 3. The watch uses only the palette, type and icon.
    compileOnly(platform(libs.bom))
    compileOnly(libs.material)
}
