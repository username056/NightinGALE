package com.nightingale.staff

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
import com.nightingale.staff.data.WardStore
import com.nightingale.staff.ble.LinkParams
import com.nightingale.staff.ble.TagLink
import com.nightingale.staff.record.CaptureQueue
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
import java.time.Duration
import java.time.Instant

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
        { patientId, tag, endedAt -> followupAlertFor(patientId, tag, endedAt) },
        { alertsReady() },
    )
    val link = TagLink(appContext)
    /** 웹·위치 서버와 같은 공통 도면(frontend/src/mocks/data/lab-layout.json 복사본). 서버 좌표(m)가 그대로 찍힌다 */
    val map: FloorMap = FloorMapLoader.load(appContext, "lab-layout.json")

    init {
        // 새 경보 → 소리·진동 (앱이 켜져 있을 때만. 푸시는 2차)
        scope.launch { store.newEvents.collect { notify(it) } }
        // 다시 연결되면(스냅샷 = 최신 경보 목록) 붙일 경보를 못 정해 미뤄 둔 녹음을 보낸다
        scope.launch {
            store.state.map { it.connection == CONNECTED }.distinctUntilChanged().collect { if (it) captures.onAlertsReady() }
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

    /** 스냅샷을 받아 실시간으로 이어진 상태. 이때만 열린 경보 목록을 믿을 수 있다 */
    private fun alertsReady(): Boolean = store.state.value.connection == CONNECTED

    /** 지금 근접 감시 중인 방문 태그의 서버 코드. 태그를 하나만 감시한다 */
    private fun currentTagCode(): String? = settings.proximityTagAddress.takeIf { it.isNotBlank() }?.let(::tagCode)

    /** 방문(환자·태그)이 이 경보와 같은 대상인지. 둘 다 환자를 알면 환자로, 한쪽이라도 모르면 태그로 맞춘다 */
    private fun sameTarget(e: SafetyEvent, patientId: String, tag: String?): Boolean =
        if (patientId.isNotBlank() && e.emrPatientId.isNotBlank()) e.emrPatientId == patientId
        else tag != null && e.tagId == tag

    /**
     * 녹음을 붙일 낙상 경보. 같은 대상의 열린 낙상 경보 중 녹음이 끝나기 전에 난 가장 최근 것.
     * 경보당 후속 기록은 하나라, 이미 다른 구술이 붙은 경보면 서버가 라운딩으로 받는다.
     */
    private fun followupAlertFor(patientId: String, tag: String?, endedAt: String): String? {
        val ended = runCatching { Instant.parse(endedAt) }.getOrNull()
        val s = store.state.value
        return (s.openEvents + s.history)
            .asSequence()
            .distinctBy { it.id }
            .filter { it.kind.lowercase().startsWith("fall") }
            .filter { it.closedAt == null && it.status != "closed" && it.result != "NOT_FALL" }
            .filter { sameTarget(it, patientId, tag) }
            .filter { e ->
                // 태그·폰 시계 차이를 감안해 녹음이 끝난 뒤 2분 안에 난 경보까지 본다
                val occurred = runCatching { Instant.parse(e.occurredAt) }.getOrNull()
                ended == null || occurred == null || !occurred.isAfter(ended.plus(CLOCK_TOLERANCE))
            }
            .maxByOrNull { runCatching { Instant.parse(it.occurredAt) }.getOrDefault(Instant.EPOCH) }
            ?.id
    }

    /** "낙상 아님"을 누른 경보와 같은 대상(환자·태그)의 녹음만 지운다. 다른 환자 녹음은 그대로 둔다 */
    fun cancelRecordingFor(e: SafetyEvent, reason: String): Boolean =
        recorder.cancel(reason) { rec -> sameTarget(e, rec.emrPatientId.orEmpty(), currentTagCode()) }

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
        private val CLOCK_TOLERANCE: Duration = Duration.ofMinutes(2)
        @Volatile private var instance: AppContainer? = null
        fun get(context: Context): AppContainer =
            instance ?: synchronized(this) { instance ?: AppContainer(context).also { instance = it } }
    }
}
