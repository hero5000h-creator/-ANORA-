# R8 rules for the Google Play bundle (minify is on only when ANORA_MINIFY=1, see build.gradle).
#
# Play Console scores how much of the DEX code R8 shrinks, optimises and renames ("DEX code optimization").
# So only what is really found by name at run time is kept here; everything else, the app's own code included,
# is shrunk, optimised and renamed. CI (android.yml "r8-check") starts the shrunk build on an emulator and calls
# every native plugin method the page uses, so a rule missing here fails there and not on phones.
#
# Already kept without a rule here:
#  - activities, services and widgets named in AndroidManifest.xml (AAPT writes their rules);
#  - Capacitor plugins: the Capacitor library ships rules that keep every class that extends
#    com.getcapacitor.Plugin whole (Capacitor loads them by class name and calls @PluginMethod methods by name),
#    the plugin annotations, and Cordova plugin classes;
#  - @JavascriptInterface methods (Android's default proguard-android-optimize.txt).

# Readable crash reports in Play Console (with the mapping file release.yml keeps)
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
# Capacitor reads @CapacitorPlugin / @PluginMethod / @Permission at run time
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# @PluginMethod methods declared on Capacitor's own Plugin class (addListener, checkPermissions ...) and on any
# base class of a plugin are looked up by name as well
-keepclassmembers class * {
    @com.getcapacitor.PluginMethod public *;
}

# Cordova compatibility layer: Capacitor starts Cordova's PluginManager, which creates its plugins from
# config.xml by class name (e.g. org.apache.cordova.CoreAndroid). Small, kept whole to stay safe.
-keep class org.apache.cordova.** { *; }

# ONNX Runtime (the on-device Quran recogniser): its native library finds these classes, fields and methods by
# name through JNI, so they must stay exactly as they are
-keep class ai.onnxruntime.** { *; }

# LiteRT (the harakat judge): the same, its native library reads and sets fields of these classes by name
-keep class org.tensorflow.lite.** { *; }

# Quran Lab's listener (src/lab, in builds that have its key): LabHook makes it by name
-keep class app.anora.quran.Lab { <init>(); }

# Tilawa's judge (src/tilawa): its QuickJS bridge calls back into Kotlin by name through JNI (QuickJs.host), and the
# service is started by name (TilawaLink)
-keep class dev.tilawa.** { *; }
-keep class app.anora.quran.TilawaService { *; }

-dontwarn ai.onnxruntime.**
-dontwarn dev.tilawa.**
-dontwarn org.tensorflow.lite.**
-dontwarn org.apache.cordova.**
-dontwarn com.getcapacitor.**
-dontwarn io.ionic.**
-dontwarn javax.annotation.**
-dontwarn org.jetbrains.annotations.**
