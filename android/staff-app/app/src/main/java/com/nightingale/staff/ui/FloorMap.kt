package com.nightingale.staff.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import kotlin.math.min

/*
 * ============================================================================
 * FloorMap.kt — 층 지도. 방을 그리고, 확대·축소·이동하고, 그 위에 UWB 위치를 점으로 올린다
 * ============================================================================
 *
 * [데이터]
 *   지도 모양은 코드가 아니라 assets/map_2f.json에 있다. 방 이름이나 모양이 바뀌면 그 파일만 고친다.
 *   좌표계는 JSON의 "지도 단위"(안내도 사진 픽셀)다. UWB 위치(m)는 metersPerUnit로 나눠서 올린다.
 *
 * [그리기]
 *   화면 좌표 = origin + 지도 좌표 × scale
 *   방·벽은 이 변환을 거쳐 그리고, 글자와 마커는 변환하지 않고 화면 좌표에 바로 그린다.
 *   → 아무리 확대·축소해도 글자 크기와 점 크기는 그대로다(진짜 지도 앱처럼).
 *
 * [제스처]
 *   detectTransformGestures: 두 손가락 핀치(zoom)와 드래그(pan)를 한 번에 준다.
 *   핀치할 때 손가락 가운데(centroid)가 제자리에 있도록 origin을 함께 옮긴다.
 *   detectTapGestures(onDoubleTap): 두 번 탭하면 전체 보기로 돌아간다.
 */

/** 방 하나. kind는 색을 정한다: room / stair / elevator / toilet / utility */
data class MapRoom(val id: String, val name: String, val x: Float, val y: Float, val w: Float, val h: Float, val kind: String) {
    val rect: Rect get() = Rect(x, y, x + w, y + h)
}

/** 지도 위의 고정 지점(앵커 등). 좌표는 지도 단위 */
data class MapPoint(val id: String, val name: String, val x: Float, val y: Float)

data class FloorMap(
    val name: String,
    val width: Float,
    val height: Float,
    val metersPerUnit: Float,
    val outer: Rect,
    val rooms: List<MapRoom>,
    val anchors: List<MapPoint>,
    val originUnit: Offset = Offset.Zero,   // 서버 좌표(m)의 원점이 지도 단위로 어디인지
    val yUp: Boolean = false,               // true면 서버 y+가 지도에서 위쪽(지도 단위 y가 줄어드는 쪽)
)

/** 지도 위에 올릴 움직이는 점(폰·태그 위치). 좌표는 지도 단위. link가 있으면 그 점까지 선을 긋는다(폰→태그 방향) */
data class MapMarker(val x: Float, val y: Float, val label: String, val color: Color, val link: Offset? = null)

/** assets의 JSON을 FloorMap으로 읽는다. org.json은 안드로이드에 기본으로 들어 있어 라이브러리가 필요 없다. */
object FloorMapLoader {
    fun load(context: Context, assetName: String = "map_2f.json"): FloorMap {
        val o = JSONObject(context.assets.open(assetName).bufferedReader().readText())
        val outer = o.getJSONObject("outer")
        val rooms = o.getJSONArray("rooms")
        val anchors = o.optJSONArray("anchors")
        return FloorMap(
            name = o.getString("name"),
            width = o.getDouble("width").toFloat(),
            height = o.getDouble("height").toFloat(),
            metersPerUnit = o.getDouble("metersPerUnit").toFloat(),
            outer = Rect(
                outer.getDouble("x").toFloat(), outer.getDouble("y").toFloat(),
                (outer.getDouble("x") + outer.getDouble("w")).toFloat(), (outer.getDouble("y") + outer.getDouble("h")).toFloat(),
            ),
            rooms = (0 until rooms.length()).map { i ->
                val r = rooms.getJSONObject(i)
                MapRoom(
                    r.getString("id"), r.getString("name"),
                    r.getDouble("x").toFloat(), r.getDouble("y").toFloat(),
                    r.getDouble("w").toFloat(), r.getDouble("h").toFloat(),
                    r.optString("kind", "room"),
                )
            },
            anchors = if (anchors == null) emptyList() else (0 until anchors.length()).map { i ->
                val a = anchors.getJSONObject(i)
                MapPoint(a.getString("id"), a.getString("name"), a.getDouble("x").toFloat(), a.getDouble("y").toFloat())
            },
            originUnit = o.optJSONArray("originUnit")?.let { Offset(it.getDouble(0).toFloat(), it.getDouble(1).toFloat()) } ?: Offset.Zero,
            yUp = o.optBoolean("yUp", false),
        )
    }
}

// ---------------- 색 ----------------
private val WallColor = Color(0xFF8B95A1)
private val CorridorColor = Color(0xFFF2F4F6)
private val RoomFill = Color(0xFFFFFFFF)
private val StairFill = Color(0xFFFFEEF0)
private val ElevatorFill = Color(0xFFE5E8EB)
private val ToiletFill = Color(0xFFE8F3FF)
private val UtilityFill = Color(0xFFF2F4F6)
private val LabelColor = Color(0xFF4E5968)
private val AnchorColor = Color(0xFF8B95A1)

private fun fillFor(kind: String): Color = when (kind) {
    "stair" -> StairFill
    "elevator" -> ElevatorFill
    "toilet" -> ToiletFill
    "utility" -> UtilityFill
    else -> RoomFill
}

/**
 * 지도 화면. 방과 앵커를 그리고, markers(폰·태그 위치)를 그 위에 올린다.
 * 확대·축소·이동 상태는 이 Composable 안에서만 쓰므로 remember로 들고 있다.
 */
@Composable
fun FloorMapView(
    map: FloorMap,
    markers: List<MapMarker>,
    modifier: Modifier = Modifier,
    onLongPress: ((Offset) -> Unit)? = null,   // 길게 누른 자리를 지도 단위 좌표로 돌려준다
) {
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    // scale = 화면 px / 지도 단위. 0이면 아직 화면 크기를 몰라서 "전체 보기"로 초기화하지 않은 상태.
    var scale by remember { mutableFloatStateOf(0f) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val textMeasurer = rememberTextMeasurer()

    /** 지도 전체가 화면에 들어가는 배율. 여백을 조금(4%) 둔다. */
    fun fitScale(): Float = if (viewSize == IntSize.Zero) 1f else
        min(viewSize.width / map.width, viewSize.height / map.height) * 0.96f

    /** 전체 보기: 배율을 fit으로, 지도를 화면 가운데에 */
    fun reset() {
        scale = fitScale()
        origin = Offset((viewSize.width - map.width * scale) / 2f, (viewSize.height - map.height * scale) / 2f)
    }

    Canvas(
        modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { viewSize = it; if (scale == 0f) reset() }
            .pointerInput(map) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val fit = fitScale()
                    // 배율은 전체 보기의 0.5배 ~ 12배 사이로 제한한다
                    val newScale = (scale * zoom).coerceIn(fit * 0.5f, fit * 12f)
                    val z = newScale / scale
                    // 손가락 가운데를 고정한 채 확대: origin을 centroid 기준으로 같은 비율로 당긴다
                    origin = centroid - (centroid - origin) * z + pan
                    scale = newScale
                }
            }
            .pointerInput(map) {
                detectTapGestures(
                    onDoubleTap = { reset() },
                    // 화면 좌표 → 지도 좌표: 화면 = origin + 지도 × scale 의 역산
                    onLongPress = { p -> if (scale > 0f) onLongPress?.invoke(Offset((p.x - origin.x) / scale, (p.y - origin.y) / scale)) },
                )
            },
    ) {
        if (scale == 0f) return@Canvas
        val s = scale
        fun toScreen(x: Float, y: Float) = Offset(origin.x + x * s, origin.y + y * s)
        fun toScreen(r: Rect) = Rect(toScreen(r.left, r.top), toScreen(r.right, r.bottom))

        // ---- 바닥(복도)과 바깥 벽 ----
        val outer = toScreen(map.outer)
        drawRect(CorridorColor, outer.topLeft, outer.size)

        // ---- 방 ----
        val labelStyle = TextStyle(fontSize = 12.sp, color = LabelColor, textAlign = TextAlign.Center, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
        val wall = Stroke(width = 1.2.dp.toPx())
        for (room in map.rooms) {
            val r = toScreen(room.rect)
            drawRect(fillFor(room.kind), r.topLeft, r.size)
            drawRect(WallColor, r.topLeft, r.size, style = wall)
            if (room.kind == "elevator") drawElevatorX(r)

            // 글자는 방 안에 들어갈 때만 그린다(축소하면 작은 방 이름은 숨겨진다)
            val layout = textMeasurer.measure(room.name, labelStyle)
            val tw = layout.size.width
            val th = layout.size.height
            if (tw + 6.dp.toPx() <= r.width && th + 4.dp.toPx() <= r.height) {
                drawText(layout, topLeft = Offset(r.center.x - tw / 2f, r.center.y - th / 2f))
            }
        }
        drawRect(WallColor, outer.topLeft, outer.size, style = Stroke(width = 2.dp.toPx()))

        // ---- 앵커(고정) ----
        val smallStyle = TextStyle(fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        for (a in map.anchors) {
            val p = toScreen(a.x, a.y)
            val half = 7.dp.toPx()
            drawRect(AnchorColor, Offset(p.x - half, p.y - half), Size(half * 2, half * 2))
            val layout = textMeasurer.measure(a.id, smallStyle)
            drawText(layout, topLeft = Offset(p.x - layout.size.width / 2f, p.y - layout.size.height / 2f))
        }

        // ---- 마커(폰·태그 위치) ----
        val markerStyle = TextStyle(fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold)
        for (m in markers) {
            val p = toScreen(m.x, m.y)
            m.link?.let { drawLine(m.color.copy(alpha = 0.6f), p, toScreen(it.x, it.y), 2.dp.toPx()) }
            drawCircle(m.color.copy(alpha = 0.25f), 16.dp.toPx(), p)
            drawCircle(m.color, 7.dp.toPx(), p)
            drawCircle(Color.White, 7.dp.toPx(), p, style = Stroke(2.dp.toPx()))
            // 이름표: 점 위에 둥근 배경 + 흰 글자
            val layout = textMeasurer.measure(m.label, markerStyle)
            val padX = 6.dp.toPx()
            val padY = 3.dp.toPx()
            val bw = layout.size.width + padX * 2
            val bh = layout.size.height + padY * 2
            val top = p.y - 12.dp.toPx() - bh
            drawRoundRect(m.color, Offset(p.x - bw / 2f, top), Size(bw, bh), CornerRadius(bh / 2f))
            drawText(layout, topLeft = Offset(p.x - layout.size.width / 2f, top + padY))
        }
    }
}

/** 승강기 칸의 X 표시 (안내도와 같은 기호) */
private fun DrawScope.drawElevatorX(r: Rect) {
    val st = 1.dp.toPx()
    drawLine(WallColor, r.topLeft, r.bottomRight, st)
    drawLine(WallColor, r.topRight, r.bottomLeft, st)
}

/**
 * 서버가 보낸 미터 좌표를 지도 단위로 바꾼다. originUnit이 서버 (0, 0).
 * 실제 좌표계는 221호 왼쪽 아래 꼭짓점이 원점이고 y가 위로 늘어나므로(yUp) 지도 단위 y는 빼야 한다.
 * 왕복 검증(지도 픽셀 → m → 앵커 3개 거리 → 계산 → m → 픽셀)은 embedded/uwb/positioning/roundtrip.py
 */
fun FloorMap.fromMeters(xM: Double, yM: Double): Offset {
    val dy = (yM / metersPerUnit).toFloat()
    return Offset(originUnit.x + (xM / metersPerUnit).toFloat(), if (yUp) originUnit.y - dy else originUnit.y + dy)
}

/** 지도 단위 → 서버 미터 좌표(fromMeters의 역변환). 지도에서 찍은 점을 검증하거나 폰 위치를 보낼 때 쓴다 */
fun FloorMap.toMeters(u: Offset): Pair<Double, Double> {
    val x = (u.x - originUnit.x) * metersPerUnit.toDouble()
    val y = (if (yUp) originUnit.y - u.y else u.y - originUnit.y) * metersPerUnit.toDouble()
    return x to y
}

// ---------------- 미리보기 ----------------
@Preview(showBackground = true, name = "지도 - 작은 예시")
@Composable
private fun FloorMapPreview() {
    val map = FloorMap(
        name = "예시", width = 400f, height = 200f, metersPerUnit = 0.05f, outer = Rect(0f, 0f, 400f, 200f),
        rooms = listOf(
            MapRoom("a", "강의실-1\n(201)", 0f, 0f, 150f, 100f, "room"),
            MapRoom("b", "계단", 150f, 0f, 50f, 100f, "stair"),
            MapRoom("c", "승강기", 200f, 0f, 50f, 60f, "elevator"),
            MapRoom("d", "화장실", 250f, 0f, 150f, 100f, "toilet"),
        ),
        anchors = listOf(MapPoint("A", "앵커 A", 20f, 180f), MapPoint("B", "앵커 B", 380f, 180f)),
    )
    FloorMapView(map, listOf(MapMarker(200f, 150f, "간호사", Color(0xFFE53935))), Modifier.size(360.dp, 200.dp))
}
