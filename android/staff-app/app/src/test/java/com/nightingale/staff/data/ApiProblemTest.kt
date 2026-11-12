package com.nightingale.staff.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ApiProblemTest {
    @Test fun parsesProblemDetailCodeSeparatelyFromMessage() {
        val p = parseApiProblem(409, """{"detail":"삭제된 음성입니다.","code":"CHARTING_AUDIO_DELETED"}""")

        assertEquals("CHARTING_AUDIO_DELETED", p.errorCode)
        assertEquals("삭제된 음성입니다. (CHARTING_AUDIO_DELETED)", p.message)
    }

    @Test fun fallsBackForNonProblemResponse() {
        val p = parseApiProblem(502, "bad gateway")

        assertNull(p.errorCode)
        assertEquals("HTTP 502: bad gateway", p.message)
    }
}
