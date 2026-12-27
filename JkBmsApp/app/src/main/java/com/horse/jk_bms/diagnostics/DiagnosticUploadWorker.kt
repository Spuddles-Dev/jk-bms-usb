package com.horse.jk_bms.diagnostics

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
import com.horse.jk_bms.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

class DiagnosticUploadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!Diagnostics.enabled.value || !Diagnostics.remoteConfigured) return@withContext Result.success()
        val journal = Diagnostics.journal() ?: return@withContext Result.retry()
        try {
            val delivery = DiagnosticDelivery(journal, ::post)
            repeat(16) {
                if (!Diagnostics.enabled.value) return@withContext Result.success()
                if (!delivery.uploadBatch()) return@withContext Result.retry()
                if (journal.batch().isEmpty()) return@withContext Result.success()
            }
            Result.retry()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun post(body: String): DiagnosticResponse {
        val url = URL(BuildConfig.DIAGNOSTICS_URL)
        require(url.protocol == "https" && url.userInfo == null)
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.sslSocketFactory = DiagnosticTls.socketFactory(applicationContext)
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 10000
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Authorization", "Bearer ${BuildConfig.DIAGNOSTICS_WRITE_TOKEN}")
            val bytes = body.toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            if (status != 202) return DiagnosticResponse(status, "")
            val response = connection.inputStream.use { stream ->
                val buffer = ByteArray(8193)
                var size = 0
                while (size < buffer.size) {
                    val count = stream.read(buffer, size, buffer.size - size)
                    if (count < 0) break
                    size += count
                }
                require(size <= 8192)
                String(buffer, 0, size, Charsets.UTF_8)
            }
            return DiagnosticResponse(status, response)
        } finally { connection.disconnect() }
    }

    companion object {
        private const val IMMEDIATE = "diagnostics-upload"
        private const val PERIODIC = "diagnostics-periodic"
        private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun enqueue(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(IMMEDIATE, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<DiagnosticUploadWorker>().setConstraints(constraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build())
        }

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<DiagnosticUploadWorker>(15, TimeUnit.MINUTES).setConstraints(constraints).build())
            enqueue(context)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(IMMEDIATE)
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
        }
    }
}
