package com.nightingale.speech

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.Instant

/** 모듈 출력이 서버 계약(UtteranceDto, Speaker, CaptureCreateRequest.capturedAt)과 같은지. 서버 코드가 바뀌면 깨진다. */
class ContractTest {
    private val charting = File(
        System.getProperty("backend.dir") ?: "../../../backend",
        "src/main/java/com/ssafy/nightingale/charting",
    )

    private fun read(rel: String): String {
        val f = File(charting, rel)
        assumeTrue("$f 없음", f.exists())
        return f.readText()
    }

    @Test
    fun utteranceFieldsMatchServerDto() {
        val fields = Regex("""\b(Speaker|String|Integer|Long|Double)\s+(\w+)\s*[,)]""").findAll(read("dto/UtteranceDto.java"))
            .map { it.groupValues[1] to it.groupValues[2] }.toList()
        assertEquals(
            listOf(
                "Integer" to "sequence", "String" to "speakerLabel", "Speaker" to "speaker", "String" to "text",
                "Long" to "startMs", "Long" to "endMs", "Double" to "confidence",
            ),
            fields,
        )

        val utterance = Utterance(1, "SPEAKER_1", Speaker.NURSE, "어디가 불편하세요?", 0, 1800)
        val json = CaptureResult(Instant.parse("2026-11-03T05:12:30Z"), listOf(utterance), emptyList(), true).toJson()
        val u = JSONObject(json.toString()).getJSONArray("utterances").getJSONObject(0)
        assertEquals(fields.map { it.second }.toSet(), u.keys().asSequence().toSet())
        assertEquals("NURSE", u.get("speaker"))
        assertEquals(1800L, u.getLong("endMs"))
        assert(u.isNull("confidence"))
    }

    @Test
    fun speakerValuesMatchServerEnum() {
        val body = Regex("""enum\s+Speaker\s*\{([^}]*)\}""").find(read("Speaker.java"))!!.groupValues[1]
        assertEquals(Regex("[A-Z_]+").findAll(body).map { it.value }.toList(), Speaker.entries.map { it.name })
    }

    @Test
    fun capturedAtIsUtcInstant() {
        assert(Regex("""Instant\s+capturedAt\b""").containsMatchIn(read("dto/CaptureCreateRequest.java")))
        val json = CaptureResult(Instant.parse("2026-11-03T14:12:30+09:00"), emptyList(), emptyList(), true).toJson()
        assertEquals("2026-11-03T05:12:30Z", json.getString("capturedAt"))
        // 앱 전용 값은 요청에 넣지 않는다
        assertEquals(setOf("capturedAt", "utterances"), json.keys().asSequence().toSet())
    }
}
