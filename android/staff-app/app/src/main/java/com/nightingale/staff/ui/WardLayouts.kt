package com.nightingale.staff.ui

import com.nightingale.staff.data.Patient
import com.nightingale.staff.data.Position
import com.nightingale.staff.data.WardState
import org.json.JSONArray
import org.json.JSONObject

/*
 * 병동 지도(2·3·4병동). 웹(frontend/src/features/map/extension.ts, features/demo-ward/demoWards.ts)과 같게 만든다.
 *  - 2병동: 공통 도면(assets/lab-layout.json) 동쪽(x 19.5~32.5)에 223·224호·복도·간호사실·처치실을 붙인 지도.
 *    기존 구역·좌표는 그대로 두고 바깥에만 더하므로 서버 위치 좌표는 그대로 찍힌다(서버는 붙인 구역을 모른다)
 *  - 3·4병동: 같은 지도에 병실 이름만 층 번호로 바꾼다(221호 → 321호). 서버에 없는 시연용 병동이라 목 환자를 세워 보인다
 */
object WardLayouts {
    private const val EAST = 32.5

    /** 공통 도면 JSON 에 동쪽 구역·벽·문·창을 붙인 새 JSON 을 돌려준다(웹 extendLayout 과 같은 값) */
    fun extend(src: JSONObject): JSONObject {
        val o = JSONObject(src.toString())
        val b = o.getJSONArray("bounds")
        val minX = b.getDouble(0); val maxY = b.getDouble(3)
        o.put("bounds", JSONArray(listOf(minX, b.getDouble(1), EAST, maxY)))
        val zones = o.getJSONArray("zones")
        zones.put(zone("ext-room-223", "room", "223호", 19.5, 0.0, 26.0, 8.1))
        zones.put(zone("ext-room-224", "room", "224호", 26.0, 0.0, EAST, 8.1))
        zones.put(zone("ext-corridor", "corridor", "복도", 19.5, 8.1, EAST, 10.6))
        zones.put(zone("ext-nurse-station", "room", "간호사실", 19.5, 10.6, 26.5, 13.6))
        zones.put(zone("ext-treatment", "room", "처치실", 26.5, 10.6, EAST, 13.6))

        val plan = o.getJSONObject("plan")
        val oldWalls = plan.getJSONArray("walls")
        val walls = JSONArray()
        for (i in 0 until oldWalls.length()) {
            val w = oldWalls.getJSONObject(i)
            if (w.getString("id") !in listOf("outer-bottom", "outer-top", "outer-right")) walls.put(w)
        }
        // 바깥 벽을 동쪽 끝까지 늘린다. 예전 오른쪽 벽은 복도 자리만 터서 이어지게
        walls.put(wall("outer-bottom", minX, 0.0, EAST, 0.0, 0.25))
        walls.put(wall("outer-top", EAST, 13.6, minX, 13.6, 0.25))
        walls.put(wall("outer-right", EAST, 0.0, EAST, 13.6, 0.25))
        walls.put(wall("toilet-right", 19.5, 0.0, 19.5, 8.1, 0.25))
        walls.put(wall("block-right", 19.5, 10.6, 19.5, 13.6, 0.25))
        // 223·224호
        walls.put(wall("room223-224", 26.0, 0.0, 26.0, 8.1))
        walls.put(wall("room223-front-left", 19.5, 8.1, 24.6, 8.1))
        walls.put(wall("room223-front-right", 25.5, 8.1, 26.0, 8.1))
        walls.put(wall("room224-front-left", 26.0, 8.1, 31.1, 8.1))
        walls.put(wall("room224-front-right", 32.0, 8.1, EAST, 8.1))
        // 간호사실·처치실
        walls.put(wall("station-front-left", 19.5, 10.6, 21.5, 10.6))
        walls.put(wall("station-front-right", 24.5, 10.6, 26.5, 10.6))
        walls.put(wall("treatment-front-left", 26.5, 10.6, 27.2, 10.6))
        walls.put(wall("treatment-front-right", 28.4, 10.6, EAST, 10.6))
        walls.put(wall("station-treatment", 26.5, 10.6, 26.5, 13.6))
        plan.put("walls", walls)

        val openings = plan.optJSONArray("openings") ?: JSONArray()
        openings.put(opening("door-223", 24.6, 8.1, 25.5, 8.1, "sliding", -1))
        openings.put(opening("door-224", 31.1, 8.1, 32.0, 8.1, "sliding", -1))
        openings.put(opening("door-station", 21.5, 10.6, 24.5, 10.6, "double", 1))
        openings.put(opening("door-treatment", 27.2, 10.6, 28.4, 10.6, "swing", 1))
        plan.put("openings", openings)

        val windows = plan.optJSONArray("windows") ?: JSONArray()
        windows.put(wall("win-223", 20.6, 0.0, 24.8, 0.0, 0.25))
        windows.put(wall("win-224", 27.1, 0.0, 31.3, 0.0, 0.25))
        plan.put("windows", windows)
        return o
    }

    /** 병실 이름(2xx호)을 그 층 번호로 바꾼 새 JSON(웹 relabelForFloor 와 같다) */
    fun relabelForFloor(src: JSONObject, level: Int): JSONObject {
        val o = JSONObject(src.toString())
        val zones = o.getJSONArray("zones")
        for (i in 0 until zones.length()) {
            val z = zones.getJSONObject(i)
            z.put("label", z.optString("label").replace(Regex("^2(\\d\\d)호$"), "$level$1호"))
        }
        return o
    }

    private fun zone(id: String, kind: String, label: String, x0: Double, y0: Double, x1: Double, y1: Double) =
        JSONObject().put("id", id).put("kind", kind).put("label", label)
            .put("polygon", JSONArray(listOf(JSONArray(listOf(x0, y0)), JSONArray(listOf(x1, y0)), JSONArray(listOf(x1, y1)), JSONArray(listOf(x0, y1)))))

    private fun wall(id: String, ax: Double, ay: Double, bx: Double, by: Double, thickness: Double = 0.15) =
        JSONObject().put("id", id).put("a", JSONArray(listOf(ax, ay))).put("b", JSONArray(listOf(bx, by))).put("thickness", thickness)

    private fun opening(id: String, ax: Double, ay: Double, bx: Double, by: Double, kind: String, side: Int) =
        JSONObject().put("id", id).put("a", JSONArray(listOf(ax, ay))).put("b", JSONArray(listOf(bx, by))).put("kind", kind).put("side", side)
}

/** 시연용 병동의 목 환자. 위치(at, m)는 움직이지 않는다 */
data class DemoPatient(val id: String, val name: String, val zoneId: String, val bed: Int?, val fallHighRisk: Boolean, val x: Double, val y: Double)

data class DemoWard(val level: Int, val name: String, val patients: List<DemoPatient>)

/** 웹 DEMO_WARDS 와 같은 목 환자(3·4병동 4명씩). 자리·병실은 웹과 같고, 이름만 웹(정OO 처럼 가림) 대신 2병동처럼 성은 같은 가명 전체 이름을 쓴다 */
val DemoWards: Map<String, DemoWard> = mapOf(
    "3병동" to DemoWard(
        3, "3병동",
        listOf(
            DemoPatient("D3-01", "정순자", "room-101", 1, true, 9.6, 3.0),
            DemoPatient("D3-02", "한영수", "room-101", 2, false, 12.4, 3.0),
            DemoPatient("D3-03", "윤복희", "room-303", 1, false, 3.6, 3.0),
            DemoPatient("D3-04", "오정남", "lounge", null, true, -2.4, 10.0),
        ),
    ),
    "4병동" to DemoWard(
        4, "4병동",
        listOf(
            DemoPatient("D4-01", "서말순", "room-101", 1, true, 11.0, 3.2),
            DemoPatient("D4-02", "문춘식", "ext-room-223", 1, false, 22.7, 3.0),
            DemoPatient("D4-03", "장옥자", "ext-room-224", 2, true, 29.2, 3.0),
            DemoPatient("D4-04", "임덕배", "corridor", null, false, 16.0, 9.3),
        ),
    ),
)

/** 목 환자의 병실 이름: 병실 구역이면 그 구역 이름, 아니면(휴게실·복도) 웹처럼 층 번호 + 21~24호 */
fun DemoWard.roomLabelOf(p: DemoPatient, map: FloorMap): String {
    val z = map.zones.firstOrNull { it.id == p.zoneId }
    return if (z?.kind == "room") z.label else "$level${listOf("21", "22", "23", "24")[patients.indexOf(p) % 4]}호"
}

/** 구역 코드 → 이름. 서버 도면([WardState.layout], 가짜 서버만 준다)에서 먼저 찾고, 없으면 앱 지도([map])에서 찾는다 */
fun zoneLabelOf(st: WardState, map: FloorMap, zoneId: String?): String? =
    st.zoneLabel(zoneId) ?: zoneId?.let { id -> map.zones.firstOrNull { it.id == id }?.label }

/** 시연용 목 마커 자리(m, 웹 features/map/demoPositions.ts 와 같다). 병실별 자리는 앞 사람부터 차례로 쓴다 */
private val DemoRoomSlots: Map<String, List<Pair<Double, Double>>> = mapOf("222호" to listOf(2.1 to 3.0, 5.2 to 3.0))
private const val DemoLoungeZone = "lounge"
private val DemoLoungeSlots = listOf(-2.4 to 9.6, -2.4 to 11.6)

/**
 * 웹 withDemoPositions 와 같다(진짜 서버일 때 쓴다): 태그가 없어 위치가 오지 않는 환자를 정해 둔 자리에 세운다.
 * 222호 환자는 222호 침상 쪽 자리, 자리가 없는 환자(221호 등)는 휴게실. 실제 위치가 온 환자는 건드리지 않는다.
 * 자리는 환자 ID 순으로 나눈다(웹은 서버 명단 순서 = EMR 명단 순서 P-0001… 이고, 앱 명단은 태그 단 환자가 먼저라 순서가 달라서)
 */
fun withDemoPositions(positions: Collection<Position>, patients: List<Patient>, map: FloorMap, nowIso: String): List<Position> {
    val placed = positions.mapNotNull { it.emrPatientId }.toSet()
    val lounge = map.zones.firstOrNull { it.id == DemoLoungeZone }
    val used = mutableMapOf<String, Int>()
    var loungeUsed = 0
    val extra = mutableListOf<Position>()
    for (p in patients.sortedBy { it.emrPatientId }) {
        if (p.emrPatientId in placed) continue
        val room = map.zones.firstOrNull { it.label == p.roomLabel }
        val slots = DemoRoomSlots[p.roomLabel].orEmpty()
        val i = used[p.roomLabel] ?: 0
        val (xy, zoneId) = when {
            room != null && i < slots.size -> { used[p.roomLabel] = i + 1; slots[i] to room.id }
            lounge != null && loungeUsed < DemoLoungeSlots.size -> DemoLoungeSlots[loungeUsed++] to lounge.id
            else -> continue
        }
        extra += Position("demo-${p.emrPatientId}", "patient_tag", p.emrPatientId, xy.first, xy.second, zoneId, "valid", nowIso)
    }
    return positions.toList() + extra
}
