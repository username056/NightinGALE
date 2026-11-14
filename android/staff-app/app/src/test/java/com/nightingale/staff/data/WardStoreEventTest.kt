package com.nightingale.staff.data

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WardStoreEventTest {
    @Test fun updatedNotFallIsExposedToRecordingCoordinator() = runBlocking {
        val fake = FakeApi(this)
        val store = WardStore(this) { fake }
        val update = SafetyEvent(
            id = "alert-1", kind = "fall", status = "closed", result = "NOT_FALL",
            emrPatientId = "P1", occurredAt = "2026-11-11T01:00:00Z", zoneId = null,
            roomLabel = null, bedLabel = null, evidence = "", arrivedBy = null, arrivedAt = null,
            closedAt = "2026-11-11T01:05:00Z", draftId = null, tagId = "patient-tag-01",
        )
        val received = async(start = CoroutineStart.UNDISPATCHED) { store.eventUpdates.first() }

        store.putEvent(update)

        assertEquals(update, received.await())
        assertTrue(store.state.value.openEvents.none { it.id == update.id })
        assertEquals("NOT_FALL", store.state.value.history.single { it.id == update.id }.result)
    }

    @Test fun realtimeUpdateKeepsConfirmedAtFromConfirmResponse() = runBlocking {
        val fake = FakeApi(this)
        val store = WardStore(this) { fake }
        val confirmed = SafetyEvent(
            id = "alert-1", kind = "fall", status = "confirmed", result = "FALL",
            emrPatientId = "P1", occurredAt = "2026-11-11T01:00:00Z", zoneId = null,
            roomLabel = null, bedLabel = null, evidence = "", arrivedBy = null, arrivedAt = null,
            closedAt = null, draftId = null, tagId = "patient-tag-01", confirmedAt = "2026-11-11T01:03:00Z",
        )
        // 낙상 맞음 응답으로 확인 시각을 받은 뒤, 확인 시각이 없는 실시간 갱신(safety.event.updated)이 와도 남는다
        store.putEvent(confirmed)
        store.putEvent(confirmed.copy(confirmedAt = null, arrivedAt = "2026-11-11T01:04:00Z"))

        val e = store.state.value.history.single { it.id == "alert-1" }
        assertEquals("2026-11-11T01:03:00Z", e.confirmedAt)
        assertEquals("2026-11-11T01:04:00Z", e.arrivedAt)
    }

    @Test fun reconnectBurstDoesNotDropMoreThanThirtyTwoUpdates() = runBlocking {
        val fake = FakeApi(this)
        val store = WardStore(this) { fake }
        val received = async(start = CoroutineStart.UNDISPATCHED) { store.eventUpdates.take(100).toList() }

        repeat(100) { n ->
            store.putEvent(
                SafetyEvent(
                    id = "alert-$n", kind = "fall", status = "closed", result = "NOT_FALL",
                    emrPatientId = "P1", occurredAt = "2026-11-11T01:00:00Z", zoneId = null,
                    roomLabel = null, bedLabel = null, evidence = "", arrivedBy = null, arrivedAt = null,
                    closedAt = "2026-11-11T01:05:00Z", draftId = null, tagId = "patient-tag-01",
                ),
            )
        }

        assertEquals(100, received.await().size)
    }
}
