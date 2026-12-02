# R8 rules for the Google Play bundle (minify is on only when ANORA_MINIFY=1, see build.gradle).
# Everything that is looked up by name at run time is kept whole; the rest of the libraries
# (AndroidX, Media3, Kotlin) are shrunk and renamed using the rules they ship with.

# Readable crash reports in Play Console
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions

# The app's own code: Capacitor plugins (found by class name from capacitor.plugins.json and
# @CapacitorPlugin / @PluginMethod), widgets, services and the JNI-free recogniser classes
-keep class app.anora.quran.** { *; }

# Capacitor bridge and plugins, Cordova compatibility layer
-keep class com.getcapacitor.** { *; }
-keep class com.capacitorjs.** { *; }
-keep class org.apache.cordova.** { *; }
-keep @com.getcapacitor.annotation.CapacitorPlugin class * { *; }
-keepclassmembers class * {
    @com.getcapacitor.PluginMethod public *;
    @android.webkit.JavascriptInterface <methods>;
}
-keep public class * extends com.getcapacitor.Plugin { *; }
-keep public class * extends org.apache.cordova.CordovaPlugin { *; }

# Ionic native libraries used by the file-transfer / filesystem plugins
-keep class io.ionic.** { *; }
-dontwarn io.ionic.**

# ONNX Runtime: the native library calls back into these classes by name
-keep class ai.onnxruntime.** { *; }

-dontwarn ai.onnxruntime.**
-dontwarn org.apache.cordova.**
-dontwarn com.getcapacitor.**
-dontwarn javax.annotation.**
-dontwarn org.jetbrains.annotations.**
