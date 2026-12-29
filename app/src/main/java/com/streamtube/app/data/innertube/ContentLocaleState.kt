package com.streamtube.app.data.innertube

/** One immutable snapshot per content setting change, including A -> B -> A. */
data class ContentLocale(val language: String, val region: String, val restricted: Boolean, val revision: Long = 0)

class ContentLocaleState {
    @Volatile var current = ContentLocale("en", "US", false)
        private set

    @Synchronized fun update(language: String, region: String, restricted: Boolean) {
        val before = current
        if (before.language != language || before.region != region || before.restricted != restricted)
            current = ContentLocale(language, region, restricted, before.revision + 1)
    }
}

/** Public-content cache epoch; deliberately separate from legacy account request code. */
internal val contentLocaleState = ContentLocaleState()
