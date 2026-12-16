# Proguard rules for flusso2 (Kotlin / Jetpack Compose)
# Kept minimal so R8 full mode can shrink, devirtualize, and inline code aggressively.

# Keep Room generated database implementation
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# OkHttp & Okio
-dontwarn okhttp3.**
-dontwarn okio.**

# Coil image loader (consumer rules are bundled in coil AARs)
-dontwarn coil3.**

# Keep WorkManager workers
-keep public class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
