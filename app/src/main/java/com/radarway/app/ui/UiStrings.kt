package com.radarway.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Locale

/**
 * UI language choice (Settings › Interface language). [SYSTEM] follows the device locale:
 * a French phone gets the French UI, anything else English.
 */
enum class UiLanguage(val code: String, val label: String) {
    SYSTEM("system", "System"),
    ENGLISH("en", "English"),
    FRENCH("fr", "Français");

    companion object {
        /** Unknown, blank or null codes fall back to [SYSTEM]. */
        fun fromCode(raw: String?): UiLanguage =
            entries.firstOrNull { it.code == raw?.trim()?.lowercase() } ?: SYSTEM
    }
}

/**
 * Tiny in-app localisation helper: every call site carries its English and French text next to
 * each other, so there is no key table to keep in sync:
 *
 * ```
 * Text(s.t("Settings", "Réglages"))
 * ```
 *
 * Composable code reads [LocalUiStrings]; non-composable code (engine, services, notifications)
 * uses [UiText.t] backed by [UiText.languageCode], written by the app root with the resolved
 * language of the current setting.
 */
class UiStrings(val language: String) {
    /** [fr] when the UI language is French, [en] otherwise. */
    fun t(en: String, fr: String): String = if (language == "fr") fr else en
}

val LocalUiStrings = staticCompositionLocalOf { UiStrings("en") }

/** Resolved-language helpers shared by Compose (via [LocalUiStrings]) and plain code ([t]). */
object UiText {
    /** Resolved code ("en" or "fr"), written by the app root when the setting changes. */
    @Volatile
    var languageCode: String = "en"

    /** Resolves the setting ([UiLanguage.code]) against the device language to "en" or "fr". */
    fun resolve(setting: String, deviceLanguage: String = Locale.getDefault().language): String =
        when (UiLanguage.fromCode(setting)) {
            UiLanguage.ENGLISH -> "en"
            UiLanguage.FRENCH -> "fr"
            UiLanguage.SYSTEM ->
                if (deviceLanguage.lowercase(Locale.ROOT).startsWith("fr")) "fr" else "en"
        }

    /** [fr] when the app UI is French, [en] otherwise — for non-composable strings. */
    fun t(en: String, fr: String): String = if (languageCode == "fr") fr else en

    /** [fr] when [languageCode] is French, [en] otherwise. */
    fun t(languageCode: String, en: String, fr: String): String = if (languageCode == "fr") fr else en
}
