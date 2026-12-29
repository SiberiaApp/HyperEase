package com.melox.player.ui.locale

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

enum class AppLanguage(val languageTag: String) {
    FOLLOW_SYSTEM(""),
    SIMPLIFIED_CHINESE("zh-CN"),
    TRADITIONAL_CHINESE("zh-Hant"),
    ENGLISH("en"),
    JAPANESE("ja"),
    VIETNAMESE("vi"),
}

fun currentAppLanguage(context: Context): AppLanguage = AppLanguage.SIMPLIFIED_CHINESE

/** The UI currently ships Simplified Chinese only; ignore any legacy language preference. */
fun setAppLanguage(context: Context, language: AppLanguage) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.getSystemService(LocaleManager::class.java).applicationLocales =
            LocaleList.forLanguageTags(AppLanguage.SIMPLIFIED_CHINESE.languageTag)
    } else {
        AppCompatDelegate.setApplicationLocales(
            LocaleListCompat.forLanguageTags(AppLanguage.SIMPLIFIED_CHINESE.languageTag),
        )
    }
}
