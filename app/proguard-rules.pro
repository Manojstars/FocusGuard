# Commercial release rules (R8 full mode)
# NOTE: no blanket -keep for app classes. R8 keeps manifest entry points
# (activities/services/receivers) automatically; everything else is
# obfuscated and shrunk. Add narrow keeps only if a release build breaks.
-keepattributes Signature, InnerClasses, EnclosingMethod
# Strip all android.util.Log calls from release builds
-assumenosideeffects class android.util.Log {
    public static *** d(...);
    public static *** v(...);
    public static *** i(...);
    public static *** w(...);
    public static *** e(...);
}
-dontwarn java.lang.invoke.StringConcatFactory
# Jetpack Security (EncryptedSharedPreferences) pulls Tink; its optional
# dependencies are absent at R8 time and must not fail the release build.
-dontwarn com.google.crypto.tink.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.checkerframework.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn com.google.protobuf.**
# Credential Manager / Google ID (v0.14.0): both libraries ship consumer
# keep rules; these dontwarns cover optional Play-services references so
# R8 full mode cannot fail the release build on them.
-dontwarn com.google.android.libraries.identity.googleid.**
-dontwarn androidx.credentials.**
# Play Billing (v0.18.0): ships consumer keep rules; dontwarn covers
# optional references so R8 full mode cannot fail on them.
-dontwarn com.android.billingclient.**
