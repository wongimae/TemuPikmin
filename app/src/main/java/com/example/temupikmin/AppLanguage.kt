package com.example.temupikmin

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.mutableStateOf
import java.util.Locale

private val languages = linkedMapOf("en" to "English", "zh-Hans" to "简体中文", "ms" to "Bahasa Melayu", "ta" to "தமிழ்")
private val selection = mutableStateOf<String?>(null)
private fun Context.languageTag() = selection.value ?: getSharedPreferences("display", Context.MODE_PRIVATE)
    .getString("language", "en") ?: "en"

fun Context.uiText(id: Int, vararg args: Any): String {
    val config = Configuration(resources.configuration)
    config.setLocale(Locale.forLanguageTag(languageTag()))
    return createConfigurationContext(config).resources.getString(id, *args)
}

fun Activity.chooseLanguage(onChanged: () -> Unit = {}) {
    val tags = languages.keys.toList()
    AlertDialog.Builder(this).setTitle(uiText(R.string.msg_62_language))
        .setSingleChoiceItems(languages.values.toTypedArray(), tags.indexOf(languageTag())) { dialog, index ->
            val tag = tags[index]
            getSharedPreferences("display", Context.MODE_PRIVATE).edit().putString("language", tag).apply()
            selection.value = tag
            dialog.dismiss()
            onChanged()
        }.show()
}
