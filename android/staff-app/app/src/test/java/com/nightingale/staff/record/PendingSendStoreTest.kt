package com.nightingale.staff.record

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 미전송 녹음 목록 파일: 앱을 다시 켜도 멱등 키·경보 연결·원본 경로가 그대로 남는지 (S15P31C101-721) */
class PendingSendStoreTest {
    private lateinit var dir: File
    private lateinit var file: File

    @Before fun setUp() {
        dir = Files.createTempDirectory("pending-store").toFile()
        file = File(dir, "pending-sends.json")
    }

    @After fun tearDown() { dir.deleteRecursively() }

    @Test fun savedRecordIsReadBackUnchangedByANewStore() {
        val a = record("visit-a.m4a", alertId = "alert-1", targetResolved = true)
        val b = record("visit-b.m4a", alertId = null, targetResolved = false, tagCode = null)
        PendingSendStore(file).save(listOf(a, b))

        val loaded = PendingSendStore(file).load()   // 앱을 다시 켠 것과 같다

        assertEquals(listOf(a, b), loaded)
        assertEquals("upload-visit-a.m4a", loaded[0].clientUploadId)
        assertEquals("capture-visit-a.m4a", loaded[0].clientCaptureId)
        assertEquals("alert-1", loaded[0].alertId)
        assertNull(loaded[1].alertId)
        assertFalse(loaded[1].targetResolved)
    }

    @Test fun missingFileIsEmpty() {
        assertEquals(emptyList<PendingSendRecord>(), PendingSendStore(file).load())
    }

    @Test fun brokenFileIsEmptyInsteadOfCrashing() {
        file.writeText("{not json")
        assertEquals(emptyList<PendingSendRecord>(), PendingSendStore(file).load())
    }

    @Test fun recordWithoutIdempotencyKeyIsDropped() {
        file.writeText("""[{"id":"x.m4a","audioPath":"/a/x.m4a","resultJson":"{}"}]""")
        assertEquals(emptyList<PendingSendRecord>(), PendingSendStore(file).load())
    }

    @Test fun duplicateIdsKeepTheFirst() {
        val first = record("same.m4a", alertId = "alert-1")
        val second = first.copy(clientCaptureId = "other")
        PendingSendStore(file).save(listOf(first, second))
        assertEquals(listOf(first), PendingSendStore(file).load())
    }

    @Test fun savingEmptyListRemovesTheFile() {
        val store = PendingSendStore(file)
        store.save(listOf(record("a.m4a")))
        assertTrue(file.exists())
        store.save(emptyList())
        assertFalse(file.exists())
        assertEquals(emptyList<PendingSendRecord>(), store.load())
    }

    @Test fun overwriteReplacesPreviousList() {
        val store = PendingSendStore(file)
        store.save(listOf(record("a.m4a"), record("b.m4a")))
        store.save(listOf(record("b.m4a")))
        assertEquals(listOf("b.m4a"), store.load().map { it.id })
        assertFalse(File(file.path + ".tmp").exists())
    }

    companion object {
        fun record(
            id: String,
            alertId: String? = null,
            targetResolved: Boolean = true,
            tagCode: String? = "patient-tag-01",
            audioPath: String = "/data/pending-captures/$id",
        ) = PendingSendRecord(
            id = id, visitId = "visit-1", emrPatientId = "P-1", audioPath = audioPath,
            startedAt = "2026-11-11T01:00:00Z", endedAt = "2026-11-11T01:05:00Z", durationSec = 300, reason = "out_of_range",
            resultJson = """{"capturedAt":"2026-11-11T01:00:00Z","utterances":[{"sequence":1,"speakerLabel":"S0","speaker":"NURSE","text":"괜찮으세요","startMs":0,"endMs":1200,"confidence":0.91}]}""",
            audioDurationMs = 300_000, summary = "300.0초 녹음을 12.0초에 처리", tagCode = tagCode,
            alertId = alertId, targetResolved = targetResolved,
            clientUploadId = "upload-$id", clientCaptureId = "capture-$id",
        )
    }
}
