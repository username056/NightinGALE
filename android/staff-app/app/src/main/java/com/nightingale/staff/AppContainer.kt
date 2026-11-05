package com.nightingale.staff

import android.content.Context
import android.media.RingtoneManager
import android.os.VibrationEffect
import android.os.VibratorManager
import com.nightingale.staff.data.FakeApi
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
        val key = settings.serverUrl + "|" + settings.token
        if (remote == null || remoteKey != key) { remote = RemoteApi(settings.serverUrl, settings.token); remoteKey = key }
        return remote!!
    }

    val store = WardStore(scope) { api() }
    val ranger = TagRanger(appContext)
    val proximity = ProximityMonitor(scope, ranger, settings, store)
    val recorder = VisitRecorder(appContext)
    val captures = CaptureQueue(appContext, scope, settings)
    val link = TagLink(appContext)
    val map: FloorMap = FloorMapLoader.load(appContext, "map_ward.json")

    init {
        // 새 경보 → 소리·진동 (앱이 켜져 있을 때만. 푸시는 2차)
        scope.launch { store.newEvents.collect { notify(it) } }
        // 근접 방문 시작 → 녹음 시작, 방문 종료(멀어짐·시간 초과·수동) → 녹음 종료
        proximity.onVisitStart = { v -> if (settings.autoRecord) recorder.start(v) }
        proximity.onVisitEnd = { _, endType -> recorder.stop(endType) }
        // BLE 짝 맺기: 태그가 세션을 열었다고 하면 폰 측거 시작, 끊기면 측거만 멈춤
        link.onReady = { proximity.start() }
        link.onLost = { proximity.pauseRanging("BLE 끊김 · 태그 다시 찾는 중") }
        // 녹음이 끝나면 폰에서 STT·화자 분리. 서버 전송은 아직 없다
        recorder.onRecordingFinished = captures::submit
    }

    fun reconnect() = store.connect(settings.wardId)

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
        @Volatile private var instance: AppContainer? = null
        fun get(context: Context): AppContainer =
            instance ?: synchronized(this) { instance ?: AppContainer(context).also { instance = it } }
    }
}
