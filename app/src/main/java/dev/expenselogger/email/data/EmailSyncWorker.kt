package dev.expenselogger.email.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * Periodic & on-demand background email sync worker powered by AndroidX WorkManager.
 *
 * Delegates all IMAP access to [LedgerRepository.syncAll] (strictly READ_ONLY + BODY.PEEK[]).
 * Never logs credentials, raw email bodies, or PII, and returns only numeric counts in output data.
 */
class EmailSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val summary = LedgerRepository.syncAll(applicationContext)
        val output = workDataOf(
            KEY_SYNCED_ACCOUNTS to summary.accountsSynced,
            KEY_NEW_EMAILS to summary.newEmailsCached,
            KEY_UID_VALIDITY_RESETS to summary.uidValidityResets,
            KEY_ERROR_COUNT to summary.errors.size,
        )
        return if (summary.hasTransientError && summary.accountsSynced == 0 && runAttemptCount < MAX_RETRY_ATTEMPTS) {
            Result.retry()
        } else {
            Result.success(output)
        }
    }

    companion object {
        const val WORK_NAME_PERIODIC = "email_periodic_sync"
        const val WORK_NAME_ONETIME = "email_manual_sync"

        const val KEY_SYNCED_ACCOUNTS = "synced_accounts"
        const val KEY_NEW_EMAILS = "new_emails"
        const val KEY_UID_VALIDITY_RESETS = "uid_validity_resets"
        const val KEY_ERROR_COUNT = "error_count"

        private const val MAX_RETRY_ATTEMPTS = 3

        fun schedulePeriodic(
            context: Context,
            intervalHours: Int = Prefs(context).syncIntervalHours,
            wifiOnly: Boolean = Prefs(context).syncOnWifiOnly,
        ) {
            val hours = intervalHours.coerceIn(1, 24).toLong()
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<EmailSyncWorker>(hours, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                WORK_NAME_PERIODIC,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun enqueueNow(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<EmailSyncWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                WORK_NAME_ONETIME,
                ExistingWorkPolicy.KEEP,
                request,
            )
        }

        fun cancelPeriodic(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME_PERIODIC)
        }
    }
}
