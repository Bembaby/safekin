import com.android.build.api.variant.HostTestBuilder

plugins {
    alias(libs.plugins.app)
    alias(libs.plugins.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "dev.safekin.wear"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "dev.safekin"
        minSdk = 30
        targetSdk = 37
        versionCode = 5
        versionName = "0.3.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        for (type in listOf("debug", "release")) {
            getByName(type) {
                applicationIdSuffix = ".trial"
            }
        }
        create("pilot") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".local.pilot"
            versionNameSuffix = "-pilot"
            isDebuggable = false
            isProfileable = false
            signingConfig = null
        }
    }
    sourceSets {
        for (type in listOf("debug", "release")) {
            getByName(type).kotlin.directories.add("src/lab/kotlin")
            getByName(type).res.directories.add("src/lab/res")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Exercise the private clock itself. Debug uses the fictional visit date.
androidComponents.beforeVariants(androidComponents.selector().withBuildType("pilot")) {
    it.hostTests.getValue(HostTestBuilder.UNIT_TEST_TYPE).enable = true
}

dependencies {
    implementation(project(":checkin-contract"))
    implementation(project(":core:link"))
    implementation(project(":core:designsystem"))
    implementation(libs.hilt)
    implementation(libs.services)
    implementation(libs.work)
    implementation(libs.coroutines)
    ksp(libs.hiltcompiler)
    androidTestImplementation(platform(libs.bom))
    androidTestImplementation(libs.uitest)
    androidTestImplementation(libs.testrunner)
    androidTestImplementation(libs.testjunit)
    implementation(platform(libs.bom))
    implementation(libs.activity)
    implementation(libs.wear)
    implementation(libs.lifecycle)
    implementation(libs.state)
    testImplementation(libs.junit)
}
