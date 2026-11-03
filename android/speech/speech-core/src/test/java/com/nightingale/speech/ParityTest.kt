package com.nightingale.speech

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.time.OffsetDateTime

/** ai/stt-eval/parity 의 공용 테스트 벡터로 PC(Python)와 같은 결과인지 확인한다. */
class ParityTest {
    private val dir = File(System.getProperty("parity.dir") ?: "../../../ai/stt-eval/parity")

    private fun cases(name: String): List<JSONObject> {
        val arr = JSONObject(File(dir, name).readText()).getJSONArray("cases")
        return (0 until arr.length()).map { arr.getJSONObject(it) }
    }

    private fun JSONObject.optCluster(): Int? = if (isNull("cluster") || !has("cluster")) null else getInt("cluster")

    private fun floats(a: JSONArray) = FloatArray(a.length()) { a.getDouble(it).toFloat() }

    private fun segments(arr: JSONArray) = (0 until arr.length()).map {
        val s = arr.getJSONObject(it)
        val toks = s.optJSONArray("tokens")
        Segment(
            s.getDouble("start"), s.getDouble("end"), s.optString("text", ""), s.optCluster(),
            if (toks == null) emptyList() else (0 until toks.length()).map { k ->
                Token(toks.getJSONArray(k).getDouble(0), toks.getJSONArray(k).getString(1))
            },
        )
    }

    @Test
    fun captureCases() {
        val all = cases("capture_cases.json")
        assertTrue(all.size >= 7)
        for (c in all) {
            val name = c.getString("name")
            val segs = segments(c.getJSONArray("segments"))
            val emb = c.optJSONObject("clusterEmbeddings")
            val embeddings = emb?.keys()?.asSequence()?.associate { it.toInt() to floats(emb.getJSONArray(it)) }.orEmpty()
            val nurse = c.optJSONArray("nurseEmbedding")?.let(::floats)
            val role = RoleAssign.assign(
                segs, Mode.valueOf(c.getString("mode")), embeddings, nurse,
                c.optDouble("threshold", RoleAssign.DEFAULT_THRESHOLD),
            )
            val at = OffsetDateTime.parse(c.getString("capturedAt")).toInstant()
            val gap = c.optDouble("mergeGapSec", ToCapture.MERGE_GAP_SEC)
            val expected = c.getJSONObject("expected")

            if (expected.has("error")) {
                assertEquals("NoSpeechDetected", expected.getString("error"))
                try {
                    ToCapture.convert(segs, role, at, true, gap)
                    fail("$name: NoSpeechDetected 가 나야 한다")
                } catch (_: NoSpeechDetectedException) {
                }
                continue
            }
            val result = ToCapture.convert(segs, role, at, true, gap)
            assertEquals(name, expected.getString("method"), role.method.name.lowercase())
            assertEquals(name, expected.getJSONObject("capture").toString(), result.toJson().toString())
            val low = expected.getJSONArray("lowConfidenceSpeakerIndexes")
            assertEquals(name, (0 until low.length()).map(low::getInt), result.lowConfidenceSpeakerIndexes)
        }
    }

    @Test
    fun mergeCases() {
        for (c in cases("merge_cases.json")) {
            val got = Merge.attachClusters(segments(c.getJSONArray("stt")), segments(c.getJSONArray("diar")))
            val exp = c.getJSONArray("expected")
            assertEquals(c.getString("name"), exp.length(), got.size)
            for (i in got.indices) {
                val e = exp.getJSONObject(i)
                val name = "${c.getString("name")}[$i]"
                assertEquals(name, e.getDouble("start"), got[i].start, 1e-9)
                assertEquals(name, e.getDouble("end"), got[i].end, 1e-9)
                assertEquals(name, e.getString("text"), got[i].text)
                assertEquals(name, e.getInt("cluster"), got[i].cluster)
            }
        }
    }
}
