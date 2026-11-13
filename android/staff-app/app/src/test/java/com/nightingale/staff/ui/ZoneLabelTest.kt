package com.nightingale.staff.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.nightingale.staff.data.WardLayout
import com.nightingale.staff.data.WardState
import com.nightingale.staff.data.Zone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 구역 코드 → 이름: 서버 도면이 없으면(진짜 서버) 앱 지도 이름, 있으면(가짜 서버) 서버 도면 이름 */
class ZoneLabelTest {
    private val map = FloorMap(
        name = "t", width = 10f, height = 10f, metersPerUnit = 1f, outer = Rect(0f, 0f, 10f, 10f),
        rooms = emptyList(), anchors = emptyList(),
        zones = listOf(
            MapZone("room-101", "room", "221호", listOf(Offset(0f, 0f), Offset(1f, 0f), Offset(1f, 1f))),
            MapZone("ext-room-223", "room", "223호", listOf(Offset(0f, 0f), Offset(1f, 0f), Offset(1f, 1f))),
        ),
    )

    @Test
    fun `서버 도면이 없으면 앱 지도 이름을 쓴다`() {
        val st = WardState(layout = null)
        assertEquals("221호", zoneLabelOf(st, map, "room-101"))
        assertEquals("223호", zoneLabelOf(st, map, "ext-room-223"))
    }

    @Test
    fun `서버 도면에 있으면 서버 이름을 먼저 쓴다`() {
        val layout = WardLayout("v", "m", listOf(0.0, 0.0, 1.0, 1.0), zones = listOf(Zone("room-101", "room", "서버이름", emptyList())))
        assertEquals("서버이름", zoneLabelOf(WardState(layout = layout), map, "room-101"))
    }

    @Test
    fun `어디에도 없거나 코드가 없으면 null`() {
        assertNull(zoneLabelOf(WardState(), map, "nowhere"))
        assertNull(zoneLabelOf(WardState(), map, null))
    }
}
