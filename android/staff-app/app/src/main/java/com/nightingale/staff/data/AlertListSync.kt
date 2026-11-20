package com.nightingale.staff.data

/** 화면이 들고 있는 경보 두 목록. openEvents: 현장 확인 전 열린 경보, history: 확인·종료된 경보(최근 50건) */
data class AlertLists(val open: List<SafetyEvent>, val history: List<SafetyEvent>)

/**
 * 서버 경보 목록(GET /api/alerts) 결과를 화면 상태에 합치는 규칙. 안드로이드 의존이 없어 JVM 테스트로 확인한다(AlertListSyncTest).
 *
 * | 서버 응답 | 열린 경보 | 경보 내역 | 매칭에 써도 되나(fresh) |
 * |---|---|---|---|
 * | 정상, 빈 목록 | 모두 비움 | 앱이 갖고 있던 닫힌 경보만 남김 | 예 |
 * | 정상, 목록 있음 | 서버 목록으로 교체 | 서버의 확인·종료 경보 + 서버 목록에 없는 앱의 닫힌 경보 | 예 |
 * | 오류(네트워크·5xx 등) | 그대로 | 그대로 | 아니오 |
 *
 * 서버 목록에 없는데 닫히지 않은 앱 쪽 경보는 버린다. 연결이 끊긴 사이 닫혔을 수 있어(stale) 구술이 붙으면 안 된다.
 */
object AlertListSync {
    const val HISTORY_LIMIT = 50

    data class Result(val lists: AlertLists, val fresh: Boolean)

    /** 서버 기준 아직 현장 확인 전인 경보. 확인(FALL·NOT_FALL·CHECKED)·종료된 것은 경보 내역으로 간다 */
    fun isOpen(e: SafetyEvent): Boolean = e.status == "open" && e.closedAt == null && e.result == null

    /** 종료가 확정된 경보. 서버 목록에 없어도 내역에 남겨도 되는 것 */
    fun isTerminal(e: SafetyEvent): Boolean = e.closedAt != null || e.status.equals("closed", ignoreCase = true)

    /** 정상 응답이면 [server]로 교체하고 fresh, 오류([server] = null)면 지금 목록을 그대로 두고 fresh 아님 */
    fun reconcile(current: AlertLists, server: List<SafetyEvent>?): Result {
        if (server == null) return Result(current, fresh = false)
        // 서버 목록(AlertSummaryResponse)에는 구역(zoneId)·사유(evidence)가 없다. 실시간 메시지·스냅샷으로 이미 받은 경보면 그 값을 남긴다.
        // 확인 시각(confirmedAt)은 목록에 있지만, 가짜 서버 목록처럼 비어 오면 앱이 받아 둔 값을 남긴다
        val known = (current.open + current.history).associateBy { it.id }
        val all = server.distinctBy { it.id }.map { s ->
            val k = known[s.id] ?: return@map s
            s.copy(zoneId = s.zoneId ?: k.zoneId, evidence = s.evidence.ifBlank { k.evidence }, confirmedAt = s.confirmedAt ?: k.confirmedAt)
        }
        val open = all.filter { isOpen(it) }
        val done = all.filter { !isOpen(it) }
        val serverIds = all.mapTo(HashSet()) { it.id }
        val keptHistory = current.history.filter { it.id !in serverIds && isTerminal(it) }
        return Result(
            AlertLists(
                open = open.sortedByDescending { it.occurredAt },
                history = (done + keptHistory).distinctBy { it.id }.sortedByDescending { it.occurredAt }.take(HISTORY_LIMIT),
            ),
            fresh = true,
        )
    }
}
