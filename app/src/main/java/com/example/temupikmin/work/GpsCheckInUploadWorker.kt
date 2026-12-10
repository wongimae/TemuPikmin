package com.example.temupikmin.work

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
import com.example.temupikmin.BuildConfig
import com.example.temupikmin.data.AppDatabase
import com.example.temupikmin.data.CloudCheckInSettings
import com.example.temupikmin.data.GpsCheckIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

class GpsCheckInUploadWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val code = CloudCheckInSettings.readCode(applicationContext) ?: return Result.success()
        val dao = AppDatabase.getInstance(applicationContext).gpsCheckInDao()
        val participant = CloudCheckInSettings.participantKey(code)

        while (CloudCheckInSettings.readCode(applicationContext) == code) {
            val pending = dao.pending(participant)
            if (pending.isEmpty()) return Result.success()

            val response = try {
                withContext(Dispatchers.IO) {
                    if (CloudCheckInSettings.readCode(applicationContext) != code) {
                        return@withContext null
                    }
                    upload(code, pending)
                }
            } catch (_: IOException) {
                return Result.retry()
            }

            when (response) {
                HttpURLConnection.HTTP_NO_CONTENT -> dao.acknowledge(pending.map { it.id })
                408, 429, in 500..599 -> return Result.retry()
                // A rejected code or request remains queued while configuration is corrected.
                else -> return Result.success()
            }
        }
        return Result.success()
    }

    private fun upload(code: String, pending: List<GpsCheckIn>): Int {
        val checkIns = JSONArray()
        for (checkIn in pending) {
            checkIns.put(JSONObject()
                .put("id", checkIn.id)
                .put("timestamp_ms", checkIn.timestamp)
                .put("latitude", checkIn.latitude)
                .put("longitude", checkIn.longitude))
        }
        val body = JSONObject().put("check_ins", checkIns).toString().toByteArray(Charsets.UTF_8)
        val connection = URL(BuildConfig.CLOUD_CHECK_IN_URL).openConnection() as HttpsURLConnection
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $code")
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            return connection.responseCode
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val IMMEDIATE = "gps_check_in_upload"
        private const val PERIODIC = "gps_check_in_upload_retry"
        private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<GpsCheckInUploadWorker>().setConstraints(network).build()
            WorkManager.getInstance(context).enqueueUniqueWork(IMMEDIATE, ExistingWorkPolicy.KEEP, request)
        }

        fun scheduleRetry(context: Context) {
            val request = PeriodicWorkRequestBuilder<GpsCheckInUploadWorker>(15, TimeUnit.MINUTES)
                .setInitialDelay(15, TimeUnit.MINUTES)
                .setConstraints(network)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request
            )
        }

        fun pause(context: Context) {
            val work = WorkManager.getInstance(context)
            work.cancelUniqueWork(IMMEDIATE)
            work.cancelUniqueWork(PERIODIC)
        }
    }
}
