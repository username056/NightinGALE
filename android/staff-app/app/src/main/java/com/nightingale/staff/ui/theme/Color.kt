package com.nightingale.staff.ui.theme

import androidx.compose.ui.graphics.Color

// 차분한 병원 톤: 흰 바탕 + 연회색 카드 + 채도 낮춘 강철색 포인트.
// 상태 색(빨강·초록·주황)은 채도만 낮추고 흰 글자·연한 배경 위에서 읽히는 대비(4.5:1 이상)를 지킨다
val Blue = Color(0xFF3A6E95)
val BlueLight = Color(0xFFE7EFF5)
val Red = Color(0xFFC9424A)
val RedLight = Color(0xFFFBECEC)
val Green = Color(0xFF337D5B)
val GreenLight = Color(0xFFE6F3EC)
val Orange = Color(0xFFA8620F)
val OrangeLight = Color(0xFFFBF1E3)
val Gray900 = Color(0xFF1E2A33)
val Gray700 = Color(0xFF4B5965)
val Gray500 = Color(0xFF7B8794)
val Gray300 = Color(0xFFCBD3DA)
val Gray200 = Color(0xFFDFE5EA)
val Gray100 = Color(0xFFEDF1F4)
val Gray50 = Color(0xFFF6F8FA)
val White = Color(0xFFFFFFFF)
val PageBackground = Color(0xFFFFFFFF)   // 화면 바탕. 카드는 Gray50으로 구분한다

// 아주 연한 회색 바탕 위에 흰 상자를 얹어 구역을 나누는 화면(지도)용
val SectionBackground = Color(0xFFF2F3F5)  // 연한 회색 바탕
val CardBorder = Color(0xFFD3D8DF)         // 흰 상자 테두리. 바탕 위에서 상자가 또렷이 보이게

// 하단 탭: 선택은 아이콘 모양(꽉 참/비어 있음)과 색으로 표시한다. 누르는 동안 회색 배경은 AppRoot의 TabPressRipple
val TabSelected = Color(0xFF222222)        // 선택된 탭의 아이콘·글자
val TabIcon = Color(0xFF333333)            // 선택 안 된 탭의 아이콘
val TabLabel = Color(0xFFA4A4A4)           // 선택 안 된 탭의 글자
