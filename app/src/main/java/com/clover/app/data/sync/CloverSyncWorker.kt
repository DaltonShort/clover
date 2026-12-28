package com.clover.app.data.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.clover.app.CloverApplication
import com.clover.app.data.CloverRepository
import java.util.concurrent.TimeUnit

class CloverSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = (applicationContext as? CloverApplication)?.repository
            ?: CloverRepository(applicationContext)
        val settings = repo.settings.value

        var hadTransientFailure = false

        if (settings.isGitHubSyncConfigured) {
            val res = repo.syncWithGitHubRepo()
            if (res.isFailure) {
                val err = res.exceptionOrNull()
                if (err !is SecurityException && err !is IllegalArgumentException) {
                    hadTransientFailure = true
                }
            }
        }

        val savedAddr = settings.lastPartnerAddress.trim()
        if (savedAddr.isNotBlank()) {
            val colonIdx = savedAddr.lastIndexOf(':')
            if (colonIdx > 0) {
                val host = savedAddr.substring(0, colonIdx).trim()
                val port = savedAddr.substring(colonIdx + 1).trim().toIntOrNull()
                if (host.isNotBlank() && port != null && port in 1..65535) {
                    runCatching { repo.syncWithLanPeer(host, port) }
                }
            }
        }

        return if (hadTransientFailure && runAttemptCount < 3) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "clover_periodic_auto_sync"
        private const val IMMEDIATE_WORK_NAME = "clover_immediate_auto_sync"

        fun schedulePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<CloverSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            runCatching {
                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    PERIODIC_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            }
        }

        fun enqueueImmediatePush(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<CloverSyncWorker>()
                .setConstraints(constraints)
                .build()
            runCatching {
                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                    IMMEDIATE_WORK_NAME,
                    ExistingWorkPolicy.REPLACE,
                    request
                )
            }
        }
    }
}
