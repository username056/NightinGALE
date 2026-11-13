package com.nightingale.staff.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import com.nightingale.staff.R
import kotlinx.coroutines.delay

/** 심전도 선이 왼쪽부터 끝까지 차오르는 시간 */
private const val FillMillis = 900

/** 다 차오른 로고를 보여 주는 시간 */
private const val HoldMillis = 250

/**
 * 흰 배경과 로고가 함께 투명해지며 지도 화면으로 넘어가는 시간.
 * 0.3초는 너무 빨라 툭 바뀌는 것처럼 보여, 지도가 서서히 비쳐 보이도록 늘렸다
 */
private const val FadeMillis = 500

/** 로고 기호 크기(ic_logo_symbol 555x524 비율). 시스템 시작 화면(splash_icon.xml)과 같다 */
private val SymbolW = 120.dp
private val SymbolH = 113.3.dp

/** 차오르는 앞머리를 흐리게 번지게 하는 너비(기호 너비에 대한 비율) */
private const val SoftEdge = 0.18f

/** 기호 안에서 가로선이 시작하는 x(기호 너비에 대한 비율, 원본 그림 150px / 555px 쯤) */
private const val LineStart = 0.2f

/**
 * 앱 시작 대기화면. 흰 배경 화면 정중앙에 로고 기호(십자 + 심전도 선), 그 아래에 'NightinGALE' 글씨를 둔다.
 * 시스템 시작 화면(splash_icon.xml)은 십자와 연한 빈 선만 같은 자리·크기로 보여 주고, 여기서 이어받아
 * 심전도 선을 왼쪽부터 그라데이션 색으로 채운다(앞머리는 부드럽게 번진다). 다 차면 잠깐 머문 뒤
 * 흰 배경과 로고가 함께 투명해지면서 아래에 그려 둔 지도 화면이 드러난다.
 * 차오름 0.9 + 머묾 0.25 + 투명해짐 0.5초. 앞의 시스템 시작 화면 시간은 기기마다 달라 따로다. 다 차오르면 [onFilled], 끝나면 [onFinished]
 */
@Composable
fun SplashScreen(onFilled: () -> Unit = {}, onFinished: () -> Unit) {
    val alpha = remember { Animatable(1f) }
    val fill = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        fill.animateTo(1f, tween(FillMillis, easing = FastOutSlowInEasing))
        onFilled()   // 다 차오르면 아래에 지도 화면을 만들기 시작한다(MainActivity). 머무는 동안 그려진다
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
        // 기호는 화면 정중앙(시스템 시작 화면과 같은 자리·크기). 빈 선 → 차오르는 선 → 십자 순으로 겹친다
        Box(Modifier.size(SymbolW, SymbolH)) {
            Image(painterResource(R.drawable.ic_logo_symbol_track), null, Modifier.fillMaxSize())
            Image(
                painterResource(R.drawable.ic_logo_symbol_line), null,
                Modifier.fillMaxSize()
                    // 따로 한 장에 그린 뒤, 앞머리까지만 남기는 가림막(왼쪽 불투명 → 오른쪽 투명)을 씌운다
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        val w = size.width
                        // 앞머리가 선 시작 전(번짐까지 다 가려짐)에서 오른쪽 끝 너머(다 보임)까지 간다
                        val front = w * (LineStart + (1f + SoftEdge - LineStart) * fill.value)
                        drawRect(
                            Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = front - w * SoftEdge, endX = front),
                            blendMode = BlendMode.DstIn,
                        )
                    },
            )
            Image(painterResource(R.drawable.ic_logo_symbol_cross), null, Modifier.fillMaxSize())
        }
        // 글씨는 기호 아래 20dp. 가운데 정렬된 채로 위 여백 = 기호 높이 + 간격×2 + 글씨 높이 를 주면 글씨 윗변이 (기호 아랫변 + 20dp)에 온다
        Image(
            painterResource(R.drawable.logo_wordmark), contentDescription = "NightinGALE",
            modifier = Modifier.padding(top = (113.3 + 20 * 2 + 35.6).dp).size(208.dp, 35.6.dp),
        )
    }
}
