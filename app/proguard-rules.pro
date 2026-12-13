# NEXUS VIDEO Release ProGuard / R8 Rules

# Strip debug/verbose/info logs and printStackTrace() in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
-assumenosideeffects class java.lang.Throwable {
    public void printStackTrace();
    public void printStackTrace(java.io.PrintStream);
    public void printStackTrace(java.io.PrintWriter);
}

# Keep ViewBinding inflate/bind entrypoints
-keepclassmembers class * extends androidx.viewbinding.ViewBinding {
    public static ** inflate(...);
    public static ** bind(...);
}

# Media3 / ExoPlayer ships consumer shrinker rules. Avoid blanket keep rules so R8
# can remove unused player modules while preserving referenced playback functionality.
-keepclassmembers class * implements androidx.media3.exoplayer.offline.DownloadHelper$Callback {
    *;
}
-keepclassmembers class * extends androidx.media3.exoplayer.offline.DownloadService {
    *;
}

# Room Database & KSP generated implementations
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep @androidx.room.Dao class *
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>(...);
}
-dontwarn androidx.room.paging.**

# OkHttp / Networking models (if used transitively by Media3 or extensions)
-dontwarn okhttp3.**
-dontwarn okio.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# Coroutines & Lifecycle ViewModels
-keepnames class kotlinx.coroutines.android.AndroidExceptionPreHandler
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}
