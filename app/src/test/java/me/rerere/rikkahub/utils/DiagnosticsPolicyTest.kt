package me.rerere.rikkahub.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsPolicyTest {
    @Test
    fun `automatic diagnostics require both switches and a fresh day`() {
        assertTrue(shouldAutoUpload(true, true, "2026-11-30", "2026-12-01"))
        assertFalse("statistics master switch off", shouldAutoUpload(true, false, null, "2026-12-01"))
        assertFalse("diagnostics switch off", shouldAutoUpload(false, true, null, "2026-12-01"))
        assertFalse("already uploaded today", shouldAutoUpload(true, true, "2026-12-01", "2026-12-01"))
    }
}
