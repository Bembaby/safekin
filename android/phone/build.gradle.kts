import com.android.build.api.variant.ResValue

plugins {
    alias(libs.plugins.app)
    alias(libs.plugins.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "dev.safekin.phone"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    buildToolsVersion = "37.0.0"
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig {
        minSdk = 28
        targetSdk = 37
        versionCode = 3
        versionName = "0.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    flavorDimensions += "data"
    productFlavors {
        create("lab") {
            dimension = "data"
            applicationId = "dev.safekin.trial"
            resValue("string", "app_name", "SafeKin Lab")
        }
        create("device") {
            dimension = "data"
            applicationId = "dev.safekin.local"
            resValue("string", "app_name", "SafeKin Local")
        }
        create("paired") {
            dimension = "data"
            applicationId = "dev.safekin.local"
            versionCode = 4
            versionName = "0.3.0"
            resValue("string", "app_name", "SafeKin Pair Check")
        }
    }
    buildTypes {
        create("pilot") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".pilot"
            versionNameSuffix = "-pilot"
            isDebuggable = false
            isProfileable = false
            signingConfig = null
            resValue("string", "app_name", "SafeKin Private")
        }
    }
    sourceSets
        .getByName("lab")
        .assets
        .directories
        .add(rootProject.file("../contracts/fixtures").absolutePath)
    sourceSets {
        getByName("device").kotlin.directories.add("src/standalone/kotlin")
        getByName("paired") {
            kotlin.directories.add("src/device/kotlin")
            manifest.srcFile("src/device/AndroidManifest.xml")
        }
        for (flavor in listOf("lab", "paired")) {
            getByName(flavor) {
                kotlin.directories.add("src/linked/kotlin")
                res.directories.add("src/linked/res")
            }
        }
        for (variant in listOf("pairedDebug", "pairedPilot", "labDebug", "labRelease")) {
            maybeCreate(variant).manifest.srcFile("src/linked/AndroidManifest.xml")
        }
    }
    buildFeatures {
        buildConfig = true
        compose = true
        resValues = true
    }
    packaging {
        resources.excludes +=
            setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE.md", "META-INF/LICENSE-notice.md")
    }
}

// Only the two real-data variants can be signed as private builds. Keep test installs distinct.
androidComponents.beforeVariants {
    val flavor = it.productFlavors.single().second
    if (flavor == "lab" && it.buildType == "pilot") it.enable = false
    if (flavor == "paired" && it.buildType == "release") it.enable = false
}

androidComponents.onVariants(androidComponents.selector().withName("pairedDebug")) {
    it.applicationId.set("dev.safekin.local.paircheck")
}

// The Play identity is permanent. Local test and pilot installs keep their own IDs.
androidComponents.onVariants(androidComponents.selector().withName("deviceRelease")) {
    it.applicationId.set("dev.safekin.app")
    it.resValues.put(it.makeResValueKey("string", "app_name"), ResValue("SafeKin"))
    it.outputs.forEach { output ->
        output.versionCode.set(1)
        output.versionName.set("1.0.0")
    }
}

dependencies {
    implementation(project(":checkin-contract"))
    implementation(project(":core:domain"))
    implementation(project(":core:database"))
    implementation(project(":core:data"))
    implementation(project(":core:security"))
    implementation(project(":core:designsystem"))
    implementation(project(":feature:reports"))
    "deviceImplementation"(project(":core:healthconnect"))
    "pairedImplementation"(project(":core:healthconnect"))
    "pairedImplementation"(project(":core:link"))
    "pairedImplementation"(libs.services)
    "labImplementation"(project(":core:link"))
    "labImplementation"(libs.services)
    implementation(platform(libs.bom))
    implementation(libs.activity)
    implementation(libs.material)
    implementation(libs.lifecycle)
    implementation(libs.state)
    implementation(libs.datastore)
    implementation(libs.navigation)
    implementation(libs.hilt)
    implementation(libs.work)
    ksp(libs.hiltcompiler)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.bom))
    androidTestImplementation(libs.uitest)
    androidTestImplementation(libs.testrunner)
    androidTestImplementation(libs.testjunit)
}
