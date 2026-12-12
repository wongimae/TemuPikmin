package com.example.temupikmin.service

import com.example.temupikmin.uiText
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.temupikmin.R
import com.example.temupikmin.data.AppDatabase
import com.example.temupikmin.data.CloudCheckInSettings
import com.example.temupikmin.data.GpsCheckIn
import com.example.temupikmin.data.LocationPoint
import com.example.temupikmin.data.TrackingPreferences
import com.example.temupikmin.work.GpsCheckInUploadWorker
import com.google.android.gms.location.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

class LocationTrackingService : Service() {

    private lateinit var fusedClient: FusedLocationProviderClient
    private val trackingPreferences by lazy { TrackingPreferences.open(this) }
    private val serviceScope = CoroutineScope(Dispatchers.IO)
    private var checkInJob: Job? = null
    private var latestCheckIn: Pair<String, LocationPoint>? = null
    private val intervalListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == TrackingPreferences.INTERVAL_SECONDS_KEY) requestLocationUpdates()
    }
    private val locationListener = LocationListener { location ->
        val point = LocationPoint(
            timestamp = System.currentTimeMillis(),
            latitude = location.latitude,
            longitude = location.longitude
        )
        if (checkInJob?.isActive == true) {
            latestCheckIn = CloudCheckInSettings.readCode(this)?.let { code -> code to point }
        }
        serviceScope.launch {
            AppDatabase.getInstance(applicationContext).locationPointDao().insert(point)
        }
    }

    companion object {
        const val CHANNEL_ID = "location_tracking_channel"
        const val NOTIFICATION_ID = 2000
        const val ACTION_START = "START_TRACKING"
        const val ACTION_STOP = "STOP_TRACKING"

        fun start(context: Context) {
            val intent = Intent(context, LocationTrackingService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LocationTrackingService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    override fun onCreate() {
        super.onCreate()
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTracking()
                return START_NOT_STICKY
            }
            else -> startTracking()
        }
        return START_STICKY
    }

    private fun startTracking() {
        createNotificationChannel()
        val notification = buildNotification()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        trackingPreferences.registerOnSharedPreferenceChangeListener(intervalListener)
        requestLocationUpdates()
        startCloudCheckIns()
    }

    private fun startCloudCheckIns() {
        if (!CloudCheckInSettings.isAvailable || checkInJob?.isActive == true) return
        checkInJob = serviceScope.launch(Dispatchers.Main) {
            while (isActive) {
                delay(5 * 60 * 1_000L)
                val sample = latestCheckIn
                latestCheckIn = null
                val (code, point) = sample ?: continue
                if (code != CloudCheckInSettings.readCode(this@LocationTrackingService)) continue

                val context = applicationContext
                // Let an already selected sample finish saving if tracking stops during the insert.
                serviceScope.launch {
                    AppDatabase.getInstance(context).gpsCheckInDao().insert(
                        GpsCheckIn(
                            id = UUID.randomUUID().toString(),
                            participant = CloudCheckInSettings.participantKey(code),
                            timestamp = point.timestamp,
                            latitude = point.latitude,
                            longitude = point.longitude
                        )
                    )
                    GpsCheckInUploadWorker.enqueue(context)
                }
            }
        }
    }

    private fun requestLocationUpdates() {
        val intervalMillis = TrackingPreferences.readIntervalSeconds(trackingPreferences) * 1000L
        val request = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, intervalMillis)
            .setMinUpdateIntervalMillis(intervalMillis)
            .setMaxUpdateAgeMillis(0L)
            .build()

        // A new request for the same listener replaces the previous request.
        fusedClient.requestLocationUpdates(request, ContextCompat.getMainExecutor(this), locationListener)
    }

    private fun stopTracking() {
        removeLocationUpdates()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(this@LocationTrackingService.uiText(R.string.msg_55_tracking_your_path))
            .setContentText(this@LocationTrackingService.uiText(R.string.msg_56_gps_tracking_is_active))
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, this@LocationTrackingService.uiText(R.string.msg_57_location_tracking), NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        removeLocationUpdates()
        super.onDestroy()
    }

    private fun removeLocationUpdates() {
        checkInJob?.cancel()
        checkInJob = null
        latestCheckIn = null
        trackingPreferences.unregisterOnSharedPreferenceChangeListener(intervalListener)
        fusedClient.removeLocationUpdates(locationListener)
    }
}
