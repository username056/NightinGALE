package com.nightingale.staff.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * 지도 변환 왕복 검증: 지도 픽셀 → m(221호 왼쪽 아래 원점, y 위) → 앵커 3개 사선 거리 → 선형 차분해 → m → 픽셀.
 * embedded/uwb/positioning/roundtrip.py와 같은 입력·앵커를 쓴다.
 */
class FloorMapTransformTest {
    private val map = FloorMap(
        name = "t", width = 690f, height = 665f, metersPerUnit = 0.04f, outer = Rect(0f, 0f, 690f, 665f),
        rooms = emptyList(), anchors = emptyList(), originUnit = Offset(190f, 265f), yUp = true,
    )
    private val h = 2.52
    private val anchorsU = listOf(Offset(200f, 10f), Offset(680f, 10f), Offset(440f, 255f))

    private fun solveXy(a: List<Pair<Double, Double>>, d: List<Double>): Pair<Double, Double> {
        val k = a.indices.map { a[it].first * a[it].first + a[it].second * a[it].second - d[it] * d[it] }
        val a11 = 2 * (a[1].first - a[0].first); val a12 = 2 * (a[1].second - a[0].second); val b1 = k[1] - k[0]
        val a21 = 2 * (a[2].first - a[0].first); val a22 = 2 * (a[2].second - a[0].second); val b2 = k[2] - k[0]
        val det = a11 * a22 - a12 * a21
        return (b1 * a22 - a12 * b2) / det to (a11 * b2 - b1 * a21) / det
    }

    @Test
    fun originAndCorners() {
        assertEquals(Offset(190f, 265f), map.fromMeters(0.0, 0.0))        // 221호 왼쪽 아래
        assertEquals(Offset(690f, 0f), map.fromMeters(20.0, 10.6))        // 221호 오른쪽 위
        val (x, y) = map.toMeters(Offset(440f, 130f))
        assertEquals(10.0, x, 1e-6); assertEquals(5.4, y, 1e-6)
    }

    @Test
    fun roundTripThroughThreeAnchorDistances() {
        val anchors = anchorsU.map { map.toMeters(it) }
        val tests = listOf(Offset(220f, 20f), Offset(440f, 130f), Offset(670f, 250f), Offset(300f, 200f), Offset(600f, 60f))
        val heights = listOf(0.3, 0.8, 1.3, 0.6, 1.0)
        tests.forEachIndexed { i, u ->
            val (x, y) = map.toMeters(u); val z = heights[i]
            val d = anchors.map { (ax, ay) -> sqrt((x - ax) * (x - ax) + (y - ay) * (y - ay) + (z - h) * (z - h)) }
            val (xs, ys) = solveXy(anchors, d)
            val back = map.fromMeters(xs, ys)
            assertEquals("픽셀 왕복 $u", 0f, hypot(back.x - u.x, back.y - u.y), 1e-3f)
        }
    }
}
