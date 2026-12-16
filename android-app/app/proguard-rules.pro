# Keep WebView JS bridge interface methods intact under R8 minification
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep youtubedl-android and Jackson JSON mappers intact under R8 minification (Pro flavor)
-keep class com.yausername.** { *; }
-keepclassmembers class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keepclassmembers class com.fasterxml.jackson.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn com.yausername.**
-dontwarn com.fasterxml.jackson.**
-dontwarn org.apache.commons.io.**
-dontwarn java.lang.instrument.**
-dontwarn javax.xml.**
-dontwarn org.w3c.dom.**
