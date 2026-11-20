package com.nightingale.staff.record

import com.nightingale.staff.data.SafetyEvent
import java.time.Duration
import java.time.Instant

/**
 * 녹음(방문)과 낙상 경보를 잇는 규칙. 안드로이드 의존이 없어 JVM 테스트로 확인한다(FollowupAlertMatcherTest).
 *
 *   - 낙상 계열(fall·fall_suspected)만. 이탈 접근·이상행동 경보는 후속 기록 대상이 아니다
 *   - 아직 후속 기록을 받을 수 있는 경보만: 닫히지 않았고 낙상 아님(NOT_FALL)으로 확인되지 않은 것(OPEN, CONFIRMED+FALL)
 *   - 대상: 방문 환자·경보 환자를 둘 다 알면 환자로. 한쪽이라도 모르면 방문 태그 = 경보 tagId
 *   - 시각: 태그·폰 시계 차이를 감안해 녹음이 끝난 뒤 2분 안에 난 경보까지 본다
 *   - 대응한 방문만: 녹음 중(시작 -2분 뒤)에 난 낙상이거나, 녹음 전에 난 낙상이면 이 방문보다 먼저 도착한 기록이 없을 때(이 방문이 첫 도착).
 *     경보가 열려 있다고 몇 시간 뒤 다른 방문 녹음이 붙지 않게. 서버도 같은 기준으로 visitId 를 다시 확인한다
 *   - 여럿이면 가장 최근에 난 경보
 */
object FollowupAlertMatcher {
    /** 녹음 종료 뒤 이만큼 늦게 난 경보까지 같은 방문으로 본다(태그·폰 시계 차이) */
    val CLOCK_TOLERANCE: Duration = Duration.ofMinutes(2)

    private val FALL_KINDS = setOf("fall", "fall_suspected")

    /** 낙상 계열 경보인지. 서버 kind 값(fall, fall_suspected). 이탈 접근(exit_approach)·이상행동은 아니다 */
    fun isFallKind(kind: String): Boolean = kind.trim().lowercase() in FALL_KINDS

    /** 후속 기록을 아직 붙일 수 있는 낙상 경보인지(닫히지 않았고 NOT_FALL 이 아님) */
    fun awaitsFollowup(e: SafetyEvent): Boolean =
        isFallKind(e.kind) && e.closedAt == null && !e.status.equals("closed", ignoreCase = true) && e.result != "NOT_FALL"

    /** 방문(환자·태그)이 이 경보와 같은 대상인지. 둘 다 환자를 알면 환자로, 한쪽이라도 모르면 태그로 맞춘다 */
    fun sameTarget(e: SafetyEvent, patientId: String?, tag: String?): Boolean {
        val visitPatient = patientId?.trim().orEmpty()
        val alertPatient = e.emrPatientId.trim()
        if (visitPatient.isNotEmpty() && alertPatient.isNotEmpty()) return visitPatient == alertPatient
        val visitTag = tag?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return e.tagId?.trim() == visitTag
    }

    /** 녹음이 끝난 시각(endedAt) 기준으로 이 경보가 같은 방문에 난 것으로 볼 수 있는지. 시각을 못 읽으면 막지 않는다 */
    fun occurredInTime(e: SafetyEvent, endedAt: String?, tolerance: Duration = CLOCK_TOLERANCE): Boolean {
        val ended = parse(endedAt) ?: return true
        val occurred = parse(e.occurredAt) ?: return true
        return !occurred.isAfter(ended.plus(tolerance))
    }

    /**
     * 이 녹음(방문)이 그 낙상에 대응한 것인지. 녹음 중에 난 낙상이거나, 녹음 전에 난 낙상이면 이 방문 전에 도착한 기록이 없을 때.
     * 도착(arrivedAt)은 서버가 첫 방문 시작 때 남기므로, 이 방문이 첫 도착이면 녹음 시작 즈음이거나 아직 안 왔다. 시각을 못 읽으면 막지 않는다
     */
    fun respondedInVisit(e: SafetyEvent, startedAt: String?, tolerance: Duration = CLOCK_TOLERANCE): Boolean {
        val began = parse(startedAt) ?: return true
        val occurred = parse(e.occurredAt) ?: return true
        if (!occurred.isBefore(began.minus(tolerance))) return true
        val arrived = parse(e.arrivedAt) ?: return true
        return !arrived.isBefore(began.minus(tolerance))
    }

    /**
     * 녹음을 붙일 낙상 경보 ID. 후보는 지금 믿을 수 있는 경보 목록(열린 경보 + 경보 내역)이어야 한다.
     * 같은 대상의 후속 기록 대기 낙상 경보 중 녹음이 끝나기 전(+2분)에 났고 이 방문이 대응한 가장 최근 것. 없으면 null(일반 라운딩 구술)
     */
    fun followupAlertFor(
        candidates: Collection<SafetyEvent>,
        patientId: String?,
        tag: String?,
        endedAt: String?,
        startedAt: String? = null,
        tolerance: Duration = CLOCK_TOLERANCE,
    ): String? = candidates
        .asSequence()
        .distinctBy { it.id }
        .filter { awaitsFollowup(it) }
        .filter { sameTarget(it, patientId, tag) }
        .filter { occurredInTime(it, endedAt, tolerance) }
        .filter { respondedInVisit(it, startedAt, tolerance) }
        .maxByOrNull { parse(it.occurredAt) ?: Instant.EPOCH }
        ?.id

    /** NOT_FALL로 지울 진행 중 녹음인지. 낙상 계열 경보이고 같은 환자·태그일 때만이다. */
    fun cancelsRecording(e: SafetyEvent, recordingPatientId: String?, tag: String?): Boolean =
        isFallKind(e.kind) && sameTarget(e, recordingPatientId, tag)

    /** 재연결 때 받은 과거 NOT_FALL이 새 방문 녹음을 지우지 않도록 종료 시각도 확인한다. */
    fun cancelsActiveRecording(
        e: SafetyEvent,
        recordingPatientId: String?,
        tag: String?,
        recordingStartedAtMs: Long?,
        tolerance: Duration = CLOCK_TOLERANCE,
    ): Boolean {
        if (!cancelsRecording(e, recordingPatientId, tag)) return false
        val began = recordingStartedAtMs ?: return true
        val closed = parse(e.closedAt)?.toEpochMilli() ?: return true
        return closed >= began - tolerance.toMillis()
    }

    private fun parse(s: String?): Instant? = s?.let { runCatching { Instant.parse(it) }.getOrNull() }
}
