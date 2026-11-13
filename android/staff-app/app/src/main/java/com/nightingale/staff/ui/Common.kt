package com.nightingale.staff.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.VisualTransformation
import com.nightingale.staff.ui.theme.Blue
import com.nightingale.staff.ui.theme.CardBorder
import com.nightingale.staff.ui.theme.Gray100
import com.nightingale.staff.ui.theme.Gray200
import com.nightingale.staff.ui.theme.Gray50
import com.nightingale.staff.ui.theme.Gray500
import com.nightingale.staff.ui.theme.Gray700
import com.nightingale.staff.ui.theme.Gray900
import com.nightingale.staff.ui.theme.White
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/*
 * 공용 UI 부품. 연한 회색 바탕, 큰 제목, 테두리 있는 흰 상자(홈 화면과 같은 모양), 강철색 주 버튼.
 * 화면마다 같은 여백(가로 20dp)과 같은 모양을 쓰기 위해 여기 모았다.
 */

private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
private val timeSecFmt = DateTimeFormatter.ofPattern("HH:mm:ss")
private val dateTimeFmt = DateTimeFormatter.ofPattern("M월 d일 HH:mm")

fun String?.toTime(): String = this?.let {
    try { Instant.parse(it).atZone(ZoneId.systemDefault()).format(timeFmt) } catch (_: Exception) { it }
} ?: "-"
fun String?.toTimeSec(): String = this?.let {
    try { Instant.parse(it).atZone(ZoneId.systemDefault()).format(timeSecFmt) } catch (_: Exception) { it }
} ?: "-"
fun String?.toDateTime(): String = this?.let {
    try { Instant.parse(it).atZone(ZoneId.systemDefault()).format(dateTimeFmt) } catch (_: Exception) { it }
} ?: "-"
fun String?.isToday(): Boolean = this?.let {
    try { Instant.parse(it).atZone(ZoneId.systemDefault()).toLocalDate() == LocalDate.now() } catch (_: Exception) { false }
} ?: false

/**
 * ISO 시각 → 1분 안쪽은 [justNow] / 'N분 전' / 'N시간 전'. 읽을 수 없으면 null.
 * 홈 환자 목록은 '방금 전', 새 알림 배너는 '지금'을 쓴다
 */
fun agoText(iso: String, now: Long, justNow: String = "방금 전"): String? = try {
    val min = (now - Instant.parse(iso).toEpochMilli()) / 60_000
    when {
        min < 1 -> justNow
        min < 60 -> "${min}분 전"
        else -> "${min / 60}시간 전"
    }
} catch (_: Exception) { null }

fun eventKindLabel(kind: String?): String = when (kind) {
    "fall" -> "낙상"; "fall_suspected" -> "낙상 의심"; "exit_approach" -> "위험 구역 접근"; "pattern_change" -> "패턴 변화"; else -> kind ?: "-"
}
fun draftStatusLabel(status: String?): String = when (status) {
    "draft" -> "검토 대기"; "confirmed" -> "확정됨"; "copied" -> "EMR 반영"; else -> status ?: "-"
}

val PagePadding = 20.dp
val CardShape = RoundedCornerShape(16.dp)   // 홈 화면 상자와 같은 모서리
val PillShape = RoundedCornerShape(999.dp)

/**
 * 화면 맨 위 큰 제목(색 [titleColor]). 오른쪽에 상태 칩 등을 둘 수 있다.
 * 칸 높이는 최소 85dp: 바로 아래 AppCard(위 여백 5dp)의 윗선이 홈 지도 상자 윗선
 * (머리 줄 18 + 로고 48 + 10, 상자 위 여백 14 = 90dp)과 같은 자리에 온다. 내용이 더 크면 그만큼 늘어난다
 */
@Composable
fun ScreenHeader(
    title: String, subtitle: String? = null, titleColor: Color = Gray900,
    trailing: (@Composable () -> Unit)? = null,
) {
    // 아래 여백은 최소 높이가 대신한다(아래 패딩을 두지 않는다)
    Box(Modifier.fillMaxWidth().heightIn(min = 85.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = PagePadding).padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.headlineMedium, color = titleColor)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Gray500, modifier = Modifier.padding(top = 2.dp))
            }
            trailing?.invoke()
        }
    }
}

/** 흰 상자(AppCard) 안 맨 위 제목. 홈 지도 상자의 '지도'처럼 구역 이름을 상자 안에 둔다 */
@Composable
fun CardHeading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = Gray900, modifier = Modifier.padding(bottom = 12.dp))
}

@Composable
fun SectionTitle(text: String, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = PagePadding).padding(top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = Gray700, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/**
 * 흰 상자(연한 회색 바탕 위, 테두리 1.5dp). 홈 화면 지도·환자 목록 상자와 같은 모양이다.
 * 상태를 뜻하는 상자(도착 전 빨강·도착 초록·안내 파랑)는 [color]로 연한 색을 준다. onClick이 있으면 눌림 효과.
 * [bordered]가 false면 테두리 없이 바탕만(알림 목록 카드). [verticalPadding]은 안쪽 위아래 여백(알림 목록 카드는 줄여 높이 75dp)
 */
@Composable
fun AppCard(
    modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, color: Color = White, bordered: Boolean = true,
    verticalPadding: Dp = 18.dp, content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = PagePadding, vertical = 5.dp).then(if (onClick != null) Modifier.clip(CardShape).clickable(onClick = onClick) else Modifier),
        shape = CardShape, color = color, border = if (bordered) BorderStroke(1.5.dp, CardBorder) else null,
    ) { Column(Modifier.padding(horizontal = 18.dp, vertical = verticalPadding), content = content) }
}

/** 상태 칩 */
@Composable
fun Pill(text: String, bg: Color, fg: Color) {
    Box(Modifier.background(bg, PillShape).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = fg)
    }
}

/** 동그란 아이콘 배경 */
@Composable
fun IconCircle(icon: Int, bg: Color, fg: Color, size: Int = 44) {
    Box(Modifier.size(size.dp).background(bg, CircleShape), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, tint = fg, modifier = Modifier.size((size * 0.5f).dp))
    }
}

/**
 * 라벨(회색) – 값(진한색) 한 줄. 알림 상세에서만 쓴다.
 * 라벨 묶음은 바로 위 프로필 원(80dp) 가운데에 오고, 묶음 안에서 라벨은 왼쪽 정렬이다.
 * [labelWidth]는 같이 쓰는 라벨 중 가장 긴 것의 폭: 그 폭 칸을 80dp 가운데에 두고 라벨을 칸 왼쪽부터 쓴다
 */
@Composable
fun InfoRow(label: String, value: String, labelWidth: Dp, valueColor: Color = Gray900) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        Box(Modifier.weight(0.9f)) {
            Box(Modifier.width(80.dp), contentAlignment = Alignment.TopCenter) {
                Text(label, Modifier.width(labelWidth), style = MaterialTheme.typography.bodyLarge, color = Gray500, textAlign = TextAlign.Start)
            }
        }
        Text(value, Modifier.weight(1.6f), style = MaterialTheme.typography.bodyLarge, color = valueColor, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.height(52.dp), shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Blue, contentColor = White, disabledContainerColor = Gray200, disabledContentColor = Gray500)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun SecondaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.height(52.dp), shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Gray100, contentColor = Gray900, disabledContainerColor = Gray50, disabledContentColor = Gray500)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun AppTextField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, minLines: Int = 1, visualTransformation: VisualTransformation = VisualTransformation.None) {
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, enabled = enabled, minLines = minLines, singleLine = minLines == 1, visualTransformation = visualTransformation,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Blue, unfocusedBorderColor = Gray200, disabledBorderColor = Gray100, disabledTextColor = Gray700),
    )
}

@Composable
fun EmptyState(text: String) {
    Box(Modifier.fillMaxWidth().padding(PagePadding).padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Gray500)
    }
}
