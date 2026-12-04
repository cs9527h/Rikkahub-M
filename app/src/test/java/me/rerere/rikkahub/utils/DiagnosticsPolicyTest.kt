package me.rerere.rikkahub.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsPolicyTest {
    @Test
    fun `manual diagnostics need explicit confirmation and privacy consent`() {
        assertFalse("no tap", canUploadManually(false, true))
        assertFalse("statistics off", canUploadManually(true, false))
        assertTrue(canUploadManually(true, true))
    }

    @Test
    fun `crash counters stop being collected while either switch is off`() {
        assertTrue(shouldRecordCrash(true, true))
        assertFalse("diagnostics switch off", shouldRecordCrash(false, true))
        assertFalse("statistics master switch off", shouldRecordCrash(true, false))
        assertFalse("both off", shouldRecordCrash(false, false))
    }

    @Test
    fun `automatic diagnostics require both switches and a fresh day`() {
        assertTrue(shouldAutoUpload(true, true, "2026-11-30", "2026-12-01"))
        assertFalse("statistics master switch off", shouldAutoUpload(true, false, null, "2026-12-01"))
        assertFalse("diagnostics switch off", shouldAutoUpload(false, true, null, "2026-12-01"))
        assertFalse("already uploaded today", shouldAutoUpload(true, true, "2026-12-01", "2026-12-01"))
    }
}
