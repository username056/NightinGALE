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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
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
import com.nightingale.staff.ui.theme.BlueLight
import com.nightingale.staff.ui.theme.PageBackground
import com.nightingale.staff.ui.theme.Pretendard
import com.nightingale.staff.ui.theme.Gray100
import com.nightingale.staff.ui.theme.Gray200
import com.nightingale.staff.ui.theme.Gray500
import com.nightingale.staff.ui.theme.Gray700
import com.nightingale.staff.ui.theme.Gray300
import com.nightingale.staff.ui.theme.Gray900
import com.nightingale.staff.ui.theme.Red
import com.nightingale.staff.ui.theme.RedLight
import com.nightingale.staff.ui.theme.White
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * ============================================================================
 * FloorMap.kt — 층 지도. 구역·벽·문을 그리고, 확대·축소·이동하고, 그 위에 UWB 위치를 점으로 올린다
 * ============================================================================
 *
 * [데이터]
 *   지도 모양은 코드가 아니라 assets/lab-layout.json 에 있다. 이 파일은 웹 대시보드(frontend/src/mocks/data/lab-layout.json)와
 *   위치 서버(backend/positioning-service)가 쓰는 **공통 도면**의 복사본이다. 도면이 바뀌면 그 파일을 다시 복사한다(configVersion 으로 구분).
 *   공통 도면의 좌표는 m, y 가 위로 늘어난다. 지도 단위도 m 로 두되 화면에 맞게 y 만 뒤집는다(unit = (x − minX, maxY − y)).
 *   그래서 서버가 보내는 position.updated 의 x_m·y_m 이 그대로 이 지도에 찍히고, 웹과 같은 자리에 보인다.
 *   옛 형식(map_ward.json: 안내도 픽셀 단위 사각형 방)도 읽을 수 있다(rooms·metersPerUnit).
 *
 * [그리기]
 *   화면 좌표 = origin + 지도 좌표 × scale
 *   구역·벽은 이 변환을 거쳐 그리고, 글자와 마커는 변환하지 않고 화면 좌표에 바로 그린다.
 *   → 아무리 확대·축소해도 글자 크기와 점 크기는 그대로다(진짜 지도 앱처럼). 벽 두께만 실제 두께(m)를 따라 같이 커진다.
 *
 * [제스처]
 *   detectTransformGestures: 두 손가락 핀치(zoom)와 드래그(pan)를 한 번에 준다.
 *   핀치할 때 손가락 가운데(centroid)가 제자리에 있도록 origin을 함께 옮긴다.
 *   detectTapGestures(onDoubleTap): 두 번 탭하면 전체 보기로 돌아간다.
 */

/** 방 하나(옛 형식). kind는 색을 정한다: room / stair / elevator / toilet / utility */
data class MapRoom(val id: String, val name: String, val x: Float, val y: Float, val w: Float, val h: Float, val kind: String) {
    val rect: Rect get() = Rect(x, y, x + w, y + h)
}

/** 지도 위의 고정 지점(앵커 등). 좌표는 지도 단위 */
data class MapPoint(val id: String, val name: String, val x: Float, val y: Float)

/** 구역(공통 도면 zones). kind: room / corridor / toilet / exit … 색을 정한다. 좌표는 지도 단위 */
data class MapZone(val id: String, val kind: String, val label: String, val polygon: List<Offset>) {
    val bounds: Rect get() = Rect(polygon.minOf { it.x }, polygon.minOf { it.y }, polygon.maxOf { it.x }, polygon.maxOf { it.y })
}

/** 벽 또는 창 한 토막. thickness 는 지도 단위(m) */
data class PlanWall(val id: String, val a: Offset, val b: Offset, val thickness: Float)

/** 문. kind: sliding(미닫이) / single(여닫이) / double(양여닫이). side 는 열리는 쪽(벽 방향의 왼쪽 +1 / 오른쪽 −1) */
data class PlanOpening(val id: String, val a: Offset, val b: Offset, val kind: String, val side: Int)

/** 막힌 벽체(채운 다각형) */
data class PlanSolid(val id: String, val polygon: List<Offset>)

/** 건축 평면도 표현(공통 도면 plan). 웹 FloorPlanLayer 와 같은 모양으로 그린다 */
data class MapPlan(val walls: List<PlanWall>, val openings: List<PlanOpening>, val windows: List<PlanWall>, val solids: List<PlanSolid>)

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
    val zones: List<MapZone> = emptyList(), // 공통 도면 구역. 있으면 rooms 대신 이걸 그린다
    val plan: MapPlan? = null,              // 공통 도면 벽·문·창·벽체
    val configVersion: String = "",         // 공통 도면 버전(lab-2026-11-09-v4 등). 웹·위치 서버와 같아야 한다
)

/** 지도 위에 올릴 움직이는 점(폰·태그 위치). 좌표는 지도 단위. link가 있으면 그 점까지 선을 긋는다(폰→태그 방향). id 는 0.5초 보간의 열쇠 */
data class MapMarker(val x: Float, val y: Float, val label: String, val color: Color, val link: Offset? = null, val id: String = label)

/**
 * 공통 도면(m, y 위) ↔ 지도 단위 변환. 지도 단위 = m 그대로, y 만 뒤집는다.
 * 순수 계산이라 JSON·안드로이드 없이 테스트한다(CommonLayoutTest).
 */
object CommonLayout {
    /** bounds [minX, minY, maxX, maxY](m) → 서버 (0, 0) 이 지도 단위로 어디인지. fromMeters 가 쓴다 */
    fun originUnit(minX: Double, maxY: Double): Offset = Offset(-minX.toFloat(), maxY.toFloat())

    /** 도면 좌표(m) → 지도 단위 */
    fun toUnit(x: Double, y: Double, minX: Double, maxY: Double): Offset = Offset((x - minX).toFloat(), (maxY - y).toFloat())

    /** 앵커 좌표 → 도면 좌표(mapTransform): X = tx + cos(rot)x − sin(rot)y, Y = ty + sin(rot)x + cos(rot)y */
    fun anchorToMap(tx: Double, ty: Double, rotDeg: Double, x: Double, y: Double): Pair<Double, Double> {
        val t = rotDeg * PI / 180.0
        return (tx + cos(t) * x - sin(t) * y) to (ty + sin(t) * x + cos(t) * y)
    }
}

/** assets의 JSON을 FloorMap으로 읽는다. org.json은 안드로이드에 기본으로 들어 있어 라이브러리가 필요 없다. */
object FloorMapLoader {
    fun load(context: Context, assetName: String = "lab-layout.json"): FloorMap {
        val o = JSONObject(context.assets.open(assetName).bufferedReader().readText())
        return if (o.has("zones") && o.has("bounds")) fromCommon(o) else fromLegacy(o)
    }

    /** 공통 도면(웹·위치 서버와 같은 파일). 좌표 m, y 위 */
    fun fromCommon(o: JSONObject): FloorMap {
        val b = o.getJSONArray("bounds")
        val minX = b.getDouble(0); val minY = b.getDouble(1); val maxX = b.getDouble(2); val maxY = b.getDouble(3)
        fun pt(a: JSONArray) = CommonLayout.toUnit(a.getDouble(0), a.getDouble(1), minX, maxY)
        fun poly(a: JSONArray) = (0 until a.length()).map { pt(a.getJSONArray(it)) }
        fun walls(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { i ->
            val w = a.getJSONObject(i)
            PlanWall(w.getString("id"), pt(w.getJSONArray("a")), pt(w.getJSONArray("b")), w.optDouble("thickness", 0.2).toFloat())
        }
        val zones = o.getJSONArray("zones")
        val plan = o.optJSONObject("plan")?.let { p ->
            val openings = p.optJSONArray("openings")
            val solids = p.optJSONArray("solids")
            MapPlan(
                walls = walls(p.optJSONArray("walls")),
                windows = walls(p.optJSONArray("windows")),
                openings = if (openings == null) emptyList() else (0 until openings.length()).map { i ->
                    val d = openings.getJSONObject(i)
                    PlanOpening(d.getString("id"), pt(d.getJSONArray("a")), pt(d.getJSONArray("b")), d.optString("kind", "single"), if (d.optInt("side", 1) >= 0) 1 else -1)
                },
                solids = if (solids == null) emptyList() else (0 until solids.length()).map { i ->
                    val s = solids.getJSONObject(i)
                    PlanSolid(s.getString("id"), poly(s.getJSONArray("polygon")))
                },
            )
        }
        // 앵커 실측 좌표(앵커 좌표계) → 도면 좌표 → 지도 단위. 웹처럼 앱도 지도에 그리지 않는다(값만 읽어 둔다)
        val anchors = o.optJSONObject("anchorsMeasured")?.let { am ->
            val tr = o.optJSONObject("mapTransform")
            val tx = tr?.optDouble("tx", 0.0) ?: 0.0; val ty = tr?.optDouble("ty", 0.0) ?: 0.0; val rot = tr?.optDouble("rotDeg", 0.0) ?: 0.0
            am.keys().asSequence().sorted().map { id ->
                val a = am.getJSONArray(id)
                val (mx, my) = CommonLayout.anchorToMap(tx, ty, rot, a.getDouble(0), a.getDouble(1))
                val u = CommonLayout.toUnit(mx, my, minX, maxY)
                MapPoint(id, "앵커 $id", u.x, u.y)
            }.toList()
        } ?: emptyList()
        val width = (maxX - minX).toFloat()
        val height = (maxY - minY).toFloat()
        return FloorMap(
            name = o.optString("name", "실험실"),
            width = width, height = height, metersPerUnit = 1f,
            outer = Rect(0f, 0f, width, height),
            rooms = emptyList(),
            anchors = anchors,
            originUnit = CommonLayout.originUnit(minX, maxY),
            yUp = true,
            zones = (0 until zones.length()).map { i ->
                val z = zones.getJSONObject(i)
                MapZone(z.getString("id"), z.optString("kind", "room"), z.optString("label", ""), poly(z.getJSONArray("polygon")))
            },
            plan = plan,
            configVersion = o.optString("configVersion", ""),
        )
    }

    /** 옛 형식(map_ward.json): 안내도 픽셀 단위 사각형 방 */
    fun fromLegacy(o: JSONObject): FloorMap {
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
// 앱 테마 색을 그대로 쓴다. 테마를 바꾸면 지도도 같이 바뀐다
private val WallColor = Gray500
private val WallDark = Gray700
private val CorridorColor = Gray100
private val RoomFill = White
private val StairFill = RedLight
private val ElevatorFill = Gray200
private val ToiletFill = BlueLight
private val UtilityFill = Gray100
private val PageFill = PageBackground
private val GlassColor = Color(0xFF9DBCE8)
private val LabelColor = Gray700
private val LabelText = Gray900         // 핀 이름표 글자
private val LabelBorder = Gray300       // 핀 이름표 테두리
private val AlertColor = Red            // 이 색 핀은 경보 중(MapScreen 이 정한다): 이름표를 채우고 둘레에 원

private fun fillFor(kind: String): Color = when (kind) {
    "stair", "exit" -> StairFill
    "elevator", "solid" -> ElevatorFill
    "toilet" -> ToiletFill
    "utility", "corridor" -> UtilityFill
    else -> RoomFill
}

/**
 * 지도 화면. 구역·벽·문(또는 옛 형식의 방)을 그리고, markers(폰·태그 위치)를 그 위에 올린다. 앵커 자리는 그리지 않는다.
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
            // 처음 크기를 알게 될 때, 그리고 크기가 바뀔 때(폴드를 펼치거나 접을 때) 전체 보기로 다시 맞춘다.
            // 바뀐 크기에 예전 배율을 그대로 쓰면 펼친 화면에서 지도가 작게 한쪽에 남는다
            .onSizeChanged { if (it != viewSize || scale == 0f) { viewSize = it; reset() } }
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
        fun toScreen(o: Offset) = toScreen(o.x, o.y)
        fun toScreen(r: Rect) = Rect(toScreen(r.left, r.top), toScreen(r.right, r.bottom))

        // 구역 이름(호실·복도·화장실 등) 9sp. 12sp 는 환자 이름표·도면 선과 겹쳐 보여 줄였다
        val labelStyle = TextStyle(fontFamily = Pretendard, fontSize = 9.sp, color = LabelColor, textAlign = TextAlign.Center, lineHeight = 11.sp, fontWeight = FontWeight.Medium)
        val outer = toScreen(map.outer)

        if (map.zones.isNotEmpty()) {
            // ---- 공통 도면: 구역 → 벽체 → 벽 → 창 → 문 ----
            drawRect(PageFill, outer.topLeft, outer.size)
            val zoneLine = Stroke(width = 0.8.dp.toPx())
            for (z in map.zones) {
                val path = polygonPath(z.polygon.map { toScreen(it) })
                drawPath(path, fillFor(z.kind))
                drawPath(path, WallColor.copy(alpha = 0.35f), style = zoneLine)
            }
            map.plan?.let { plan ->
                for (solid in plan.solids) {
                    val path = polygonPath(solid.polygon.map { toScreen(it) })
                    drawPath(path, ElevatorFill)
                    drawPath(path, WallDark, style = Stroke(width = 1.dp.toPx()))
                }
                fun wallPx(t: Float) = max(t * s, 1.5.dp.toPx())
                for (w in plan.walls) drawLine(WallDark, toScreen(w.a), toScreen(w.b), wallPx(w.thickness), StrokeCap.Butt)
                for (w in plan.windows) {
                    // 벽을 끊고 유리 선 세 줄(웹 FloorPlanLayer 와 같다)
                    drawLine(PageFill, toScreen(w.a), toScreen(w.b), wallPx(w.thickness) + 1f, StrokeCap.Butt)
                    val n = normal(w.a, w.b, 1)
                    for (k in listOf(-w.thickness / 2f, 0f, w.thickness / 2f)) {
                        drawLine(GlassColor, toScreen(w.a + n * k), toScreen(w.b + n * k), 1.dp.toPx())
                    }
                }
                for (d in plan.openings) drawOpening(d, s, ::toScreen)
            }
            // 구역 이름은 벽·창·문을 다 그린 뒤, 그 선들과 겹치지 않는 자리에 놓는다.
            // 세로는 위 → 아래 → 가운데(가운데는 환자 마커가 서는 자리라 마지막), 가로는 가운데 → 왼쪽 → 오른쪽 순으로 찾는다
            // (처치실처럼 문이 칸 가운데를 쓸고 가면 옆으로 비킨다). 빈 자리가 없으면(간호사실처럼 좁은 칸에 큰 문)
            // 위 가운데에 두되 글자 뒤에 칸 바탕색을 깔아 선이 글자를 가로지르지 않게 한다
            val obstacles = map.plan?.let { planObstacles(it, s, ::toScreen) }.orEmpty()
            val gap = 2.dp.toPx()
            for (z in map.zones) {
                val r = toScreen(z.bounds)
                val layout = textMeasurer.measure(z.label, labelStyle)
                val w = layout.size.width.toFloat(); val h = layout.size.height.toFloat()
                if (w + 6.dp.toPx() > r.width || h + 4.dp.toPx() > r.height) continue
                val pad = 6.dp.toPx()
                val tops = listOf(r.top + pad, r.bottom - pad - h, r.center.y - h / 2f).filter { it >= r.top && it + h <= r.bottom }
                val lefts = listOf(r.center.x - w / 2f, r.left + pad, r.right - pad - w).filter { it >= r.left && it + w <= r.right }
                val spots = tops.flatMap { t -> lefts.map { l -> Offset(l, t) } }
                fun box(o: Offset) = Rect(o.x - gap, o.y - gap, o.x + w + gap, o.y + h + gap)
                val clear = spots.firstOrNull { o -> obstacles.none { it.hits(box(o)) } }
                val spot = clear ?: spots.firstOrNull() ?: continue
                if (clear == null) drawRoundRect(fillFor(z.kind), box(spot).topLeft, box(spot).size, CornerRadius(gap))
                drawText(layout, topLeft = spot)
            }
        } else {
            // ---- 옛 형식: 바닥(복도)과 사각형 방 ----
            drawRect(CorridorColor, outer.topLeft, outer.size)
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
        }

        // ---- 마커(폰·태그 위치): 물방울 핀. 핀 끝이 실제 위치 ----
        val markerStyle = TextStyle(fontFamily = Pretendard, fontSize = 11.sp, color = LabelText, fontWeight = FontWeight.Bold)
        val headR = 9.dp.toPx()        // 핀 머리 반지름
        val tipGap = headR * 2.1f      // 핀 끝 ~ 머리 가운데
        for (m in markers) {
            val p = toScreen(m.x, m.y)
            m.link?.let { drawLine(m.color.copy(alpha = 0.6f), p, toScreen(it.x, it.y), 2.dp.toPx()) }
            val alert = m.color == AlertColor
            if (alert) drawCircle(m.color.copy(alpha = 0.22f), 20.dp.toPx(), p)   // 경보 중이면 둘레에 옅은 원
            val head = Offset(p.x, p.y - tipGap)
            val pin = pinPath(p, head, headR)
            drawPath(pin, m.color)
            drawPath(pin, Color.White, style = Stroke(1.5.dp.toPx()))
            drawCircle(Color.White, headR * 0.42f, head)
            // 이름표: 핀 위에 흰 둥근 바탕 + 진한 글자. 경보 중이면 핀 색 바탕 + 흰 글자
            val layout = textMeasurer.measure(m.label, if (alert) markerStyle.copy(color = Color.White) else markerStyle)
            val padX = 8.dp.toPx()
            val padY = 3.dp.toPx()
            val bw = layout.size.width + padX * 2
            val bh = layout.size.height + padY * 2
            val top = head.y - headR - 5.dp.toPx() - bh
            val radius = CornerRadius(bh / 2f)
            drawRoundRect(if (alert) m.color else Color.White, Offset(p.x - bw / 2f, top), Size(bw, bh), radius)
            if (!alert) drawRoundRect(LabelBorder, Offset(p.x - bw / 2f, top), Size(bw, bh), radius, style = Stroke(1.dp.toPx()))
            drawText(layout, topLeft = Offset(p.x - layout.size.width / 2f, top + padY))
        }
    }
}

/**
 * 물방울 핀: 끝(tip)에서 머리 원(head, r)에 그은 두 접선 + 위쪽 원호.
 * 접점은 머리 가운데에서 끝 방향(아래, 90°) ± acos(r / d) 자리. 원호는 왼쪽 접점에서 위를 돌아 오른쪽 접점까지
 */
private fun pinPath(tip: Offset, head: Offset, r: Float): Path = Path().apply {
    val phi = Math.toDegrees(kotlin.math.acos((r / (tip.y - head.y)).toDouble())).toFloat()
    moveTo(tip.x, tip.y)
    arcTo(Rect(head, r), 90f + phi, 360f - 2 * phi, false)
    close()
}

private fun polygonPath(points: List<Offset>): Path = Path().apply {
    if (points.isEmpty()) return@apply
    moveTo(points[0].x, points[0].y)
    for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
    close()
}

/** a→b 방향의 단위 벡터 */
private fun dir(a: Offset, b: Offset): Offset {
    val d = b - a
    val l = hypot(d.x, d.y).takeIf { it > 0f } ?: 1f
    return Offset(d.x / l, d.y / l)
}

/**
 * a→b 벽의 법선(side 쪽). 지도 단위는 y 가 아래로 늘어나므로(화면과 같음) 공통 도면(y 위)의 side 와 방향을 맞추려고 부호를 뒤집는다.
 * 웹: n = (−u.y·side, u.x·side) (y 위 좌표계). 여기(y 아래): n = (u.y·side, −u.x·side)
 */
private fun normal(a: Offset, b: Offset, side: Int): Offset {
    val u = dir(a, b)
    return Offset(u.y * side, -u.x * side)
}

/** 문: 벽을 끊고 문짝을 그린다. 미닫이는 벽과 나란한 문짝, 여닫이는 문짝 + 1/4 원호(웹 FloorPlanLayer 와 같은 모양) */
private fun DrawScope.drawOpening(d: PlanOpening, s: Float, toScreen: (Offset) -> Offset) {
    val u = dir(d.a, d.b)
    val n = normal(d.a, d.b, d.side)
    val l = hypot((d.b - d.a).x, (d.b - d.a).y)
    val leaf = 1.5.dp.toPx()
    // 트인 구간: 벽보다 조금 두껍게 바탕색으로 덮는다
    drawLine(PageFill, toScreen(d.a), toScreen(d.b), max(0.3f * s, 3.dp.toPx()), StrokeCap.Butt)
    if (d.kind == "sliding") {
        val off = 0.14f
        val sPt = d.a + n * off - u * 0.15f
        val ePt = d.b + n * off - u * 0.15f
        drawLine(WallDark, toScreen(sPt), toScreen(ePt), leaf, StrokeCap.Round)
        return
    }
    val leaves = if (d.kind == "double") listOf(Triple(d.a, u, l / 2f), Triple(d.b, Offset(-u.x, -u.y), l / 2f)) else listOf(Triple(d.a, u, l))
    for ((h, dirV, r) in leaves) {
        val open = h + n * r
        drawLine(WallDark, toScreen(h), toScreen(open), leaf, StrokeCap.Round)
        val arc = Path()
        for (i in 0..16) {
            val t = (PI / 2 * i / 16).toFloat()
            val p = toScreen(h + dirV * (cos(t) * r) + n * (sin(t) * r))
            if (i == 0) arc.moveTo(p.x, p.y) else arc.lineTo(p.x, p.y)
        }
        drawPath(arc, WallColor, style = Stroke(width = 0.8.dp.toPx()))
    }
}

/** 지도 글자가 피해야 하는 도면 선(화면 좌표). 선분은 굵기의 절반만큼, 문 열림 자리는 사각형으로 */
private sealed interface Obstacle {
    fun hits(box: Rect): Boolean
    data class Segment(val a: Offset, val b: Offset, val halfWidth: Float) : Obstacle {
        override fun hits(box: Rect): Boolean = segmentHitsRect(a, b, box.inflate(halfWidth))
    }
    data class Area(val rect: Rect) : Obstacle {
        override fun hits(box: Rect): Boolean = rect.overlaps(box)
    }
}

/** 벽·창(선분)과 문(트인 구간 + 여닫이 문짝이 쓸고 가는 자리)을 화면 좌표 장애물로 */
private fun DrawScope.planObstacles(plan: MapPlan, s: Float, toScreen: (Offset) -> Offset): List<Obstacle> {
    val out = mutableListOf<Obstacle>()
    for (w in plan.walls + plan.windows) out += Obstacle.Segment(toScreen(w.a), toScreen(w.b), max(w.thickness * s, 1.5.dp.toPx()) / 2f)
    for (d in plan.openings) {
        val n = normal(d.a, d.b, d.side)
        val l = hypot((d.b - d.a).x, (d.b - d.a).y)
        val pts = listOf(d.a, d.b, d.a + n * l, d.b + n * l).map(toScreen)
        out += Obstacle.Area(Rect(pts.minOf { it.x }, pts.minOf { it.y }, pts.maxOf { it.x }, pts.maxOf { it.y }))
    }
    return out
}

/** 선분 a-b 가 사각형과 닿는지(끝점이 안에 있거나 네 변 중 하나와 교차) */
private fun segmentHitsRect(a: Offset, b: Offset, r: Rect): Boolean {
    if (r.contains(a) || r.contains(b)) return true
    val c = listOf(r.topLeft, r.topRight, r.bottomRight, r.bottomLeft)
    return (0 until 4).any { i -> segmentsCross(a, b, c[i], c[(i + 1) % 4]) }
}

private fun segmentsCross(p1: Offset, p2: Offset, p3: Offset, p4: Offset): Boolean {
    fun cross(o: Offset, a: Offset, b: Offset) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
    val d1 = cross(p3, p4, p1); val d2 = cross(p3, p4, p2); val d3 = cross(p1, p2, p3); val d4 = cross(p1, p2, p4)
    return ((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))
}

/** 승강기 칸의 X 표시 (안내도와 같은 기호) */
private fun DrawScope.drawElevatorX(r: Rect) {
    val st = 1.dp.toPx()
    drawLine(WallColor, r.topLeft, r.bottomRight, st)
    drawLine(WallColor, r.topRight, r.bottomLeft, st)
}

/**
 * 서버가 보낸 미터 좌표를 지도 단위로 바꾼다. originUnit이 서버 (0, 0).
 * 공통 도면은 metersPerUnit 1, y 위(yUp)라 지도 단위 y 는 maxY − y 가 된다.
 * 옛 형식(221호 원점, 0.04 m/단위)의 왕복 검증은 FloorMapTransformTest·embedded/uwb/positioning/roundtrip.py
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
