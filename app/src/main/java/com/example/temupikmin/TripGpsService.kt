package com.example.temupikmin

import android.app.*
import android.content.Context
import android.content.Intent
import android.location.Location
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.*
import org.json.JSONObject

/** Stores distance and covered time per planned leg. Coordinates stay in memory. */
class TripGpsService : Service() {
    private var tripId: String? = null
    private var previous: Location? = null
    private val client by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val listener = LocationListener { fix -> accept(fix) }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val diary = getSharedPreferences("trip_diary", Context.MODE_PRIVATE)
        val id = diary.getString("active", null)
        if (id == null || !JSONObject(diary.getString(id, "{}")!!).optBoolean("gps")) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (tripId != id) previous = null
        tripId = id
        val manager = getSystemService(NotificationManager::class.java)
        val title = uiText(R.string.gps_use)
        if (Build.VERSION.SDK_INT >= 26) manager?.createNotificationChannel(
            NotificationChannel("trip_gps", title, NotificationManager.IMPORTANCE_LOW))
        try {
            startForeground(2051, NotificationCompat.Builder(this, "trip_gps").setContentTitle(title)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation).setOngoing(true).build())
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 10000L)
                .setMaxUpdateAgeMillis(0L).build()
            client.requestLocationUpdates(request, ContextCompat.getMainExecutor(this), listener)
                .addOnFailureListener { stopSelf() }
        } catch (error: SecurityException) { stopSelf() }
        return START_STICKY
    }

    private fun accept(fix: Location) {
        val diary = getSharedPreferences("trip_diary", Context.MODE_PRIVATE)
        val id = tripId ?: return
        if (diary.getString("active", null) != id) return
        val trip = JSONObject(diary.getString(id, "{}")!!)
        if (trip.has("stopped") || !fix.hasAccuracy() || fix.accuracy > 30f) return
        val start = trip.getLong("started")
        if (fix.time < start) return
        val last = previous
        if (last == null) { previous = fix; return }
        val dt = (fix.elapsedRealtimeNanos - last.elapsedRealtimeNanos) / 1000000L
        if (dt <= 0) return
        if (dt > 60000) { previous = fix; return }
        val distance = last.distanceTo(fix).toDouble()
        if (distance > 55 * dt / 1000.0) return
        val noise = maxOf(5.0, (last.accuracy + fix.accuracy) / 2.0)
        val legs = trip.getJSONArray("legs")
        for (i in 0 until legs.length()) {
            val leg = legs.getJSONObject(i)
            val from = maxOf(last.time, start + leg.getLong("start"))
            val until = if (i == legs.length() - 1) fix.time else minOf(fix.time, start + leg.getLong("end"))
            val span = (until - from).coerceIn(0L, dt)
            if (span == 0L) continue
            leg.put("covered", leg.optLong("covered") + span)
            if (distance > noise) leg.put("observed", leg.optDouble("observed", 0.0) + distance * span / dt)
        }
        previous = fix
        diary.edit().putString(id, trip.toString()).apply()
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() {
        client.removeLocationUpdates(listener)
        super.onDestroy()
    }
}
