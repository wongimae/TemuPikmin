package com.example.temupikmin.data

import android.content.Context
import android.content.SharedPreferences

internal object TrackingPreferences {
    private const val FILE_NAME = "tracking_preferences"
    private const val DEFAULT_INTERVAL_SECONDS = 15
    const val INTERVAL_SECONDS_KEY = "recording_interval_seconds"
    val intervalRange = 1..3600

    fun open(context: Context): SharedPreferences =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    fun readIntervalSeconds(preferences: SharedPreferences): Int =
        preferences.getInt(INTERVAL_SECONDS_KEY, DEFAULT_INTERVAL_SECONDS)

    fun saveIntervalSeconds(preferences: SharedPreferences, seconds: Int) {
        require(seconds in intervalRange)
        preferences.edit().putInt(INTERVAL_SECONDS_KEY, seconds).apply()
    }
}
