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
    val map: FloorMap = FloorMapLoader.load(appContext, "map_ward.json")

    init {
        // 새 경보 → 소리·진동 (앱이 켜져 있을 때만. 푸시는 2차)
        scope.launch { store.newEvents.collect { notify(it) } }
        // 방문 시작 훅: 구술(STT) 코드가 들어오면 여기서 녹음을 시작한다
        proximity.onVisitStart = { }
    }

    fun reconnect() = store.connect(settings.wardId)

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
