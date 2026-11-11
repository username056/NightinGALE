package com.nightingale.staff.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import com.nightingale.staff.R
import kotlinx.coroutines.delay

/** 십자가를 보여 주는 시간 */
private const val HoldMillis = 400

/**
 * 흰 배경과 십자가가 함께 투명해지며 지도 화면으로 넘어가는 시간.
 * 0.3초는 너무 빨라 툭 바뀌는 것처럼 보여, 지도가 서서히 비쳐 보이도록 늘렸다
 */
private const val FadeMillis = 500

/**
 * 앱 시작 대기화면. 흰 배경에 초록 십자가(res/drawable/splash_cross.xml, 100dp)를 화면 정중앙에 잠깐 보여 준 뒤,
 * 흰 배경과 십자가가 함께 투명해지면서 아래에 그려 둔 지도 화면이 드러난다.
 * 시스템 시작 화면(splash_icon.xml)과 모양·자리가 같아 끊김 없이 이어진다.
 * 머묾 0.4 + 투명해짐 0.5초. 앞의 시스템 시작 화면 시간은 기기마다 달라 따로다. 끝나면 [onFinished]
 */
@Composable
fun SplashScreen(onFinished: () -> Unit) {
    val alpha = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        delay(HoldMillis.toLong())
        // 천천히 비치기 시작해 점점 빨리 사라진다
        alpha.animateTo(0f, tween(FadeMillis, easing = FastOutLinearInEasing))
        onFinished()
    }
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { this.alpha = alpha.value }
            .background(colorResource(R.color.splash_background))
            // 대기화면이 떠 있는 동안 아래 지도 화면이 눌리지 않게 터치를 모두 받는다
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(R.drawable.splash_cross), contentDescription = null)
    }
}
