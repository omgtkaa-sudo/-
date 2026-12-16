plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ru.omgtka.keyboard"
    compileSdk = 35
    buildFeatures { buildConfig = true }
    testBuildType = "debug"
    testOptions { unitTests.isIncludeAndroidResources = true }

    defaultConfig {
        applicationId = "ru.omgtka.keyboard.rustore"
        minSdk = 26
        targetSdk = 35
        versionCode = 17
        versionName = "0.16"
        testInstrumentationRunner = "ru.omgtka.keyboard.DeviceTestRunner"
        manifestPlaceholders["imeLabel"] = "Клавиатура omg_tka 3D"
        buildConfigField("boolean", "STORE_EDITION", "true")
        buildConfigField("String", "ART_DIRECTORY", "\"fluent\"")
        buildConfigField("String", "ART_LABEL", "\"Fluent 3D\"")
        buildConfigField("String", "ART_CHOICE", "\"Объёмные · Fluent 3D\"")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // Signing is performed separately. The repository contains no signing credentials.
    buildTypes { getByName("release") { isDebuggable = false } }
}

dependencies {
    implementation("androidx.autofill:autofill:1.1.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}

tasks.withType<Test>().configureEach {
    maxHeapSize = "1280m"
    systemProperty("keyboard.benchmark", providers.gradleProperty("keyboardBenchmark").orNull ?: "")
    systemProperty("keyboard.benchmarkSplits", providers.gradleProperty("keyboardBenchmarkSplits").orNull ?: "dev,synthetic,test")
    systemProperty("keyboard.previewDir", rootProject.file("outputs/KeyboardAndroid-0.16-rustore/previews").absolutePath)
}
