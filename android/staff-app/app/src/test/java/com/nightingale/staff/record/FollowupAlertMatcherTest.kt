package com.nightingale.staff.record

import com.nightingale.staff.data.SafetyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** 녹음 → 낙상 경보 자동 연결 규칙(S15P31C101-723). 서버 접수 검증(낙상 계열·환자·태그)과 같은 대상을 고르는지 본다 */
class FollowupAlertMatcherTest {
    private val ended = "2026-11-11T01:30:00Z"

    private fun alert(
        id: String,
        kind: String = "fall",
        patient: String = "P1",
        tag: String? = "patient-tag-01",
        at: String = "2026-11-11T01:20:00Z",
        status: String = "open",
        result: String? = null,
        closedAt: String? = null,
        arrivedAt: String? = null,
    ) = SafetyEvent(
        id = id, kind = kind, status = status, result = result, emrPatientId = patient, occurredAt = at,
        zoneId = null, roomLabel = null, bedLabel = null, evidence = "", arrivedBy = null, arrivedAt = arrivedAt,
        closedAt = closedAt, draftId = null, tagId = tag,
    )

    private fun match(vararg alerts: SafetyEvent, patient: String? = "P1", tag: String? = "patient-tag-01", endedAt: String? = ended) =
        FollowupAlertMatcher.followupAlertFor(alerts.toList(), patient, tag, endedAt)

    /** 녹음 시작 01:25. 그 전 01:20 낙상에 다른 방문이 01:21 에 먼저 도착했으면 이 녹음은 대응한 방문이 아니다 */
    @Test
    fun laterVisitAfterAnotherArrivalIsNotAFollowup() {
        val started = "2026-11-11T01:25:00Z"
        val arrivedEarlier = alert("a1", arrivedAt = "2026-11-11T01:21:00Z")
        assertNull(FollowupAlertMatcher.followupAlertFor(listOf(arrivedEarlier), "P1", "patient-tag-01", ended, started))
        // 아직 아무도 안 왔거나 이 방문이 첫 도착(시작 즈음 도착 기록)이면 붙인다
        assertEquals("a2", FollowupAlertMatcher.followupAlertFor(listOf(alert("a2")), "P1", "patient-tag-01", ended, started))
        val arrivedNow = alert("a3", arrivedAt = "2026-11-11T01:25:01Z")
        assertEquals("a3", FollowupAlertMatcher.followupAlertFor(listOf(arrivedNow), "P1", "patient-tag-01", ended, started))
    }

    /** 녹음 중에 난 낙상은 앞서 다른 도착 기록이 있어도 이 녹음에 붙인다 */
    @Test
    fun fallDuringTheRecordingIsAFollowup() {
        val started = "2026-11-11T01:15:00Z"
        val during = alert("a1", at = "2026-11-11T01:20:00Z", arrivedAt = "2026-11-11T01:10:00Z")
        assertEquals("a1", FollowupAlertMatcher.followupAlertFor(listOf(during), "P1", "patient-tag-01", ended, started))
    }

    /** 몇 시간 전 낙상이 열려 있어도, 그 사이 다른 방문이 왔으면 지금 라운딩 녹음은 붙지 않는다 */
    @Test
    fun oldOpenFallDoesNotCatchANewRounding() {
        val old = alert("a1", at = "2026-11-10T20:00:00Z", arrivedAt = "2026-11-10T20:03:00Z")
        assertNull(FollowupAlertMatcher.followupAlertFor(listOf(old), "P1", "patient-tag-01", ended, "2026-11-11T01:25:00Z"))
    }

    @Test
    fun onlyFallKindsAreFollowupTargets() {
        assertTrue(FollowupAlertMatcher.isFallKind("fall"))
        assertTrue(FollowupAlertMatcher.isFallKind("fall_suspected"))
        assertTrue(FollowupAlertMatcher.isFallKind("FALL"))
        assertFalse(FollowupAlertMatcher.isFallKind("exit_approach"))
        assertFalse(FollowupAlertMatcher.isFallKind("pattern_change"))
        assertFalse(FollowupAlertMatcher.isFallKind("behavior"))
        assertNull(match(alert("exit", kind = "exit_approach"), alert("pattern", kind = "pattern_change")))
        assertEquals("suspect", match(alert("exit", kind = "exit_approach", at = "2026-11-11T01:25:00Z"), alert("suspect", kind = "fall_suspected")))
    }

    @Test
    fun samePatientMatchesAndOtherPatientIsExcludedEvenWithSameTag() {
        assertEquals("a1", match(alert("a1")))
        // 환자를 둘 다 알면 태그가 같아도 다른 환자 경보는 붙이지 않는다
        assertNull(match(alert("other", patient = "P2")))
        // 환자가 같으면 태그가 달라도 붙인다(태그 교체 직후 등)
        assertEquals("a1", match(alert("a1", tag = "patient-tag-09")))
    }

    @Test
    fun unknownPatientFallsBackToSameTag() {
        // 경보 환자 미확인 → 방문 태그 = 경보 태그
        assertEquals("tagged", match(alert("tagged", patient = "")))
        assertNull(match(alert("otherTag", patient = "", tag = "patient-tag-02")))
        assertNull(match(alert("noTag", patient = "", tag = null)))
        // 방문 환자 미확인도 같은 규칙
        assertEquals("a1", match(alert("a1"), patient = ""))
        assertNull(match(alert("a1", tag = "patient-tag-02"), patient = null))
        // 방문 태그를 모르면 환자 미확인 쪽은 맞출 수 없다
        assertNull(match(alert("tagged", patient = ""), tag = null))
        assertNull(match(alert("tagged", patient = ""), tag = " "))
    }

    @Test
    fun closedOrNotFallAlertsAreNotTargetsButConfirmedFallIs() {
        assertNull(match(alert("closed", status = "closed", result = "FALL", closedAt = "2026-11-11T01:28:00Z")))
        assertNull(match(alert("notFall", status = "closed", result = "NOT_FALL", closedAt = "2026-11-11T01:28:00Z")))
        assertNull(match(alert("closedAtOnly", closedAt = "2026-11-11T01:28:00Z")))
        // 현장에서 FALL 로 확인(CONFIRMED)된 경보는 대시보드 확정 전까지 후속 기록을 받는다
        assertEquals("confirmed", match(alert("confirmed", status = "confirmed", result = "FALL")))
    }

    @Test
    fun keepsTwoMinuteFutureToleranceAndHasNoPastLimit() {
        assertEquals("plus2m", match(alert("plus2m", at = "2026-11-11T01:32:00Z")))
        assertNull(match(alert("plus2m1s", at = "2026-11-11T01:32:01Z")))
        // 과거 쪽 한도는 두지 않는다(오래 전 낙상이어도 아직 열려 있으면 후속 기록 대상)
        assertEquals("yesterday", match(alert("yesterday", at = "2026-11-10T01:30:00Z")))
        // 시각을 못 읽으면 막지 않는다
        assertEquals("a1", match(alert("a1"), endedAt = "not-a-time"))
        assertEquals("badAt", match(alert("badAt", at = "")))
    }

    @Test
    fun picksMostRecentAmongSameTarget() {
        val older = alert("older", at = "2026-11-11T01:00:00Z")
        val newer = alert("newer", at = "2026-11-11T01:29:00Z")
        val tooLate = alert("tooLate", at = "2026-11-11T01:40:00Z")
        val otherPatient = alert("otherPatient", patient = "P2", at = "2026-11-11T01:29:30Z")
        assertEquals("newer", match(older, newer, tooLate, otherPatient))
        // 열린 목록과 내역에 같은 경보가 있어도 한 번만 본다
        assertEquals("newer", match(newer, older, newer))
    }

    @Test
    fun notFallCancelsOnlyTheSameFallTarget() {
        assertTrue(FollowupAlertMatcher.cancelsRecording(alert("same", status = "closed", result = "NOT_FALL"), "P1", "patient-tag-01"))
        assertFalse(FollowupAlertMatcher.cancelsRecording(alert("other", patient = "P2", status = "closed", result = "NOT_FALL"), "P1", "patient-tag-01"))
        assertFalse(FollowupAlertMatcher.cancelsRecording(alert("otherKind", kind = "exit_approach", status = "closed", result = "NOT_FALL"), "P1", "patient-tag-01"))
    }

    @Test
    fun staleRemoteNotFallDoesNotCancelANewRecording() {
        val old = alert(
            "old", status = "closed", result = "NOT_FALL",
            closedAt = "2026-11-11T01:00:00Z",
        )
        val recent = alert(
            "recent", status = "closed", result = "NOT_FALL",
            closedAt = "2026-11-11T01:29:00Z",
        )
        val recordingStarted = Instant.parse("2026-11-11T01:30:00Z").toEpochMilli()

        assertFalse(FollowupAlertMatcher.cancelsActiveRecording(old, "P1", "patient-tag-01", recordingStarted))
        assertTrue(FollowupAlertMatcher.cancelsActiveRecording(recent, "P1", "patient-tag-01", recordingStarted))
    }

}
