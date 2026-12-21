plugins {
    alias(libs.plugins.library)
    alias(libs.plugins.ksp)
}

android {
    namespace = "dev.safekin.database"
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

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

android.sourceSets.getByName("androidTest").assets.directories.add("schemas")

dependencies {
    implementation(project(":checkin-contract"))
    implementation(project(":core:domain"))
    implementation(libs.coroutines)
    testImplementation(libs.junit)
    testImplementation(libs.coroutinestest)
    androidTestImplementation(libs.testrunner)
    androidTestImplementation(libs.testjunit)
    implementation(libs.room)
    implementation(libs.sqlcipher)
    implementation(libs.sqlite)
    ksp(libs.roomcompiler)
    androidTestImplementation(libs.roomtest)
}
