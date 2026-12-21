package dev.safekin.phone

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.safekin.data.HistoryRepository
import dev.safekin.domain.Access
import dev.safekin.domain.LocalHistory
import dev.safekin.domain.LocalProfile
import dev.safekin.domain.RefreshStatus
import java.time.Clock
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException

@HiltAndroidApp
class SafeKin : Application() {
    @Inject lateinit var history: LocalHistory

    @Inject lateinit var companion: PhoneCompanion

    override fun onCreate() {
        super.onCreate()
        companion.start()
    }
}

interface PhoneCompanion {
    fun start() {}

    suspend fun remove() {}
}

val Context.displayStore by preferencesDataStore(name = "display")

@Module
@InstallIn(SingletonComponent::class)
object Bindings {
    @Provides
    @Singleton
    fun companion(@ApplicationContext context: Context, history: LocalHistory): PhoneCompanion =
        platformCompanion(context, history)

    @Provides @Singleton
    fun clock(): Clock = environmentClock()

    @Provides
    @Singleton
    fun history(@ApplicationContext context: Context, clock: Clock): LocalHistory =
        HistoryRepository(context, clock, environmentPort(context))
}

internal fun LocalProfile.permitsBackground(access: Access) = background &&
    access.available &&
    access.backgroundSupported &&
    access.background &&
    (!history || (access.historySupported && access.history)) &&
    imports.any { it in access.granted }

class Jobs @Inject constructor(@ApplicationContext private val context: Context) {
    fun schedule(profile: LocalProfile, synthetic: Boolean, access: Access) {
        val work = WorkManager.getInstance(context)
        val enabled = !synthetic && profile.permitsBackground(access)
        schedule(work, "refresh", 30, enabled)
        schedule(work, "repair", 1440, enabled)
        schedule(work, "cleanup", 1440, !synthetic && profile.onboarded)
    }

    private fun schedule(manager: WorkManager, name: String, minutes: Long, enabled: Boolean) {
        if (!enabled) {
            manager.cancelUniqueWork(name)
            return
        }
        val task =
            PeriodicWorkRequestBuilder<LocalWorker>(minutes, TimeUnit.MINUTES)
                .setInputData(workDataOf("task" to name))
                // The foreground action just imported or opened the store. Avoid immediately
                // repeating it twice and keep retention independent of import constraints.
                .setInitialDelay(minutes, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiresBatteryNotLow(name != "cleanup")
                        .setRequiresStorageNotLow(name != "cleanup")
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
                .build()
        manager.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.KEEP, task)
    }
}

class LocalWorker(app: Context, args: WorkerParameters) : CoroutineWorker(app, args) {
    override suspend fun doWork(): Result {
        val repo = (applicationContext as SafeKin).history
        val job = inputData.getString("task")
        if (repo.synthetic || job !in setOf("cleanup", "refresh", "repair")) return Result.failure()
        return try {
            if (job == "cleanup") {
                repo.cleanup()
            } else {
                val p = repo.profile()
                if (!p.background || !p.permitsBackground(repo.access())) return Result.success()
                val statuses = repo.refresh(background = true, reconcile = job == "repair")
                if (statuses.values.any { it == RefreshStatus.FAILED } && runAttemptCount < 3) {
                    return Result.retry()
                }
            }
            Result.success()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}
