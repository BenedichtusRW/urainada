# Keep WebView JS bridge interface methods intact under R8 minification
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep youtubedl-android, Apache Commons Compress/IO (reflection ZipExtraField), and Jackson intact under R8
-keep class com.yausername.** { *; }
-keepclassmembers class com.yausername.** { *; }
-keep class org.apache.commons.compress.** { *; }
-keepclassmembers class org.apache.commons.compress.** { *; }
-keep class org.apache.commons.io.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keepclassmembers class com.fasterxml.jackson.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,AnnotationDefault
-dontwarn com.yausername.**
-dontwarn com.fasterxml.jackson.**
-dontwarn org.apache.commons.**
-dontwarn java.lang.instrument.**
-dontwarn javax.xml.**
-dontwarn org.w3c.dom.**
