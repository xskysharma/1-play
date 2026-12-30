package com.streamtube.app

import org.junit.Assert.assertEquals
import org.junit.Test

class CrashLogTest {
    @Test fun oldReportPreservesVersionAndTrace() {
        val details = "\nThread: main\nIllegalStateException: BBM-Tube"
        assertEquals("1-play 3.0.10$details", CrashLog.brandedReport("BBM-Tube 3.0.10$details", "1-play"))
        assertEquals("1-play Android TV 3.0.10$details", CrashLog.brandedReport("BBM-Tube 3.0.10$details", "1-play Android TV"))
    }

    @Test fun currentReportAndTraceAreUnchanged() {
        val report = "1-play 3.0.11\nIllegalStateException: BBM-Tube"
        assertEquals(report, CrashLog.brandedReport(report, "1-play"))
    }
}
