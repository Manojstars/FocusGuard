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
