package com.nightingale.staff.record

import com.nightingale.speech.Merge
import com.nightingale.speech.Segment
import com.nightingale.staff.data.TranscriptionResponse
import com.nightingale.staff.data.TranscriptionSegment
import com.nightingale.staff.data.TranscriptionWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerSttSegmentsTest {
    private fun w(s: Double, e: Double, t: String) = TranscriptionWord(s, e, t)

    @Test
    fun wordsBecomeTokensAndSplitBySpeaker() {
        val r = TranscriptionResponse(
            "whisper-1", 6.0,
            listOf(TranscriptionSegment(0.0, 4.0, "어디 아프세요? 머리가 아파요", listOf(w(0.0, 0.5, "어디"), w(0.6, 1.5, "아프세요?"), w(2.0, 2.8, "머리가"), w(2.9, 3.9, "아파요")))),
        )
        val segs = r.toSegments(audioSec = 6.0, declaredMs = 6000)
        assertEquals(4, segs[0].tokens.size)
        assertEquals("▁어디", segs[0].tokens[0].piece)

        val diar = listOf(Segment(0.0, 1.8, "", 0), Segment(1.9, 4.0, "", 1))
        val merged = Merge.attachClusters(segs, diar)
        assertEquals(listOf("어디 아프세요?", "머리가 아파요"), merged.map { it.text })
        assertEquals(listOf(0, 1), merged.map { it.cluster })
    }

    @Test
    fun clampsToDeclaredDurationAndDropsPastEnd() {
        val r = TranscriptionResponse(
            "whisper-1", null,
            listOf(TranscriptionSegment(1.0, 5.5, "네", null), TranscriptionSegment(5.2, 6.0, "끝", null), TranscriptionSegment(2.0, 3.0, " ", null)),
        )
        val segs = r.toSegments(audioSec = 5.3, declaredMs = 5000)
        assertEquals(1, segs.size)
        assertTrue(segs[0].end < 5.0)
        assertTrue(segs[0].tokens.isEmpty())
    }
}
