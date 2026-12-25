# AutoProdz Launcher R8 / ProGuard Rules

# Keep AndroidManifest components
-keep public class dz.autoprodz.launcher.MainActivity
-keep public class dz.autoprodz.launcher.CameraActivity
-keep public class dz.autoprodz.launcher.GaugeClusterActivity
-keep public class dz.autoprodz.launcher.EngineSoundService
-keep public class dz.autoprodz.launcher.LiveThemeBackgroundView
-keep public class dz.autoprodz.launcher.JarvisOrbView

# Keep JNI native callbacks & fields used by org.uvccamera:lib (libUVCCamera.so)
-keep class com.serenegiant.usb.** { *; }
-keep interface com.serenegiant.usb.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep Media3 ExoPlayer & RTSP factories / players
-keep class androidx.media3.** { *; }
-keep interface androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Keep FileProvider & CoreComponentFactory
-keep class androidx.core.content.FileProvider { *; }
-keep class androidx.core.app.CoreComponentFactory { *; }

# Guava / Media3 compile-time annotations warnings
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.checkerframework.**
-dontwarn javax.annotation.**
-dontwarn sun.misc.Unsafe
-dontwarn com.serenegiant.**
