package com.nightingale.staff.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.VisualTransformation
import com.nightingale.staff.ui.theme.Blue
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
 * 공용 UI 부품. 흰 배경, 큰 제목, 연회색 카드, 파란 주 버튼.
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

fun eventKindLabel(kind: String?): String = when (kind) {
    "fall" -> "낙상"; "fall_suspected" -> "낙상 의심"; "exit_approach" -> "위험 구역 접근"; "pattern_change" -> "패턴 변화"; else -> kind ?: "-"
}
fun draftStatusLabel(status: String?): String = when (status) {
    "draft" -> "검토 대기"; "confirmed" -> "확정됨"; "copied" -> "EMR 반영"; else -> status ?: "-"
}
fun fallResultLabel(r: String?): String = when (r) {
    "actual_fall" -> "실제 낙상"; "sat_down" -> "주저앉음·미끄러짐"; "false_alarm" -> "오경보"; else -> "-"
}

val PagePadding = 20.dp
val CardShape = RoundedCornerShape(18.dp)
val PillShape = RoundedCornerShape(999.dp)

/** 화면 맨 위 큰 제목. 오른쪽에 상태 칩 등을 둘 수 있다 */
@Composable
fun ScreenHeader(title: String, subtitle: String? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = PagePadding).padding(top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, color = Gray900)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Gray500, modifier = Modifier.padding(top = 2.dp))
        }
        trailing?.invoke()
    }
}

@Composable
fun SectionTitle(text: String, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = PagePadding).padding(top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = Gray700, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** 연회색 카드. onClick이 있으면 눌림 효과 */
@Composable
fun AppCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, color: Color = Gray50, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = PagePadding, vertical = 5.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = CardShape, color = color,
    ) { Column(Modifier.padding(18.dp), content = content) }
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

/** 라벨(회색) – 값(진한색) 한 줄 */
@Composable
fun InfoRow(label: String, value: String, valueColor: Color = Gray900) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        Text(label, Modifier.weight(0.9f), style = MaterialTheme.typography.bodyMedium, color = Gray500)
        Text(value, Modifier.weight(1.6f), style = MaterialTheme.typography.bodyMedium, color = valueColor, fontWeight = FontWeight.Medium)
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
