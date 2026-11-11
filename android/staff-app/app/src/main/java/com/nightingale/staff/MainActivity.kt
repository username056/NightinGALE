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
        val container = AppContainer.get(this)
        setContent {
            NightinGALEStaffTheme {
                Box(Modifier.fillMaxSize()) {
                    // 지도 화면을 먼저 그려 두고 대기화면을 위에 덮는다. 대기화면이 흐려지면 지도가 드러난다
                    AppRoot(container)
                    // 앱을 새로 켤 때만. 화면 회전·폴드 펼침으로 다시 그려질 때는 다시 띄우지 않는다
                    var showSplash by rememberSaveable { mutableStateOf(true) }
                    if (showSplash) SplashScreen { showSplash = false }
                }
            }
        }
    }
}
