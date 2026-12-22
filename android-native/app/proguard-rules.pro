# Proguard rules for flusso2 (Kotlin / Jetpack Compose)
# R8 full mode and resource shrinking stay enabled; only targeted runtime-reflective entry points are kept.

# Room: keep generated Database implementation constructor and abstract DAO accessors
-keep class * extends androidx.room.RoomDatabase {
    public <init>();
}
-keepclassmembers class * extends androidx.room.RoomDatabase {
    abstract *;
}
-dontwarn androidx.room.paging.**

# OkHttp & Okio (suppress optional JDK / BouncyCastle platform probe warnings)
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement

# Coil 3: keep Application SingletonImageLoader.Factory entry point
-keepnames interface coil3.SingletonImageLoader$Factory
-keepclassmembers class * implements coil3.SingletonImageLoader$Factory {
    <methods>;
}
-dontwarn coil3.**

# WorkManager: keep workers instantiated via reflection
-keep public class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Serialization / TypeConverters: keep enum constant names resolved via Enum.valueOf(...)
-keepclassmembers enum com.flusso.app.data.model.EvidenzaLevel { *; }
-keepclassmembers enum com.flusso.app.data.model.SwipeAction { *; }

# AppWidget & BootReceiver entry points
-keep public class com.flusso.app.widget.FlussoLatestWidgetProvider { public <init>(); }
-keep public class com.flusso.app.widget.FlussoWidgetService { public <init>(); }
-keep public class com.flusso.app.worker.BootReceiver { public <init>(); }
# [PODCASTS-MODULE:BEGIN]
-keep public class com.flusso.app.features.podcasts.playback.PodcastPlaybackService { public <init>(); }
# [PODCASTS-MODULE:END]


