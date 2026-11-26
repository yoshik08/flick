plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.baselineprofile)
}

// Phase 1 experiment switches (see gradle.properties). Build-time so R8 drops the unused branch.
val sessionProcess = providers.gradleProperty("flick.sessionProcess").getOrElse("same")
val uiToolkit = providers.gradleProperty("flick.ui").getOrElse("compose")
val reuseView = providers.gradleProperty("flick.reuse").getOrElse("true").toBoolean()
require(sessionProcess in setOf("same", "separate")) { "flick.sessionProcess must be same|separate" }
require(uiToolkit in setOf("compose", "views")) { "flick.ui must be compose|views" }

android {
    namespace = "dev.flick"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "dev.flick"
        minSdk = 36
        targetSdk = 37
        versionCode = 1
        versionName = "0.1"

        // Same process = default process name. Separate = ":session".
        manifestPlaceholders["sessionProcess"] = if (sessionProcess == "separate") ":session" else "dev.flick"
        buildConfigField("boolean", "SEPARATE_PROCESS", (sessionProcess == "separate").toString())
        buildConfigField("boolean", "UI_COMPOSE", (uiToolkit == "compose").toString())
        buildConfigField("boolean", "REUSE_VIEW", reuseView.toString())
        buildConfigField("String", "EXPERIMENT", "\"$sessionProcess-$uiToolkit-${if (reuseView) "reuse" else "rebuild"}\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Personal sideload build: sign with the debug key so `adb install` just works.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = false
        shaders = false
        resValues = false
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/*.version", "DebugProbesKt.bin", "kotlin-tooling-metadata.json")
    }

    testOptions.unitTests.isReturnDefaultValues = true
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.androidx.core)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.savedstate)
    implementation(libs.androidx.profileinstaller)
    "baselineProfile"(project(":baselineprofile"))

    testImplementation(libs.junit)
}
