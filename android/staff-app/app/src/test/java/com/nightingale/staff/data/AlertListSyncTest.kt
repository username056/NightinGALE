package com.nightingale.staff.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 서버 경보 목록 → 화면 경보 목록 병합(S15P31C101-723). 빈 목록·오류·재연결 뒤 stale 경보 제거를 본다 */
class AlertListSyncTest {
    private fun alert(
        id: String,
        status: String = "open",
        result: String? = null,
        closedAt: String? = null,
        at: String = "2026-11-11T01:00:00Z",
    ) = SafetyEvent(
        id = id, kind = "fall", status = status, result = result, emrPatientId = "P1", occurredAt = at,
        zoneId = null, roomLabel = null, bedLabel = null, evidence = "", arrivedBy = null, arrivedAt = null,
        closedAt = closedAt, draftId = null, tagId = "patient-tag-01",
    )

    private val staleOpen = alert("stale", at = "2026-11-11T00:50:00Z")
    private val oldClosed = alert("oldClosed", status = "closed", result = "FALL", closedAt = "2026-11-11T00:40:00Z", at = "2026-11-11T00:30:00Z")
    private val oldConfirmed = alert("oldConfirmed", status = "confirmed", result = "FALL", at = "2026-11-11T00:20:00Z")
    private val current = AlertLists(open = listOf(staleOpen), history = listOf(oldClosed, oldConfirmed))

    @Test
    fun emptyServerListClearsOpenAlertsAndIsFresh() {
        val r = AlertListSync.reconcile(current, emptyList())
        assertTrue(r.fresh)
        assertTrue(r.lists.open.isEmpty())
        // 닫힌 내역은 남기고, 서버가 모르는 미종료 경보(stale)는 버린다
        assertEquals(listOf("oldClosed"), r.lists.history.map { it.id })
    }

    @Test
    fun apiErrorKeepsCurrentListsButIsNotFresh() {
        val r = AlertListSync.reconcile(current, null)
        assertFalse(r.fresh)
        assertSame(current, r.lists)
    }

    @Test
    fun serverListReplacesOpenAlertsAndSplitsConfirmedIntoHistory() {
        val newOpen = alert("new", at = "2026-11-11T01:10:00Z")
        val newerOpen = alert("newer", at = "2026-11-11T01:20:00Z")
        val confirmedFall = alert("cf", status = "confirmed", result = "FALL", at = "2026-11-11T01:05:00Z")
        val closedNotFall = alert("nf", status = "closed", result = "NOT_FALL", closedAt = "2026-11-11T01:06:00Z", at = "2026-11-11T01:04:00Z")
        val r = AlertListSync.reconcile(current, listOf(newOpen, newerOpen, confirmedFall, closedNotFall))
        assertTrue(r.fresh)
        assertEquals(listOf("newer", "new"), r.lists.open.map { it.id })
        assertEquals(listOf("cf", "nf", "oldClosed"), r.lists.history.map { it.id })
    }

    @Test
    fun alertClosedWhileDisconnectedLeavesOpenListOnReconnect() {
        // 끊기기 전 열려 있던 경보가 끊긴 사이 닫힘 → 재연결 목록에서 닫힌 상태로 온다
        val closedNow = staleOpen.copy(status = "closed", result = "FALL", closedAt = "2026-11-11T01:00:00Z")
        val r = AlertListSync.reconcile(current, listOf(closedNow))
        assertTrue(r.lists.open.isEmpty())
        assertEquals("closed", r.lists.history.first { it.id == "stale" }.status)
        // 서버 최신 상태가 앱 내역의 옛 상태를 덮는다
        val updated = oldConfirmed.copy(status = "closed", closedAt = "2026-11-11T01:01:00Z")
        val r2 = AlertListSync.reconcile(current, listOf(updated))
        assertEquals("2026-11-11T01:01:00Z", r2.lists.history.first { it.id == "oldConfirmed" }.closedAt)
    }

    @Test
    fun serverListKeepsZoneAndEvidenceFromRealtimeEvent() {
        // 실시간 메시지로 받은 경보에는 구역·사유가 있고, 서버 목록(구역·사유 없음)으로 다시 받아도 남는다
        val live = alert("a1").copy(zoneId = "toilet", evidence = "관계자 외 출입 금지 출입문 2.1 m 접근")
        val fromList = alert("a1", status = "confirmed", result = "FALL")
        val r = AlertListSync.reconcile(AlertLists(open = listOf(live), history = emptyList()), listOf(fromList))
        val e = r.lists.history.single()
        assertEquals("toilet", e.zoneId)
        assertEquals("관계자 외 출입 금지 출입문 2.1 m 접근", e.evidence)
        assertEquals("FALL", e.result)   // 상태는 서버 목록 값
        // 서버 목록에 구역이 오면(나중에 목록에도 싣게 되면) 그 값이 먼저
        val r2 = AlertListSync.reconcile(AlertLists(open = listOf(live), history = emptyList()), listOf(fromList.copy(zoneId = "room-101")))
        assertEquals("room-101", r2.lists.history.single().zoneId)
    }

    @Test
    fun serverListFillsOrKeepsConfirmedAt() {
        val known = alert("a1", status = "confirmed", result = "FALL").copy(confirmedAt = "2026-11-11T01:03:00Z")
        // 목록에 확인 시각이 오면 그 값
        val r = AlertListSync.reconcile(AlertLists(emptyList(), listOf(known)), listOf(known.copy(confirmedAt = "2026-11-11T01:03:30Z")))
        assertEquals("2026-11-11T01:03:30Z", r.lists.history.single().confirmedAt)
        // 비어 오면(가짜 서버 목록 등) 받아 둔 값
        val r2 = AlertListSync.reconcile(AlertLists(emptyList(), listOf(known)), listOf(known.copy(confirmedAt = null)))
        assertEquals("2026-11-11T01:03:00Z", r2.lists.history.single().confirmedAt)
    }

    @Test
    fun duplicateServerRowsAndHistoryLimit() {
        val many = (0 until 60).map { i -> alert("c$i", status = "closed", closedAt = "x", at = "2026-11-11T01:%02d:00Z".format(i)) }
        val r = AlertListSync.reconcile(AlertLists(emptyList(), emptyList()), many + many.take(3))
        assertEquals(AlertListSync.HISTORY_LIMIT, r.lists.history.size)
        assertEquals("c59", r.lists.history.first().id)
        assertEquals(r.lists.history.size, r.lists.history.distinctBy { it.id }.size)
    }
}
