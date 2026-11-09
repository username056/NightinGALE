package com.nightingale.staff.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 공통 도면(lab-layout.json, m·y 위) ↔ 지도 단위 변환. 웹·위치 서버와 같은 자리에 찍히는지를 수치로 확인한다.
 * 값은 lab-2026-11-09-v4: bounds [-4.9, 0, 19.5, 13.6], mapTransform tx 14.3 ty 7.75 rot 180°, 앵커 A(0,0) B(4.1,−0.34) C(2.8,7.75)
 */
class CommonLayoutTest {
    private val minX = -4.9; private val minY = 0.0; private val maxX = 19.5; private val maxY = 13.6
    private val map = FloorMap(
        name = "lab", width = (maxX - minX).toFloat(), height = (maxY - minY).toFloat(), metersPerUnit = 1f,
        outer = Rect(0f, 0f, (maxX - minX).toFloat(), (maxY - minY).toFloat()),
        rooms = emptyList(), anchors = emptyList(), originUnit = CommonLayout.originUnit(minX, maxY), yUp = true,
    )

    @Test
    fun boundsCornersMapToCanvasCorners() {
        // 도면 왼쪽 아래(−4.9, 0) → 지도 단위 왼쪽 아래(0, 13.6). 오른쪽 위(19.5, 13.6) → (24.4, 0)
        assertEquals(Offset(0f, 13.6f), map.fromMeters(minX, minY))
        assertEquals(Offset(24.4f, 0f), map.fromMeters(maxX, maxY))
        assertEquals(24.4f, map.width, 1e-6f)
        assertEquals(13.6f, map.height, 1e-6f)
    }

    @Test
    fun serverPositionLandsInsideRoom305() {
        // 305호 polygon [7.3, 0]–[14.6, 8.1]. 그 가운데 (10.95, 4.05) 는 지도 단위 (15.85, 9.55)
        val u = map.fromMeters(10.95, 4.05)
        assertEquals(15.85f, u.x, 1e-4f)
        assertEquals(9.55f, u.y, 1e-4f)
        val (x, y) = map.toMeters(u)
        assertEquals(10.95, x, 1e-5)
        assertEquals(4.05, y, 1e-5)
    }

    @Test
    fun anchorsTransformLikeTheWeb() {
        // 웹 labLayout.toMap 과 같은 식. 180° 회전이라 X = 14.3 − x, Y = 7.75 − y
        val a = CommonLayout.anchorToMap(14.3, 7.75, 180.0, 0.0, 0.0)
        val b = CommonLayout.anchorToMap(14.3, 7.75, 180.0, 4.1, -0.34)
        val c = CommonLayout.anchorToMap(14.3, 7.75, 180.0, 2.8, 7.75)
        assertEquals(14.3, a.first, 1e-6); assertEquals(7.75, a.second, 1e-6)
        assertEquals(10.2, b.first, 1e-6); assertEquals(8.09, b.second, 1e-6)
        assertEquals(11.5, c.first, 1e-6); assertEquals(0.0, c.second, 1e-6)
        // 지도 단위로는 A (19.2, 5.85)
        val au = CommonLayout.toUnit(a.first, a.second, minX, maxY)
        assertEquals(19.2f, au.x, 1e-4f); assertEquals(5.85f, au.y, 1e-4f)
    }
}
