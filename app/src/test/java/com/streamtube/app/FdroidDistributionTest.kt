package com.streamtube.app

import androidx.datastore.preferences.core.mutablePreferencesOf
import com.streamtube.app.data.captions.CaptionTranslator
import com.streamtube.app.data.model.CaptionTrack
import com.streamtube.app.data.prefs.AppSettings
import com.streamtube.app.data.prefs.K
import com.streamtube.app.data.prefs.toSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test

class FdroidDistributionTest {
    @Test fun updateDefaultsAndImportedPreferencesRespectDistribution() {
        val defaults = AppSettings()
        val restored = mutablePreferencesOf(
            K.checkUpdates to true, K.updateFetch to "any", K.noticeUpdates to true,
            K.ytdlpAutoUpdate to true, K.ytdlpNightly to true,
        ).toSettings()
        if (BuildConfig.FDROID_BUILD) {
            assertFalse(defaults.checkUpdates); assertFalse(defaults.ytdlpAutoUpdate)
            assertFalse(restored.checkUpdates); assertFalse(restored.noticeUpdates)
            assertFalse(restored.ytdlpAutoUpdate); assertFalse(restored.ytdlpNightly)
            assertEquals("ask", restored.updateFetch); assertEquals("", BuildConfig.UPDATE_REPO)
        } else {
            assertTrue(defaults.checkUpdates); assertTrue(defaults.ytdlpAutoUpdate)
            assertTrue(restored.checkUpdates); assertTrue(restored.noticeUpdates)
            assertTrue(restored.ytdlpAutoUpdate); assertTrue(restored.ytdlpNightly)
            assertEquals("any", restored.updateFetch)
        }
    }

    @Test fun fdroidTranslationDoesNotPretendToTranslate() {
        if (!BuildConfig.FDROID_BUILD) return
        assertTrue(CaptionTranslator.languages().isEmpty())
        val translator = CaptionTranslator(CoroutineScope(Dispatchers.Unconfined))
        translator.start("video", CaptionTrack("https://example.invalid/captions", "en", "English", false, "text/vtt"), "ru") { 0L }
        val state = translator.state.value
        assertNull(state.target)
        assertTrue(state.cues.isEmpty())
        assertTrue(state.error.orEmpty().contains("F-Droid"))
        translator.stop()
        assertNull(translator.state.value.error)
    }
}
