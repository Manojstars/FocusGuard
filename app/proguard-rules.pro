# Commercial release rules (R8)
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*
# App entry points and services are referenced from the manifest; keep names stable
-keep class com.focusguard.app.** { *; }
-dontwarn java.lang.invoke.StringConcatFactory
