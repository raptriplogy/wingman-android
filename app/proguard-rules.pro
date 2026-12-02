# R8 rules for the sideloaded APK (the debug build is shrunk; see app/build.gradle.kts).
# Libraries bring their own rules (Play Billing, Play in-app updates, ML Kit, OkHttp, coroutines, AndroidX, Material),
# so this file only covers what they don't.

# --- Razorpay Checkout (its documented rules) -----------------------------------------------------------------------
# The checkout is a web page that calls back into Java by method name, and Razorpay looks its own classes up by name.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
-keepattributes *Annotation*
-dontwarn com.razorpay.**
-keep class com.razorpay.** { *; }
-optimizations !method/inlining/*
# PlansActivity's payment callbacks (PaymentResultWithDataListener), which the SDK finds on the activity.
-keepclasseswithmembers class * {
    public void onPayment*(...);
}

# --- Wingman's own code ---------------------------------------------------------------------------------------------
# Nothing here is reached by reflection: JSON goes through org.json by key, settings through SharedPreferences by key,
# screens are built in code, and the services and activities are kept by the manifest. So no keep rules are needed.

# Readable crash traces: keep file names and line numbers.
-keepattributes SourceFile,LineNumberTable

# Credential Manager finds its Google Play services provider by name ("Continue with Google", core/GoogleSignIn)
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }

# Firebase (Analytics, Crashlytics) and ML Kit (the on-phone text reading of screenshots, assist/ScreenOcr) create their
# parts by name through Firebase's component registrars; R8 removed those constructors ("NoSuchMethodException
# ...Registrar.<init>"), so Crashlytics and ML Kit's text recognizer never started in the sideloaded APK.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
