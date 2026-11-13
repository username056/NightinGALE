package com.nightingale.staff

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.nightingale.staff.ui.AppRoot
import com.nightingale.staff.ui.SplashScreen
import com.nightingale.staff.ui.theme.NightinGALEStaffTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 시스템 시작 화면(같은 배경·같은 자리의 초록 십자가)을 흐리게 지우지 않고 바로 뺀다.
        // 앱 첫 화면이 그려진 뒤 불리므로, 똑같이 생긴 SplashScreen 으로 끊김 없이 이어진다
        splashScreen.setOnExitAnimationListener { it.remove() }
        enableEdgeToEdge()
        setContent {
            NightinGALEStaffTheme {
                Box(Modifier.fillMaxSize()) {
                    // 앱을 새로 켤 때만. 화면 회전·폴드 펼침으로 다시 그려질 때는 다시 띄우지 않는다
                    var showSplash by rememberSaveable { mutableStateOf(true) }
                    // 지도 화면(앱 준비·홈 화면 만들기)은 대기화면 선이 다 차오른 뒤에 만든다. 처음부터 같이 만들면
                    // 그동안(에뮬레이터 약 1초) 첫 화면이 안 그려져 시스템 시작 화면의 십자만 멈춰 보이다가 선이 차올랐다.
                    // 다 차오른 로고가 머무는 동안 아래에 지도 화면을 그려 두고, 대기화면이 흐려지면 지도가 드러난다
                    var mainReady by rememberSaveable { mutableStateOf(false) }
                    if (mainReady || !showSplash) AppRoot(AppContainer.get(this@MainActivity))
                    if (showSplash) SplashScreen(onFilled = { mainReady = true }) { showSplash = false }
                }
            }
        }
    }
}
