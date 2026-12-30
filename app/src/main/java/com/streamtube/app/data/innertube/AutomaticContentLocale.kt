package com.streamtube.app.data.innertube

import android.content.Context
import android.content.res.Resources
import android.telephony.TelephonyManager
import java.util.Locale

/** Region comes only from network country (when Android exposes it) or the device's
 * locale. No GPS, location permission, IP lookup or other third-party request. */
internal object AutomaticContentLocale {
    private val countries = Locale.getISOCountries().toHashSet()
    private val languages = Locale.getISOLanguages().toHashSet()

    fun resolve(locale: Locale, networkCountry: String?): Pair<String, String> {
        fun country(code: String?) = code?.uppercase(Locale.ROOT)?.takeIf { it in countries }
        val region = country(networkCountry) ?: country(locale.country) ?: "US"
        val base = when (locale.language.lowercase(Locale.ROOT)) {
            "he" -> "iw"
            "in" -> "id"
            "nb", "nn" -> "no"
            else -> locale.language.lowercase(Locale.ROOT)
        }
        val language = when {
            base == "zh" -> if (locale.script == "Hant" || locale.country in listOf("TW", "HK", "MO")) "zh-TW" else "zh-CN"
            base in languages || base in setOf("iw", "fil", "no") -> base
            else -> "en"
        }
        return language to region
    }

    fun from(context: Context): Pair<String, String> {
        val locale = Resources.getSystem().configuration.locales[0] ?: Locale.getDefault()
        val network = runCatching { context.getSystemService(TelephonyManager::class.java)?.networkCountryIso }.getOrNull()
        return resolve(locale, network)
    }
}
