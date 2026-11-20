package com.nightingale.staff.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.nightingale.staff.data.Patient
import com.nightingale.staff.data.Position
import org.junit.Assert.assertEquals
import org.junit.Test

/** 웹 withDemoPositions 와 같은 자리: 222호 환자는 222호 침상 쪽, 자리 없는 환자는 휴게실, 실제 위치가 온 환자는 그대로 */
class DemoPositionsTest {
    private val tri = listOf(Offset(0f, 0f), Offset(1f, 0f), Offset(1f, 1f))
    private val map = FloorMap(
        name = "t", width = 10f, height = 10f, metersPerUnit = 1f, outer = Rect(0f, 0f, 10f, 10f),
        rooms = emptyList(), anchors = emptyList(),
        zones = listOf(MapZone("room-303", "room", "222호", tri), MapZone("room-101", "room", "221호", tri), MapZone("lounge", "room", "휴게실", tri)),
    )

    private fun patient(id: String, room: String) = Patient(id, id, null, room, "", false, null)

    @Test
    fun `웹과 같은 자리에 세운다`() {
        // 명단 순서가 달라도(태그 단 P-0002 가 먼저) 환자 ID 순으로 자리를 나눈다
        val patients = listOf(patient("P-0002", "221호"), patient("P-0001", "221호"), patient("P-0004", "222호"), patient("P-0003", "222호"))
        val live = listOf(Position("tag-1", "patient_tag", "P-0002", 10.0, 4.0, "room-101", "valid", "2026-11-13T00:00:00Z"))
        val out = withDemoPositions(live, patients, map, "now").associateBy { it.emrPatientId }

        assertEquals(10.0, out.getValue("P-0002").x!!, 0.0)              // 실제 위치는 그대로
        assertEquals(listOf(2.1, 3.0), listOf(out.getValue("P-0003").x, out.getValue("P-0003").y))
        assertEquals("room-303", out.getValue("P-0003").zoneId)
        assertEquals(listOf(5.2, 3.0), listOf(out.getValue("P-0004").x, out.getValue("P-0004").y))
        assertEquals(listOf(-2.4, 9.6), listOf(out.getValue("P-0001").x, out.getValue("P-0001").y))   // 221호는 자리가 없어 휴게실
        assertEquals("lounge", out.getValue("P-0001").zoneId)
    }
}
