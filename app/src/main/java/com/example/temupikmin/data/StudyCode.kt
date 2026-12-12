package com.example.temupikmin.data

import android.content.Context

/**
 * The participant's study code, kept on the device so it is entered once.
 * Separate from cloud GPS sharing: pausing GPS sharing does not sign the
 * participant out of the trip planner or leaderboard. Excluded from backup and
 * device transfer by the app's backup rules (all shared preferences).
 */
internal object StudyCode {
    private const val PREFS = "study_participant"
    private const val KEY = "participant_code"

    fun read(context: Context): String? {
        val prefs = prefs(context)
        // An empty value means the code was rejected or removed: ask again rather
        // than falling back to the cloud code, which may be the rejected one.
        if (prefs.contains(KEY)) return prefs.getString(KEY, null)?.takeIf { it.isNotEmpty() }
        // Reuse a code already entered for cloud GPS check-ins.
        val cloud = CloudCheckInSettings.readCode(context) ?: return null
        save(context, cloud)
        return cloud
    }

    fun save(context: Context, code: String) {
        require(CloudCheckInSettings.isValidCode(code))
        prefs(context).edit().putString(KEY, code).apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().putString(KEY, "").apply()
    }

    /** Pseudonymous key: hex SHA-256 of the code, equal to encode(code_hash, 'hex') on the server. */
    fun participantKey(context: Context): String? = read(context)?.let(CloudCheckInSettings::participantKey)

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
