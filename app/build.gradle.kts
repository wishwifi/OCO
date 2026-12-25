import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/**
 * AdMob IDs are never committed to this repository as production values.
 * Defaults below are Google's official *test* IDs
 * (https://developers.google.com/admob/android/test-ads).
 *
 * To use real IDs locally, create `local.properties` in the repository root:
 *   admob.app.id=ca-app-pub-xxxxxxxxxxxxxxxx~yyyyyyyyyy
 *   admob.banner.id=ca-app-pub-xxxxxxxxxxxxxxxx/zzzzzzzzzz
 *   admob.rewarded.id=ca-app-pub-xxxxxxxxxxxxxxxx/wwwwwwwwww
 * or provide the same values as GitHub Actions secrets / environment variables
 * (ADMOB_APP_ID, ADMOB_BANNER_ID, ADMOB_REWARDED_ID).
 */
val googleTestAppId = "ca-app-pub-3940256099942544~3347511713"
val googleTestBannerId = "ca-app-pub-3940256099942544/6300978111"
val googleTestRewardedId = "ca-app-pub-3940256099942544/5224354917"

fun localOrEnv(key: String, env: String): String? {
    val file = rootProject.file("local.properties")
    if (file.isFile) {
        val props = Properties()
        file.inputStream().use { props.load(it) }
        props.getProperty(key)?.takeIf { it.isNotBlank() }?.let { return it.trim() }
    }
    return System.getenv(env)?.takeIf { it.isNotBlank() }?.trim()
}

val admobAppId = localOrEnv("admob.app.id", "ADMOB_APP_ID") ?: googleTestAppId
val admobBannerId = localOrEnv("admob.banner.id", "ADMOB_BANNER_ID") ?: googleTestBannerId
val admobRewardedId = localOrEnv("admob.rewarded.id", "ADMOB_REWARDED_ID") ?: googleTestRewardedId
val usingTestAds = admobAppId == googleTestAppId &&
    admobBannerId == googleTestBannerId &&
    admobRewardedId == googleTestRewardedId

android {
    namespace = "com.wishwifi.oco"
    compileSdk = 36
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.wishwifi.oco"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        manifestPlaceholders["admobAppId"] = admobAppId
        buildConfigField("String", "ADMOB_APP_ID", "\"$admobAppId\"")
        buildConfigField("String", "ADMOB_BANNER_ID", "\"$admobBannerId\"")
        buildConfigField("String", "ADMOB_REWARDED_ID", "\"$admobRewardedId\"")
        buildConfigField("boolean", "ADMOB_USING_TEST_IDS", "$usingTestAds")
    }

    // "play": the build submitted to Google Play. It never declares the accessibility service, so it
    // cannot be classified under Play's accessibility-automation policy. Everything else (voice,
    // memory, prompts, PC coding bridge via OpenCode, ads) stays.
    // "full": the complete screen-agent build (reads the screen, taps/types/scrolls). Distributed
    // outside Play only (GitHub Releases / direct APK), same as upstream OpenPhoneUse.
    // See docs/PLAY_STORE_CHECKLIST.md.
    flavorDimensions += "distribution"
    productFlavors {
        create("play") {
            dimension = "distribution"
            buildConfigField("boolean", "ACCESSIBILITY_AUTOMATION_ENABLED", "false")
        }
        create("full") {
            dimension = "distribution"
            buildConfigField("boolean", "ACCESSIBILITY_AUTOMATION_ENABLED", "true")
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            // Keep R8 off for now so the ad SDK / serialization reflection stay untouched.
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/DEPENDENCIES"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)

    // Ads: AdMob banner + rewarded, plus UMP (GDPR/EEA consent).
    implementation(libs.play.services.ads)
    implementation(libs.ump)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
