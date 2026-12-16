# Keep WebView JS bridge interface methods intact under R8 minification
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes *Annotation*
