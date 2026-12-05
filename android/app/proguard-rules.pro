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

# sherpa-onnx JNI classes (keep fields/methods accessed from native C++)
-keep class com.k2fsa.sherpa.onnx.** { *; }
-dontwarn com.k2fsa.sherpa.onnx.**

# WebView JS bridges
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
