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
