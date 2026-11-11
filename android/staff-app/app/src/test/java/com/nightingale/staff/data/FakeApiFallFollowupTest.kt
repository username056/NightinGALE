package com.nightingale.staff.data

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.UUID

/**
 * 가짜 서버의 낙상 후속 기록 상태 전이가 실서버와 같은지(S15P31C101-722).
 * 기준: CaptureWriteService(접수 검증), DraftConfirmWriter·AlertRepository.closeForFollowup(확정 → FALL/CLOSED),
 * AlertServiceImpl.confirm(FALL → CONFIRMED, NOT_FALL → CLOSED), FollowupDismissListener(NOT_FALL → 미확정 후속 기록 정리).
 * 시드 환자: P-0001 태그 33:33, P-0002 태그 33:34, P-0003 태그 33:35
 */
class FakeApiFallFollowupTest {
    private val job = Job()
    private val scope = CoroutineScope(job)
    /** 접수 안에서 바로 초안을 만든다 */
    private val api = FakeApi(scope, draftDelayMs = 0)

    @After
    fun tearDown() = scope.cancel()

    private fun capture(
        alertId: String? = null,
        tags: List<String> = listOf("33:33"),
        clientCaptureId: String = UUID.randomUUID().toString(),
        audioAssetId: String = UUID.randomUUID().toString(),
        capturedAt: String = Instant.now().toString(),
        template: String = if (alertId == null) "ROUNDING" else "FALL_FOLLOWUP",
    ): String = JsonObject().apply {
        addProperty("clientCaptureId", clientCaptureId)
        addProperty("capturedAt", capturedAt)
        addProperty("templateType", template)
        add("candidateTagIds", JsonArray().apply { tags.forEach { add(it) } })
        if (alertId == null) add("alertId", null) else addProperty("alertId", alertId)
        add("audio", JsonObject().apply { addProperty("audioAssetId", audioAssetId) })
        add("utterances", JsonArray().apply {
            add(JsonObject().apply {
                addProperty("sequence", 1); addProperty("speaker", "NURSE"); addProperty("text", "바닥에 앉아 계셔서 부축했어요")
                addProperty("startMs", 0); addProperty("endMs", 1000)
            })
        })
    }.toString()

    private fun submit(body: String): String = runBlocking { api.submitCapture(body).captureId }
    private fun draftOf(captureId: String): Draft = runBlocking { api.draft(api.captureDraft(captureId)!!) }
    private fun alert(id: String): SafetyEvent = runBlocking { api.alerts().first { it.id == id } }
    private fun confirm(d: Draft): Draft = runBlocking { api.confirmDraft(d.id, DraftConfirm(d.version, "N-002")) }
    private fun errorCode(block: suspend () -> Unit): Int = runBlocking {
        try { block(); -1 } catch (e: ApiException) { e.code }
    }

    @Test
    fun followupCaptureCreatesDraftLinkedToCaptureAndAlert() {
        val e = api.triggerEvent("P-0001")
        val captureId = submit(capture(alertId = e.id))

        val d = draftOf(captureId)
        assertEquals("capture", d.source.kind)
        assertEquals(captureId, d.source.id)
        assertEquals("FALL_FOLLOWUP", d.templateType)
        assertEquals(e.id, d.alertId)
        assertEquals("P-0001", d.emrPatientId)
        assertEquals("draft", d.status)
        assertTrue(d.dictation.contains("간호사: 바닥에 앉아"))
        // 접수만으로는 경보가 바뀌지 않는다(현장 앱은 경보를 확정하지 않는다)
        assertEquals("open", alert(e.id).status)
    }

    @Test
    fun captureDraftIsNullBeforeGenerationAnd404ForUnknownCapture() {
        val slow = FakeApi(scope, draftDelayMs = 60_000)
        val captureId = runBlocking { slow.submitCapture(capture()).captureId }
        assertNull(runBlocking { slow.captureDraft(captureId) })
        assertEquals(404, errorCode { slow.captureDraft(UUID.randomUUID().toString()) })
    }

    @Test
    fun resendWithSameClientCaptureIdReturnsFirstCaptureAndOneDraft() {
        val e = api.triggerEvent("P-0001")
        val key = UUID.randomUUID().toString()
        val audio = UUID.randomUUID().toString()
        val first = submit(capture(alertId = e.id, clientCaptureId = key, audioAssetId = audio))
        val again = submit(capture(alertId = e.id, clientCaptureId = key, audioAssetId = audio))

        assertEquals(first, again)
        assertEquals(1, runBlocking { api.todayDrafts("P-0001") }.size)
    }

    @Test
    fun secondFollowupOnSameAlertIsStoredAsRounding() {
        val e = api.triggerEvent("P-0001")
        submit(capture(alertId = e.id))
        val second = draftOf(submit(capture(alertId = e.id)))

        assertEquals("ROUNDING", second.templateType)
        assertNull(second.alertId)
    }

    @Test
    fun followupOnNonFallAlertIsRejected() {
        val exit = api.triggerEvent("P-0001", kind = "exit_approach")
        val pattern = api.triggerEvent("P-0001", kind = "pattern_change")

        assertEquals(409, errorCode { api.submitCapture(capture(alertId = exit.id)) })
        assertEquals(409, errorCode { api.submitCapture(capture(alertId = pattern.id)) })
        assertEquals(404, errorCode { api.submitCapture(capture(alertId = "evt-none")) })
    }

    @Test
    fun followupOnNotFallAlertIsRejected() {
        val e = api.triggerEvent("P-0001")
        runBlocking { api.confirmAlert(e.id, "NOT_FALL") }

        assertEquals(409, errorCode { api.submitCapture(capture(alertId = e.id)) })
    }

    /** S15P31C101-725: 위험 구역 접근은 CHECKED 만 받고 바로 닫는다 */
    @Test
    fun exitApproachIsClosedByChecked() {
        val e = api.triggerEvent("P-0001", kind = "exit_approach")
        val r = runBlocking { api.confirmAlert(e.id, "CHECKED") }

        assertEquals("CLOSED", r.status)
        assertEquals("CHECKED", r.result)
        assertNotNull(r.closedAt)
        assertEquals("closed", alert(e.id).status)
    }

    /** S15P31C101-725: 경보 종류에 맞지 않는 결과는 409 (ALERT_RESULT_NOT_ALLOWED) */
    @Test
    fun resultNotMatchingAlertKindIsRejected() {
        val exit = api.triggerEvent("P-0001", kind = "exit_approach")
        val fall = api.triggerEvent("P-0002")

        assertEquals(409, errorCode { api.confirmAlert(exit.id, "NOT_FALL") })
        assertEquals(409, errorCode { api.confirmAlert(exit.id, "FALL") })
        assertEquals(409, errorCode { api.confirmAlert(fall.id, "CHECKED") })
        assertEquals("open", alert(exit.id).status)
        assertEquals("open", alert(fall.id).status)
    }

    @Test
    fun unknownPatientAlertNeedsItsTagAmongCandidates() {
        val e = api.triggerTagEvent("33:35")

        assertEquals(409, errorCode { api.submitCapture(capture(alertId = e.id, tags = listOf("33:34"))) })
        val d = draftOf(submit(capture(alertId = e.id, tags = listOf("33:35"))))
        assertEquals("FALL_FOLLOWUP", d.templateType)
        assertEquals("P-0003", d.emrPatientId)
    }

    @Test
    fun templateAndAlertIdMustAgree() {
        val e = api.triggerEvent("P-0001")
        assertEquals(400, errorCode { api.submitCapture(capture(alertId = null, template = "FALL_FOLLOWUP")) })
        assertEquals(400, errorCode { api.submitCapture(capture(alertId = e.id, template = "ROUNDING")) })
    }

    @Test
    fun confirmingFollowupDraftClosesOpenAlertAsFallWithDictatingNurse() {
        val e = api.triggerEvent("P-0001")
        // 경보 전부터 곁에 있었으면 구술 시각이 발생보다 앞선다 → 확인 시각은 발생 시각
        val before = Instant.parse(e.occurredAt).minusSeconds(60).toString()
        val d = draftOf(submit(capture(alertId = e.id, capturedAt = before)))

        val confirmed = confirm(d)

        assertEquals("confirmed", confirmed.status)
        assertEquals("N-002", confirmed.confirmedBy)   // 확정자는 초안에만
        val closed = alert(e.id)
        assertEquals("closed", closed.status)
        assertEquals("FALL", closed.result)
        assertNotNull(closed.closedAt)
        assertEquals(d.id, closed.draftId)
        val record = runBlocking { api.confirmAlert(e.id, "FALL") }   // 같은 결과 재확인은 현재 기록 그대로
        assertEquals("CLOSED", record.status)
        assertEquals("N-001", record.confirmedBy)                     // 경보 확인자는 구술 간호사
        assertEquals(e.occurredAt, record.confirmedAt)
        assertEquals(409, errorCode { api.confirmAlert(e.id, "NOT_FALL") })
    }

    @Test
    fun confirmingFollowupDraftClosesFallConfirmedAlertAndKeepsOnSiteConfirmation() {
        val e = api.triggerEvent("P-0001")
        val onSite = runBlocking { api.confirmAlert(e.id, "FALL") }
        assertEquals("CONFIRMED", onSite.status)
        assertNull(onSite.closedAt)

        confirm(draftOf(submit(capture(alertId = e.id))))

        val closed = alert(e.id)
        assertEquals("closed", closed.status)
        assertEquals("FALL", closed.result)
        val record = runBlocking { api.confirmAlert(e.id, "FALL") }
        assertEquals(onSite.confirmedAt, record.confirmedAt)
        assertEquals(onSite.confirmedBy, record.confirmedBy)
    }

    @Test
    fun patientMismatchLeavesDraftAndAlertUntouched() {
        val e = api.triggerEvent("P-0001")
        // 경보는 P-0001, 근접 태그는 P-0002 → 초안 환자가 경보 환자와 다르다
        val d = draftOf(submit(capture(alertId = e.id, tags = listOf("33:34"))))
        assertEquals("P-0002", d.emrPatientId)

        assertEquals(409, errorCode { api.confirmDraft(d.id, DraftConfirm(d.version, "N-002")) })
        assertEquals("draft", runBlocking { api.draft(d.id) }.status)
        assertEquals("open", alert(e.id).status)
    }

    @Test
    fun draftWithoutPatientWaitsForBindingAndCannotBeConfirmed() {
        val d = draftOf(submit(capture(tags = listOf("99:99"))))
        assertEquals("", d.emrPatientId)
        assertEquals("WAITING_PATIENT", d.generationState)
        assertEquals(409, errorCode { api.confirmDraft(d.id, DraftConfirm(d.version, "N-002")) })
    }

    @Test
    fun notFallClosesAlertAndDiscardsUnconfirmedFollowupOnly() {
        val e = api.triggerEvent("P-0001")
        val audio = UUID.randomUUID().toString()
        val key = UUID.randomUUID().toString()
        val followupCapture = submit(capture(alertId = e.id, clientCaptureId = key, audioAssetId = audio))
        val followup = draftOf(followupCapture)
        val rounding = draftOf(submit(capture()))   // 같은 환자의 일반 기록은 남아야 한다

        val r = runBlocking { api.confirmAlert(e.id, "NOT_FALL") }

        assertEquals("CLOSED", r.status)
        assertEquals("NOT_FALL", r.result)
        assertNotNull(r.closedAt)
        assertEquals(404, errorCode { api.draft(followup.id) })
        assertEquals(404, errorCode { api.captureDraft(followupCapture) })
        assertEquals("draft", runBlocking { api.draft(rounding.id) }.status)
        // 지운 음성으로 다시 접수할 수 없다(서버: 음성 DELETED → 409)
        assertEquals(409, errorCode { api.submitCapture(capture(alertId = null, clientCaptureId = key, audioAssetId = audio)) })
        assertEquals(409, errorCode { api.confirmAlert(e.id, "FALL") })
    }

    @Test
    fun notFallBeforeDraftGenerationRemovesCaptureOnly() {
        val slow = FakeApi(scope, draftDelayMs = 60_000)
        val e = slow.triggerEvent("P-0001")
        val captureId = runBlocking { slow.submitCapture(capture(alertId = e.id)).captureId }

        runBlocking { slow.confirmAlert(e.id, "NOT_FALL") }

        assertEquals(404, errorCode { slow.captureDraft(captureId) })
        assertTrue(runBlocking { slow.todayDrafts("P-0001") }.isEmpty())
    }

    @Test
    fun discardedFollowupLetsNextDictationAttachAgainAfterNewAlert() {
        val first = api.triggerEvent("P-0001")
        submit(capture(alertId = first.id))
        runBlocking { api.confirmAlert(first.id, "NOT_FALL") }

        val next = api.triggerEvent("P-0001")
        val d = draftOf(submit(capture(alertId = next.id)))
        assertEquals("FALL_FOLLOWUP", d.templateType)
        assertEquals(next.id, d.alertId)
        assertNotEquals(first.id, d.alertId)
    }

    @Test
    fun fallOnSiteConfirmKeepsAlertConfirmedUntilDraftConfirm() {
        val e = api.triggerEvent("P-0001")
        assertEquals("CONFIRMED", runBlocking { api.confirmAlert(e.id, "FALL") }.status)
        assertEquals("CONFIRMED", runBlocking { api.confirmAlert(e.id, "FALL") }.status)   // 재전송은 처음 기록
        assertEquals(409, errorCode { api.confirmAlert(e.id, "NOT_FALL") })
        assertEquals(400, errorCode { api.confirmAlert(e.id, "MAYBE") })
    }

    @Test
    fun endVisitDoesNotCreateDraft() {
        val v = runBlocking { api.startVisit(VisitStartRequest(tagId = "33:33", startedAt = Instant.now().toString())) }
        runBlocking { api.endVisit(v.id, VisitEndRequest("manual", Instant.now().toString())) }

        assertTrue(job.children.none())   // 예전에는 3초 뒤 초안을 만드는 작업을 띄웠다
        assertTrue(runBlocking { api.todayDrafts("P-0001") }.isEmpty())
    }

    @Test
    fun sameClientUploadIdReturnsSameAudioAsset() {
        val req = AudioUploadCreateRequest("upload-1", "audio/wav", 10, "abc")
        val a = runBlocking { api.createAudioUpload(req) }
        val b = runBlocking { api.createAudioUpload(req) }
        assertEquals(a.audioAssetId, b.audioAssetId)
        assertEquals("READY", b.status)
    }
}
