# OCO ProGuard rules (R8 is currently disabled for release builds, kept for later).
-keepattributes *Annotation*, InnerClasses
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class com.google.android.gms.ads.** { *; }
