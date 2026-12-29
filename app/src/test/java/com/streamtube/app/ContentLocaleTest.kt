package com.streamtube.app

import com.streamtube.app.data.innertube.ContentLocaleState
import com.streamtube.app.data.model.PagedResult
import com.streamtube.app.ui.Pager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.schabi.newpipe.extractor.Page

@OptIn(ExperimentalCoroutinesApi::class)
class ContentLocaleTest {
    @Test fun localeSnapshotChangesEvenAfterReturningToPreviousRegion() {
        val state = ContentLocaleState()
        val us = state.current
        state.update("en", "GB", false)
        val uk = state.current
        assertEquals("GB", uk.region)
        assertEquals("en", uk.language)
        state.update("hi", "IN", true)
        val india = state.current
        assertEquals("IN", india.region)
        assertTrue(india.restricted)
        state.update("en", "US", false)
        assertTrue(state.current.revision > us.revision)
        assertEquals("US", state.current.region)
        val same = state.current
        state.update("en", "US", false)
        assertSame(same, state.current)
    }

    @Test fun localeInvalidationRemovesOldItemsAndContinuationEvenWhenOffline() = runTest {
        var calls = 0
        val pager = Pager(
            this,
            first = { if (++calls == 1) PagedResult(listOf("old-US"), Page("old-page")) else throw java.io.IOException("offline") },
            more = { PagedResult(listOf("old-US-more"), null) },
        )
        pager.load()
        advanceUntilIdle()
        assertEquals(listOf("old-US"), pager.state.value.items)
        pager.invalidateAndLoad()
        assertTrue(pager.state.value.items.isEmpty())
        advanceUntilIdle()
        pager.loadMore()
        advanceUntilIdle()
        assertTrue(pager.state.value.items.isEmpty())
        assertNotNull(pager.state.value.error)
    }

    @Test fun lateCancelledPageCannotReplaceNewRegion() = runTest {
        var calls = 0
        val late = CompletableDeferred<Unit>()
        val pager = Pager(
            this,
            first = {
                if (++calls == 1) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { late.await() }
                    PagedResult(listOf("old-US"), null)
                } else PagedResult(listOf("new-IN"), null)
            },
            more = { PagedResult(emptyList(), null) },
        )
        pager.load()
        runCurrent()
        pager.invalidateAndLoad()
        runCurrent()
        late.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("new-IN"), pager.state.value.items)
    }
}
