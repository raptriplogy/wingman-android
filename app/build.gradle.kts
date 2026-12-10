import java.util.Properties

// Wingman's own builds are signed with one fixed key, so every new build installs over the old one. The key and
// app/signing.properties (storeFile, storePassword, keyAlias, keyPassword) are not part of the public source: without
// them the debug build is signed with Android's debug key and the release build is left unsigned.
val signingProps = Properties().also { p ->
    val f = file("signing.properties")
    if (f.exists()) f.inputStream().use { stream -> p.load(stream) }
}
val hasSigning = signingProps.getProperty("storePassword") != null

plugins {
    id("com.android.application")
}

// Firebase needs app/google-services.json, which is not part of the public source either (google-services.json.example
// shows its shape). With the file: Crashlytics (crash reports only; Wingman
// has no analytics since 8 Dec 2026). Without it the app builds and runs with crash reports switched off.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
    apply(plugin = "com.google.firebase.crashlytics")
}

android {
    testOptions { unitTests.isReturnDefaultValues = true }   // unit tests (PromptDumpTest) run on the JVM with android.jar stubs
    namespace = "com.wingman.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.wingman.app"
        // Android 8+. The screenshot fallback needs Android 11+ and is switched off on older phones.
        minSdk = 26
        targetSdk = 36
        versionCode = (System.getenv("WINGMAN_VERSION_CODE") ?: System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        // The name people see stays "1.0" (set WINGMAN_VERSION_NAME for a new one, e.g. "1.1"); versionCode, the build number,
        // keeps counting up because Google Play and the app's own updater compare that.
        versionName = System.getenv("WINGMAN_VERSION_NAME") ?: "1.0"
        // Wingman's own API (every route under /wingman/). VOXTALE_API overrides the host, e.g. a local server.
        buildConfigField("String", "VOXTALE_API", "\"${System.getenv("VOXTALE_API") ?: "https://api.voxtale.live"}\"")
        // Where in-app "Report this reply" sends reports (optional; the REPORT_URL environment variable at build time)
        buildConfigField("String", "REPORT_URL", "\"${System.getenv("REPORT_URL") ?: ""}\"")
    }

    signingConfigs {
        if (hasSigning) create("wingman") {
            storeFile = file(signingProps.getProperty("storeFile", "wingman.keystore"))
            storePassword = signingProps.getProperty("storePassword")
            keyAlias = signingProps.getProperty("keyAlias")
            keyPassword = signingProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        debug {
            if (hasSigning) signingConfig = signingConfigs.getByName("wingman")
            // The sideloaded APK is this build, so it is shrunk (R8 drops unused code and resources; rules in
            // proguard-rules.pro). It stays debuggable and keeps the same signing key, so it installs over older copies.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Plain http is allowed only when the build is pointed at a test server on the developer's own computer
            // (VOXTALE_API=http://10.0.2.2:PORT), and then only to that address. A normal build keeps Android's default.
            manifestPlaceholders["netConfig"] =
                if ((System.getenv("VOXTALE_API") ?: "").startsWith("http://")) "@xml/net_local_test" else "@xml/net_default"
        }
        release {
            // The Play build: shrunk and obfuscated by R8 with the same rules as the debug build above (Play flags
            // unoptimised DEX code). The R8 mapping goes inside the bundle, so Play and its crash reports decode it.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasSigning) signingConfig = signingConfigs.getByName("wingman")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true         // the keyboard module (HeliBoard) uses newer Java APIs
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        buildConfig = true
    }
    // the keyboard's native dictionary code: stored compressed in the APK (about 12 MB smaller per phone type)
    packaging { jniLibs { useLegacyPackaging = true } }
}

// The Play Store copy is app.wingman.replies (com.wingman.app was already taken on Google Play); the sideloaded APK (debug)
// keeps com.wingman.app so the phones that have it go on updating. namespace (the code's package) stays com.wingman.app.
androidComponents {
    onVariants(selector().withBuildType("release")) { it.applicationId.set("app.wingman.replies") }
    // the keyboard's content providers need names unique to each copy (website and Play can be on one phone)
    onVariants { v ->
        val id = if (v.buildType == "release") "app.wingman.replies" else "com.wingman.app"
        v.resValues.put(v.makeResValueKey("string", "clipboard_provider_authority"), com.android.build.api.variant.ResValue("$id.clipprovider"))
        v.resValues.put(v.makeResValueKey("string", "gesture_data_provider_authority"), com.android.build.api.variant.ResValue("$id.gestureprovider"))
    }
}

dependencies {
    implementation(project(":keyboard"))
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")   // android.jar's org.json is a stub in unit tests
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    // The launch splash, the same on Android 8 to 15 (ui/Splash.kt)
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("com.google.android.material:material:1.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // "Continue with Google": Android's account sheet (Credential Manager) and Google's ID token (core/GoogleSignIn)
    // Crash reports only (Firebase Crashlytics); no analytics
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-crashlytics")
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    // Paid plans: Google Play Billing (with user choice billing, so people in India can pick Razorpay instead) and
    // Razorpay's checkout for UPI and cards (also the only way to pay in the sideloaded APK)
    implementation("com.android.billingclient:billing-ktx:8.0.0")
    implementation("com.razorpay:checkout:1.6.41")
    // Updates for the Play Store copy: Google Play's in-app update sheet (Wingman never installs APKs itself)
    implementation("com.google.android.play:app-update:2.1.0")
    // Invite friends: the friend's code that came in the Play Store link (read once on the phone, sent only at sign-in)
    implementation("com.android.installreferrer:installreferrer:2.2")
    // Free on-phone text reading for screenshots (Latin + Devanagari), via Google Play services
    // (models download once on the phone instead of adding ~10 MB to the app)
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")
    implementation("com.google.android.gms:play-services-mlkit-text-recognition-devanagari:16.0.1")
}
