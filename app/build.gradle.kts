import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "dev.simline.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.simline.community"
        minSdk = 26
        targetSdk = 36
        // Release builds get these from the tag (.github/workflows/release.yml):
        // -Psimline.versionCode=… -Psimline.versionName=…
        versionCode = providers.gradleProperty("simline.versionCode").orNull?.toInt() ?: 1
        versionName = providers.gradleProperty("simline.versionName").orNull ?: "0.1.0"
    }

    /** `-Psimline.X` or the `SIMLINE_X` environment variable; blank = unset. */
    fun setting(name: String): String? =
        ((project.findProperty("simline.$name") as String?) ?: System.getenv("SIMLINE_$name"))?.takeIf { it.isNotBlank() }

    // Release signing: your own key, from SIMLINE_COMMUNITY_KEYSTORE (path to the keystore),
    // SIMLINE_COMMUNITY_KEYSTORE_PASSWORD, SIMLINE_COMMUNITY_KEY_ALIAS and
    // SIMLINE_COMMUNITY_KEY_PASSWORD (or -Psimline.COMMUNITY_KEYSTORE=… and so on). Never commit
    // a keystore. Without one, release builds are unsigned; debug builds use the debug key.
    val keystore = setting("COMMUNITY_KEYSTORE")
    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = file(keystore)
                storePassword = setting("COMMUNITY_KEYSTORE_PASSWORD")
                keyAlias = setting("COMMUNITY_KEY_ALIAS")
                keyPassword = setting("COMMUNITY_KEY_PASSWORD") ?: setting("COMMUNITY_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.datastore.core)
    implementation(libs.androidx.work.runtime)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
}
