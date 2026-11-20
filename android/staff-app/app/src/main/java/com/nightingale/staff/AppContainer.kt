package com.nightingale.staff

import org.json.JSONObject
import com.nightingale.staff.ui.WardLayouts
import com.nightingale.staff.ui.zoneLabelOf
import android.content.Context
import android.media.RingtoneManager
import android.os.VibrationEffect
import android.os.VibratorManager
import com.nightingale.staff.data.FakeApi
import com.nightingale.staff.data.LoginRequest
import com.nightingale.staff.data.NightingaleApi
import com.nightingale.staff.data.RemoteApi
import com.nightingale.staff.data.SafetyEvent
import com.nightingale.staff.data.Settings
import com.nightingale.staff.data.WardState
import com.nightingale.staff.data.WardStore
import com.nightingale.staff.ble.LinkParams
import com.nightingale.staff.ble.TagLink
import com.nightingale.staff.record.CaptureQueue
import com.nightingale.staff.record.FollowupAlertMatcher
import com.nightingale.staff.record.VisitRecorder
import com.nightingale.staff.ui.FloorMap
import com.nightingale.staff.ui.FloorMapLoader
import com.nightingale.staff.uwb.ProximityMonitor
import com.nightingale.staff.uwb.TagRanger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** 앱 전체 부품을 하나로 묶는 싱글턴. 화면이 바뀌어도 서버 연결·측거 상태가 유지된다 */
class AppContainer private constructor(context: Context) {
    val appContext: Context = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings = Settings(appContext)
    val fake = FakeApi(scope)
    private var remote: RemoteApi? = null
    private var remoteKey = ""

    /** 설정에 따라 가짜 서버 또는 실서버. 주소·토큰이 바뀌면 새로 만든다 */
    fun api(): NightingaleApi {
        if (settings.useFake) { fake.startTicker(); return fake }
        val key = settings.serverUrl + "|" + settings.token + "|" + settings.patientIds
        if (remote == null || remoteKey != key) { remote = RemoteApi(settings.serverUrl, settings.token, settings.patientIdList); remoteKey = key }
        return remote!!
    }

    /** UWB 주소 → 서버 장치 코드. 서버 장치 목록에 주소가 없으면 설정의 태그 장치 코드. 가짜 서버는 주소 그대로 */
    fun tagCode(addr: String): String =
        store.state.value.tagCodeFor(addr, if (settings.useFake) addr else settings.proximityTagCode.ifBlank { addr })

    val store = WardStore(scope) { api() }
    val ranger = TagRanger(appContext)
    val proximity = ProximityMonitor(scope, ranger, settings, store)
    val recorder = VisitRecorder(appContext)
    val captures = CaptureQueue(
        appContext,
        scope,
        settings,
        { api() },
        { addr -> tagCode(addr) },
        { patientId, tag, startedAt, endedAt -> followupAlertFor(patientId, tag, startedAt, endedAt) },
        { alertsReady() },
    )
    val link = TagLink(appContext)
    /** 웹·위치 서버와 같은 공통 도면(frontend/src/mocks/data/lab-layout.json 복사본)에 웹처럼 동쪽 병실·간호사실을 붙인 2병동 지도. 서버 좌표(m)가 그대로 찍힌다 */
    private val labLayout = WardLayouts.extend(JSONObject(appContext.assets.open("lab-layout.json").bufferedReader().readText()))
    val map: FloorMap = FloorMapLoader.fromCommon(labLayout)
    /**
     * 병동 고르기에 따른 지도(웹 건물 구성과 같은 2·3·4병동). 2병동은 위 지도(환자·위치가 있는 병동),
     * 3·4병동은 같은 지도에 병실 이름만 층 번호로 바꾼 시연용 병동(목 환자는 ui/WardLayouts.kt DemoWards)
     */
    /**
     * 구역 코드(room-101 등) → 이름(221호). 서버 도면에서 먼저 찾고(가짜 서버만 도면을 준다), 없으면 앱 내장 2병동 지도에서 찾는다.
     * 진짜 서버는 도면을 주지 않아 코드가 그대로 보였다. 홈 지도도 내장 지도로 그리므로 지도에 적힌 이름과 같다
     */
    fun zoneLabel(st: WardState, zoneId: String?): String? = zoneLabelOf(st, map, zoneId)
    val wardMaps: Map<String, FloorMap> = mapOf(
        "2병동" to map,
        "3병동" to FloorMapLoader.fromCommon(WardLayouts.relabelForFloor(labLayout, 3)),
        "4병동" to FloorMapLoader.fromCommon(WardLayouts.relabelForFloor(labLayout, 4)),
    )

    init {
        // 새 경보 → 소리·진동 (앱이 켜져 있을 때만. 푸시는 2차)
        scope.launch { store.newEvents.collect { notify(it) } }
        // 웹·다른 폰에서 오경보로 닫아도 이 폰의 같은 대상 녹음과 이미 묶인 후속 대기를 함께 정리한다.
        scope.launch {
            store.eventUpdates.collect { e ->
                if (e.result == "NOT_FALL" && FollowupAlertMatcher.isFallKind(e.kind)) {
                    cancelRecordingFromRemoteNotFall(e)
                    captures.cancelFollowup(e.id)
                }
            }
        }
        // 다시 연결돼 이번 연결의 경보 목록을 받으면 붙일 경보를 못 정해 미뤄 둔 녹음을 보낸다
        scope.launch {
            store.state.map { alertsReady(it) }.distinctUntilChanged().collect { if (it) captures.onAlertsReady() }
        }
        // 근접 방문 시작 → 녹음 시작, 방문 종료(멀어짐·시간 초과·수동) → 녹음 종료
        proximity.onVisitStart = { v -> if (settings.autoRecord) recorder.start(v) }
        proximity.onVisitEnd = { _, endType -> recorder.stop(endType) }
        // BLE 짝 맺기: 태그가 세션을 열었다고 하면 폰 측거 시작, 끊기면 측거만 멈춤
        link.onReady = { proximity.start() }
        link.onLost = { proximity.pauseRanging("BLE 끊김 · 태그 다시 찾는 중") }
        // 녹음이 끝나면 폰에서 STT·화자 분리 후 서버에 접수. 서버가 초안을 만들면 받아 둔다(초안 탭·기록 탭)
        recorder.onRecordingFinished = captures::submit
        // 서버 기록은 먼저 비어서 만들어지고 LLM이 항목을 나중에 채운다. 채워질 때까지 10초마다(최대 2분) 다시 받는다
        captures.onDraftReady = { _, draftId ->
            scope.launch {
                repeat(13) { n ->
                    val d = try { api().draft(draftId) } catch (e: Exception) { android.util.Log.w("Capture", "draft $draftId", e); null }
                    if (d != null) store.putDraft(d)
                    val filled = d != null && listOf(d.focus, d.data, d.action, d.response).any { it.isNotBlank() }
                    // 환자 미지정(WAITING_PATIENT)·실패는 더 기다려도 안 채워진다. 환자를 지정하면 charting.draft.ready 로 다시 온다
                    if (filled || d?.status == "copied" || d?.generationState == "WAITING_PATIENT" || d?.generationState == "FAILED") return@launch
                    if (n < 12) kotlinx.coroutines.delay(10_000)
                }
            }
        }
        // 앱을 다시 켜면 폰에 남은 음성 카드에 서버 기록을 다시 붙인다(서버에 연결된 뒤 한 번)
        scope.launch {
            store.state.first { it.connection == CONNECTED }
            captures.resumeServerSync { id ->
                try { store.putDraft(api().draft(id)) } catch (e: Exception) { android.util.Log.w("Capture", "draft $id", e) }
            }
        }
    }

    /**
     * 실시간으로 이어져 있고 이번 연결에서 서버 경보 목록을 받은 상태. 이때만 열린 경보 목록을 믿을 수 있다.
     * 재연결 직후·목록 조회 실패 때는 끊기기 전 경보(stale)가 남아 있을 수 있어 구술을 붙이지 않고 미룬다
     */
    private fun alertsReady(): Boolean = alertsReady(store.state.value)
    private fun alertsReady(s: WardState): Boolean = s.connection == CONNECTED && s.alertsFresh

    /** 지금 근접 감시 중인 방문 태그의 서버 코드. 태그를 하나만 감시한다 */
    private fun currentTagCode(): String? = settings.proximityTagAddress.takeIf { it.isNotBlank() }?.let(::tagCode)

    /**
     * 녹음을 붙일 낙상 경보. 같은 대상의 열린 낙상 경보 중 이 방문이 대응한(녹음 중 낙상이거나 첫 도착) 가장 최근 것. 규칙은 [FollowupAlertMatcher].
     * 경보당 후속 기록은 하나라, 이미 다른 구술이 붙은 경보면 서버가 라운딩으로 받는다.
     * CaptureQueue 는 [alertsReady] 일 때만 부르므로 후보는 이번 연결에서 받은 목록이다.
     */
    private fun followupAlertFor(patientId: String, tag: String?, startedAt: String, endedAt: String): String? {
        val s = store.state.value
        return FollowupAlertMatcher.followupAlertFor(s.openEvents + s.history, patientId, tag, endedAt, startedAt)
    }

    /** 이 폰에서 누른 NOT_FALL은 같은 대상의 진행 중 녹음도 즉시 폐기한다. */
    fun cancelRecordingFor(e: SafetyEvent, reason: String): Boolean =
        recorder.cancel(reason) { rec -> FollowupAlertMatcher.cancelsRecording(e, rec.emrPatientId, currentTagCode()) }

    /** 재연결 목록의 오래된 NOT_FALL은 새 방문 녹음을 지우지 않도록 종료 시각까지 확인한다. */
    private fun cancelRecordingFromRemoteNotFall(e: SafetyEvent): Boolean =
        recorder.cancel("다른 기기에서 낙상 아님") { rec ->
            FollowupAlertMatcher.cancelsActiveRecording(e, rec.emrPatientId, currentTagCode(), rec.startedAtMs)
        }

    /** 실서버인데 토큰이 없으면 연결을 시도하지 않고 로그인을 기다린다 */
    fun reconnect() {
        if (!settings.useFake && settings.token.isBlank()) { store.disconnect("로그인 필요 (설정 탭)"); return }
        store.connect(settings.wardId)
    }

    /** 실서버 로그인. 비밀번호는 저장하지 않고 토큰과 근무자 정보만 설정에 남긴다 */
    suspend fun login(loginId: String, password: String) {
        val r = RemoteApi(settings.serverUrl, null).login(LoginRequest(loginId, password))
        settings.token = r.accessToken
        settings.staffId = r.nurse.staffId
        settings.staffName = r.nurse.name
        settings.wardId = r.nurse.wardId
    }

    /** 앱을 켜면(권한을 받은 뒤) 설정의 태그 주소·내 주소로 근접 감시를 자동으로 시작한다 */
    fun autoStart() { if (settings.autoStart) startProximity() }
    fun autoStop() = stopProximity()

    /**
     * 근접 감시 시작. BLE 방식이면 먼저 태그(NG-TAG-<주소>)에 BLE로 붙어 내 주소·세션·채널·프리앰블을 보내고,
     * 태그가 세션을 열었다고 답하면 그때 폰 측거를 연다. 아니면 바로 연다.
     */
    fun startProximity() {
        if (proximity.state.value.running) return
        if (settings.useBleLink) {
            val p = try {
                LinkParams(TagRanger.parseAddr(settings.myUwbAddress), TagRanger.parseSessionId(settings.uwbSessionId), settings.uwbChannel, settings.uwbPreamble)
            } catch (e: Exception) { proximity.start(); return }   // 설정이 이상하면 ProximityMonitor가 같은 오류를 보여 준다
            link.start(settings.proximityTagAddress, p)
        } else {
            proximity.start()
        }
    }

    fun stopProximity() { link.stop(); proximity.stop() }

    private fun notify(e: SafetyEvent) {
        try {
            RingtoneManager.getRingtone(appContext, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play()
            val vm = appContext.getSystemService(VibratorManager::class.java)
            vm?.defaultVibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400), -1))
        } catch (_: Exception) {}
    }

    companion object {
        private const val CONNECTED = "실시간 연결됨"
        @Volatile private var instance: AppContainer? = null
        fun get(context: Context): AppContainer =
            instance ?: synchronized(this) { instance ?: AppContainer(context).also { instance = it } }
    }
}
