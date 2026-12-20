package com.flusso.app.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.flusso.app.data.db.FlussoDatabase
import com.flusso.app.data.model.SettingsEntity
import com.flusso.app.util.FeedNotificationManager
import com.flusso.app.util.FlussoLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                FeedNotificationManager.ensureChannel(appContext)
                val settings = FlussoDatabase.getInstance(appContext).settingsDao().getSettings()
                    ?: SettingsEntity()
                BackgroundSyncScheduler.schedule(
                    context = appContext,
                    intervalMinutes = settings.refreshIntervalMinutes,
                    replaceExisting = false
                )
                FlussoLogger.info("BootReceiver", "Rescheduled background sync (${settings.refreshIntervalMinutes} min) after $action")
            } catch (e: Exception) {
                FlussoLogger.error("BootReceiver", "Failed to reschedule sync: ${e.message}")
            } finally {
                pendingResult.finish()
            }
        }
    }
}
