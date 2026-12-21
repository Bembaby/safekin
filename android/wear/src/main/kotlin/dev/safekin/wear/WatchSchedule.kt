package dev.safekin.wear

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

internal const val DELIVERY_ATTEMPTS = 4
private const val WORK = "send-marks-v1"

internal interface DeliverySchedule {
    fun enqueue(fresh: Boolean)

    fun cancel()
}

internal class WatchSchedule(context: Context) : DeliverySchedule {
    private val manager = WorkManager.getInstance(context)

    override fun enqueue(fresh: Boolean) {
        val task = OneTimeWorkRequestBuilder<DeliveryWorker>()
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()
        val policy = if (fresh) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        manager.enqueueUniqueWork(WORK, policy, task)
    }

    override fun cancel() {
        manager.cancelUniqueWork(WORK)
    }
}
