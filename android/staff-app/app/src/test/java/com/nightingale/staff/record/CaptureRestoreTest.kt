package com.nightingale.staff.record

import com.google.gson.JsonParser
import com.nightingale.staff.record.PendingSendStoreTest.Companion.record
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 앱 재시작 복구 판단·재전송 본문·중복 전송 방지 (S15P31C101-721) */
class CaptureRestoreTest {
    private lateinit var dir: File

    @Before fun setUp() { dir = Files.createTempDirectory("capture-restore").toFile() }
    @After fun tearDown() { dir.deleteRecursively() }

    private fun card(id: String, status: CaptureStatus, captureId: String? = null) =
        VisitCapture(id = id, emrPatientId = "P-1", startedAt = "2026-11-11T01:00:00Z", status = status, captureId = captureId)

    @Test fun cancelledCardStaysVisibleAndIsNotResumed() {
        val plan = CaptureRestore.plan(listOf(card("a.m4a", CaptureStatus.CANCELLED)), emptyList()) { true }

        assertEquals(CaptureStatus.CANCELLED, plan.cards.single().status)
        assertTrue(plan.resume.isEmpty())
    }

    @Test fun unsentRecordingIsResumedWithItsSavedIds() {
        val rec = record("a.m4a", alertId = "alert-1")
        val plan = CaptureRestore.plan(listOf(card("a.m4a", CaptureStatus.SEND_FAILED)), listOf(rec)) { true }

        assertEquals(listOf(rec), plan.resume)
        assertEquals(CaptureStatus.SEND_FAILED, plan.cards.single().status)
        assertTrue(plan.cards.single().message.endsWith(CaptureRestore.RESUME_SUFFIX))
        assertEquals(emptyList<String>(), plan.discardAudio)
    }

    @Test fun sendingAndDoneCardsAreResumedToo() {
        val plan = CaptureRestore.plan(
            listOf(card("a.m4a", CaptureStatus.SENDING), card("b.m4a", CaptureStatus.DONE)),
            listOf(record("a.m4a"), record("b.m4a")),
        ) { true }
        assertEquals(listOf("a.m4a", "b.m4a"), plan.resume.map { it.id })
    }

    @Test fun acceptedCardIsNotResentAndItsAudioIsDiscarded() {
        // 서버가 받았고 카드도 접수됨으로 남았는데 미전송 기록을 지우기 전에 꺼진 경우
        val rec = record("a.m4a")
        val plan = CaptureRestore.plan(listOf(card("a.m4a", CaptureStatus.SENT, captureId = "cap-1")), listOf(rec)) { true }

        assertEquals(emptyList<PendingSendRecord>(), plan.resume)
        assertEquals(listOf(rec.audioPath), plan.discardAudio)
        assertEquals(CaptureStatus.SENT, plan.cards.single().status)
    }

    @Test fun missingAudioCannotBeResumed() {
        val plan = CaptureRestore.plan(listOf(card("a.m4a", CaptureStatus.SEND_FAILED)), listOf(record("a.m4a"))) { false }
        assertEquals(emptyList<PendingSendRecord>(), plan.resume)
        assertEquals(CaptureStatus.FAILED, plan.cards.single().status)
        assertEquals(CaptureRestore.MSG_AUDIO_MISSING, plan.cards.single().message)
    }

    @Test fun recordWithoutCardIsDiscarded() {
        val rec = record("gone.m4a")
        val plan = CaptureRestore.plan(emptyList(), listOf(rec)) { true }
        assertEquals(emptyList<PendingSendRecord>(), plan.resume)
        assertEquals(listOf(rec.audioPath), plan.discardAudio)
    }

    @Test fun cardsWithoutRecordKeepThePreviousFailureRules() {
        val plan = CaptureRestore.plan(
            listOf(
                card("w.m4a", CaptureStatus.WAITING), card("p.m4a", CaptureStatus.PROCESSING),
                card("s.m4a", CaptureStatus.SENDING), card("f.m4a", CaptureStatus.SEND_FAILED),
                card("ok.m4a", CaptureStatus.SENT, captureId = "cap"), card("n.m4a", CaptureStatus.NO_SPEECH),
            ),
            emptyList(),
        ) { true }
        assertEquals(
            listOf(CaptureStatus.FAILED, CaptureStatus.FAILED, CaptureStatus.FAILED, CaptureStatus.FAILED, CaptureStatus.SENT, CaptureStatus.NO_SPEECH),
            plan.cards.map { it.status },
        )
        assertEquals(CaptureRestore.MSG_PROCESS_INTERRUPTED, plan.cards[0].message)
        assertEquals(CaptureRestore.MSG_SEND_INTERRUPTED, plan.cards[2].message)
        assertEquals(emptyList<PendingSendRecord>(), plan.resume)
    }

    @Test fun otherPatientsRecordsAreUntouched() {
        val a = record("a.m4a", alertId = "alert-a")
        val b = record("b.m4a", alertId = "alert-b").copy(emrPatientId = "P-2")
        val plan = CaptureRestore.plan(
            listOf(card("a.m4a", CaptureStatus.SEND_FAILED), card("b.m4a", CaptureStatus.SEND_FAILED)), listOf(a, b),
        ) { true }
        assertEquals(mapOf("a.m4a" to "alert-a", "b.m4a" to "alert-b"), plan.resume.associate { it.id to it.alertId })
    }

    @Test fun bodyKeepsSavedIdempotencyKeyAndAlert() {
        val rec = record("a.m4a", alertId = "alert-1")
        val body = JsonParser.parseString(
            CaptureRestore.captureBody(rec.resultJson, rec.clientCaptureId, rec.alertId, rec.tagCode, "asset-9"),
        ).asJsonObject

        assertEquals("capture-a.m4a", body["clientCaptureId"].asString)
        assertEquals("FALL_FOLLOWUP", body["templateType"].asString)
        assertEquals("alert-1", body["alertId"].asString)
        assertEquals("patient-tag-01", body.getAsJsonArray("candidateTagIds").single().asString)
        assertEquals("asset-9", body.getAsJsonObject("audio")["audioAssetId"].asString)
        assertEquals("2026-11-11T01:00:00Z", body["capturedAt"].asString)
        val u = body.getAsJsonArray("utterances").single().asJsonObject
        assertEquals("괜찮으세요", u["text"].asString)
        assertEquals(1200L, u["endMs"].asLong)
    }

    @Test fun bodySendsOnlyServerVisitIds() {
        val rec = record("a.m4a", alertId = "alert-1")
        val visit = "3c1f2e4d-5a6b-4c7d-8e9f-0a1b2c3d4e5f"
        val withVisit = JsonParser.parseString(
            CaptureRestore.captureBody(rec.resultJson, rec.clientCaptureId, rec.alertId, rec.tagCode, "asset-9", visit),
        ).asJsonObject
        assertEquals(visit, withVisit["visitId"].asString)
        // 가짜 서버·시험 녹음 방문 ID 는 서버 방문이 아니라 보내지 않는다
        for (fake in listOf("visit-1a2b3c4d", "test", null)) {
            val body = JsonParser.parseString(
                CaptureRestore.captureBody(rec.resultJson, rec.clientCaptureId, rec.alertId, rec.tagCode, "asset-9", fake),
            ).asJsonObject
            assertFalse(body.has("visitId"))
        }
    }

    @Test fun bodyWithoutAlertIsRoundingWithExplicitNull() {
        val rec = record("a.m4a", alertId = null, tagCode = null)
        val raw = CaptureRestore.captureBody(rec.resultJson, rec.clientCaptureId, null, null, "asset-9")
        val body = JsonParser.parseString(raw).asJsonObject
        assertEquals("ROUNDING", body["templateType"].asString)
        assertTrue(body.has("alertId"))
        assertTrue(body["alertId"].isJsonNull)
        assertEquals(0, body.getAsJsonArray("candidateTagIds").size())
    }

    /** 끝에서 끝까지: 저장 → 재시작 → 같은 키로 재전송 → 성공 뒤 저장 비움 → 다시 재시작해도 또 보내지 않음 */
    @Test fun restartResendsOnceWithSameClientCaptureId() {
        val audio = File(dir, "a.m4a").apply { writeText("aac") }
        val file = File(dir, "pending-sends.json")
        val rec = record("a.m4a", alertId = "alert-1", audioPath = audio.path)
        PendingSendStore(file).save(listOf(rec))
        val cards = listOf(card("a.m4a", CaptureStatus.SENDING))

        // 1차 재시작: 이어 보낸다
        val plan1 = CaptureRestore.plan(cards, PendingSendStore(file).load()) { File(it).isFile }
        val sent1 = plan1.resume.map {
            JsonParser.parseString(CaptureRestore.captureBody(it.resultJson, it.clientCaptureId, it.alertId, it.tagCode, "asset")).asJsonObject["clientCaptureId"].asString
        }
        assertEquals(listOf("capture-a.m4a"), sent1)

        // 2차 재시작(접수 응답 전 꺼짐): 같은 키로 다시 보낸다 → 서버가 처음 captureId 를 돌려준다
        val plan2 = CaptureRestore.plan(cards, PendingSendStore(file).load()) { File(it).isFile }
        assertEquals(plan1.resume.map { it.clientCaptureId }, plan2.resume.map { it.clientCaptureId })
        assertEquals(plan1.resume.map { it.clientUploadId }, plan2.resume.map { it.clientUploadId })

        // 접수 성공: 카드 접수됨, 미전송 목록 비움, 원본 삭제
        PendingSendStore(file).save(emptyList())
        audio.delete()
        val after = listOf(card("a.m4a", CaptureStatus.SENT, captureId = "cap-1"))
        val plan3 = CaptureRestore.plan(after, PendingSendStore(file).load()) { File(it).isFile }
        assertEquals(emptyList<PendingSendRecord>(), plan3.resume)
        assertFalse(file.exists())
    }

    @Test fun inFlightGuardBlocksConcurrentResend() {
        val guard = InFlightGuard()
        assertTrue(guard.tryEnter("a.m4a"))
        assertFalse(guard.tryEnter("a.m4a"))   // 앱 시작 재전송과 수동 재전송이 겹침
        assertTrue(guard.tryEnter("b.m4a"))    // 다른 녹음은 막지 않는다
        guard.exit("a.m4a")
        assertTrue(guard.tryEnter("a.m4a"))
    }
}
