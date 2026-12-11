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
