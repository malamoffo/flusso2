package com.flusso.app

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.flusso.app.data.db.FlussoDatabase
import com.flusso.app.data.model.SettingsEntity
import com.flusso.app.data.network.FlussoHttpClient
import com.flusso.app.util.FeedNotificationManager
import com.flusso.app.worker.BackgroundSyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okio.Path.Companion.toOkioPath
import java.io.File

class FlussoApplication : Application(), SingletonImageLoader.Factory {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        FeedNotificationManager.ensureChannel(this)
        clearCachesOnApkUpdate()
        appScope.launch {
            runCatching {
                val settings = FlussoDatabase.getInstance(applicationContext).settingsDao().getSettings()
                    ?: SettingsEntity()
                BackgroundSyncScheduler.schedule(
                    context = applicationContext,
                    intervalMinutes = settings.refreshIntervalMinutes,
                    replaceExisting = false
                )
            }
        }
    }

    private fun clearCachesOnApkUpdate() {
        val pkgInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0)
            }
        }.getOrNull() ?: return

        val currentVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
        val currentUpdateTime = pkgInfo.lastUpdateTime

        val prefs = getSharedPreferences(INSTALL_PREFS, Context.MODE_PRIVATE)
        val prevVersionCode = prefs.getLong(KEY_VERSION_CODE, -1L)
        val prevUpdateTime = prefs.getLong(KEY_UPDATE_TIME, -1L)

        if (prevVersionCode != currentVersionCode || prevUpdateTime != currentUpdateTime) {
            deleteChildren(cacheDir)
            cacheDir.mkdirs()
            externalCacheDir?.let { deleteChildren(it) }

            prefs.edit()
                .putLong(KEY_VERSION_CODE, currentVersionCode)
                .putLong(KEY_UPDATE_TIME, currentUpdateTime)
                .apply()

            appScope.launch {
                runCatching {
                    FlussoDatabase.getInstance(applicationContext).articleContentDao().clearAll()
                }
            }
        }
    }

    private fun deleteChildren(dir: File) {
        if (!dir.exists()) return
        dir.listFiles()?.forEach { child ->
            runCatching { child.deleteRecursively() }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { FlussoHttpClient.okHttp }
                    )
                )
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache").toOkioPath())
                    .maxSizeBytes(120L * 1024 * 1024)
                    .build()
            }
            .build()
    }

    private companion object {
        const val INSTALL_PREFS = "flusso2_install_state"
        const val KEY_VERSION_CODE = "installed_version_code"
        const val KEY_UPDATE_TIME = "installed_last_update_time"
    }
}
