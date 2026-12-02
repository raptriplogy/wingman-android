// The Wingman Keyboard: HeliBoard (GPL-3.0-only, with Apache-2.0 parts from AOSP; see LICENSE-GPL-3.0 and
// LICENSE-Apache-2.0 in this folder), built into the Wingman app as a library, plus Wingman's ✦ replies
// (src/main/java/helium314/keyboard/wingman). Upstream: https://github.com/Helium314/HeliBoard (version 4.3-beta2).
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    compileSdk = 37
    namespace = "helium314.keyboard.latin"

    defaultConfig {
        minSdk = 26  // as the app: also stops vector icons being turned into PNGs that outrank the app's
        ndk {
            abiFilters.clear()
            abiFilters.addAll(listOf("armeabi-v7a", "arm64-v8a"))   // the phones Wingman runs on (and Apple-silicon emulators)
        }
        // A library's BuildConfig has no version or id: HeliBoard's code reads these
        buildConfigField("int", "VERSION_CODE", "4301")
        buildConfigField("String", "VERSION_NAME", "\"4.3-beta2-wingman\"")
        buildConfigField("String", "APPLICATION_ID", "\"helium314.keyboard\"")
        // HeliBoard's own rules (native methods, dictionary classes) travel with it into the app's shrinking
        consumerProguardFiles("proguard-rules.pro")
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        compose = true
    }

    externalNativeBuild {
        ndkBuild {
            path = File("src/main/jni/Android.mk")
        }
    }
    ndkVersion = "28.0.13004108"

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests { isIncludeAndroidResources = true }
    }

    lint { abortOnError = false }
}

dependencies {
    // androidx
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.autofill:autofill:1.3.0")
    implementation("androidx.viewpager2:viewpager2:1.1.0")

    // kotlin
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")

    // compose (HeliBoard's settings screens)
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2025.11.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.navigation:navigation-compose:2.9.8")
    implementation("sh.calvin.reorderable:reorderable:3.1.0")
    implementation("com.github.skydoves:colorpicker-compose:1.1.3")
}
