package com.streamtube.app.data.captions

import com.streamtube.app.data.model.CaptionTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

data class TranslationState(
    val videoId: String? = null,
    val target: String? = null,
    val cues: List<Cue> = emptyList(),
    val status: String? = null,
    val error: String? = null,
)

/** Original caption tracks remain available. No proprietary SDK or model download in this build. */
@Suppress("UNUSED_PARAMETER")
class CaptionTranslator(scope: CoroutineScope) {
    private val stateFlow = MutableStateFlow(TranslationState())
    val state: StateFlow<TranslationState> = stateFlow.asStateFlow()

    fun start(videoId: String, track: CaptionTrack, target: String, positionMs: () -> Long) {
        // Never substitute the original transcript and call it a translation.
        stateFlow.value = TranslationState(videoId = videoId, error = UNAVAILABLE)
    }

    fun stop() { stateFlow.value = TranslationState() }

    companion object {
        const val UNAVAILABLE = "Caption translation is not available in the F-Droid edition."
        fun languages(): List<Pair<String, String>> = emptyList()
        fun languageName(code: String): String =
            Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault()).replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }
}
