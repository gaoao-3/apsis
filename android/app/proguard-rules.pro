-keepattributes *Annotation*
-keep class kotlinx.serialization.** { *; }
-dontwarn kotlinx.serialization.**

# CommonMark & GFM extensions
-keep class org.commonmark.** { *; }
-dontwarn org.commonmark.**

# Coil 3 & OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn coil3.**
