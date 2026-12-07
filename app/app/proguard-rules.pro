# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# Netro Pocket
-keep class com.solana.mobilewalletadapter.** { *; }
-dontwarn com.solana.**
-dontwarn org.bouncycastle.**
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# 1.3.1: AGP 9 turns on strict R8 keep rules, so "-keep class X" no longer keeps X's no-arg constructor. 1.3.0 shipped without
# WorkDatabase_Impl.<init>, so WorkManager's startup (Room builds the class by reflection) crashed the app on launch.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class com.netrovert.pocket.MoveWorker { *; }
