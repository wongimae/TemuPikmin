package com.example.temupikmin.data

import android.content.Context
import com.example.temupikmin.BuildConfig
import java.security.MessageDigest

internal object CloudCheckInSettings {
    val isAvailable: Boolean get() = BuildConfig.CLOUD_CHECK_IN_URL.isNotEmpty()

    private val codePattern = Regex("[0-9a-f]{64}")

    fun isValidCode(code: String): Boolean = codePattern.matches(code)

    fun readCode(context: Context): String? =
        if (isAvailable) preferences(context).getString("participant_code", null) else null

    fun setCode(context: Context, code: String?) {
        require(code == null || isValidCode(code))
        preferences(context).edit().putString("participant_code", code).apply()
    }

    fun participantKey(code: String): String =
        MessageDigest.getInstance("SHA-256").digest(code.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun preferences(context: Context) =
        context.getSharedPreferences("cloud_check_ins", Context.MODE_PRIVATE)
}
