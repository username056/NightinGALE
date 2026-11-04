package com.nightingale.staff.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nightingale.staff.AppContainer
import com.nightingale.staff.ui.theme.Blue
import com.nightingale.staff.ui.theme.BlueLight
import com.nightingale.staff.ui.theme.Gray500
import com.nightingale.staff.ui.theme.Gray700
import com.nightingale.staff.ui.theme.Gray900
import com.nightingale.staff.ui.theme.Green
import com.nightingale.staff.ui.theme.GreenLight
import com.nightingale.staff.ui.theme.Red
import com.nightingale.staff.ui.theme.RedLight

/** 서버·근무자·UWB 설정. 로그인 화면이 생기기 전까지 토큰을 직접 넣는다 */
@Composable
fun SettingsScreen(c: AppContainer) {
    val s = c.settings
    val st by c.store.state.collectAsState()
    val prox by c.proximity.state.collectAsState()
    val rangerStatus by c.ranger.status.collectAsState()
    val rec by c.recorder.state.collectAsState()
    var autoStart by remember { mutableStateOf(s.autoStart) }
    var useBleLink by remember { mutableStateOf(s.useBleLink) }
    val link by c.link.state.collectAsState()
    var autoRecord by remember { mutableStateOf(s.autoRecord) }
    var useFake by remember { mutableStateOf(s.useFake) }
    var url by remember { mutableStateOf(s.serverUrl) }
    var token by remember { mutableStateOf(s.token) }
    var wardId by remember { mutableStateOf(s.wardId) }
    var staffId by remember { mutableStateOf(s.staffId) }
    var staffName by remember { mutableStateOf(s.staffName) }
    var tagAddr by remember { mutableStateOf(s.proximityTagAddress) }
    var myAddr by remember { mutableStateOf(s.myUwbAddress) }
    var sessionId by remember { mutableStateOf(s.uwbSessionId) }
    var channel by remember { mutableStateOf(s.uwbChannel.toString()) }
    var preamble by remember { mutableStateOf(s.uwbPreamble.toString()) }
    val connected = st.connection.contains("연결됨")

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("설정", subtitle = "${s.staffName} · ${st.wardName.ifBlank { s.wardId }}") {
            Pill(st.connection, if (connected) GreenLight else RedLight, if (connected) Green else Red)
        }
        st.error?.let { Text(it, color = Red, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = PagePadding)) }

        SectionTitle("서버")
        AppCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("앱 안의 가짜 서버", style = MaterialTheme.typography.titleSmall, color = Gray900)
                    Text("DB·백엔드 준비 전 시연용. 끄면 아래 주소로 붙습니다", style = MaterialTheme.typography.bodySmall, color = Gray500)
                }
                Switch(checked = useFake, onCheckedChange = { useFake = it }, colors = SwitchDefaults.colors(checkedTrackColor = Blue))
            }
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTextField(url, { url = it }, "서버 주소 (http://IP:8080)", enabled = !useFake)
                AppTextField(token, { token = it }, "액세스 토큰", enabled = !useFake)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTextField(wardId, { wardId = it }, "병동", Modifier.weight(1f))
                    AppTextField(staffId, { staffId = it }, "직원 ID", Modifier.weight(1f))
                    AppTextField(staffName, { staffName = it }, "이름", Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(12.dp))
            PrimaryButton("저장하고 연결", Modifier.fillMaxWidth()) {
                s.useFake = useFake; s.serverUrl = url; s.token = token; s.wardId = wardId; s.staffId = staffId; s.staffName = staffName
                c.reconnect()
            }
        }

        SectionTitle("UWB 근접 방문")
        AppCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("앱 켜면 자동 시작", style = MaterialTheme.typography.titleSmall, color = Gray900)
                    Text("아래 태그 주소·내 주소로 근접 감시를 바로 시작합니다", style = MaterialTheme.typography.bodySmall, color = Gray500)
                }
                Switch(checked = autoStart, onCheckedChange = { autoStart = it; s.autoStart = it; if (it) c.autoStart() else c.autoStop() }, colors = SwitchDefaults.colors(checkedTrackColor = Blue))
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("BLE로 연결 후 측거", style = MaterialTheme.typography.titleSmall, color = Gray900)
                    Text(
                        if (useBleLink) "태그(NG-TAG-주소)에 BLE로 붙어 내 주소를 보내고 태그가 세션을 열면 측거 · ${link.phase}" + (link.message.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
                        else "끄면 태그 코드에 적힌 폰 주소로 바로 UWB 세션을 엽니다",
                        style = MaterialTheme.typography.bodySmall, color = Gray500,
                    )
                }
                Switch(checked = useBleLink, onCheckedChange = { useBleLink = it; s.useBleLink = it }, colors = SwitchDefaults.colors(checkedTrackColor = Blue))
            }
            Spacer(Modifier.height(10.dp))
            Text("환자 태그와 30 cm 안에 10초 있으면 방문 시작, 밖으로 15초 나가면 종료, 30분이면 자동 종료됩니다.", style = MaterialTheme.typography.bodySmall, color = Gray700)
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTextField(tagAddr, { tagAddr = it }, "태그 주소", Modifier.weight(1f))
                    AppTextField(myAddr, { myAddr = it }, "내 주소", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTextField(sessionId, { sessionId = it }, "세션 ID", Modifier.weight(1.4f))
                    AppTextField(channel, { channel = it }, "채널", Modifier.weight(0.8f))
                    AppTextField(preamble, { preamble = it }, "프리앰블", Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("근접 감시 시작", Modifier.weight(1.4f), enabled = !prox.running && link.phase in listOf("꺼짐", "끊김")) {
                    s.proximityTagAddress = tagAddr; s.myUwbAddress = myAddr; s.uwbSessionId = sessionId
                    channel.toIntOrNull()?.let { s.uwbChannel = it }; preamble.toIntOrNull()?.let { s.uwbPreamble = it }
                    c.startProximity()
                }
                SecondaryButton("중지", Modifier.weight(1f), enabled = prox.running || link.phase !in listOf("꺼짐", "끊김")) { c.stopProximity() }
            }
            Spacer(Modifier.height(8.dp))
            Text("${prox.message} · 측거 $rangerStatus" + (prox.distanceM?.let { " · %.2f m".format(it) } ?: ""), style = MaterialTheme.typography.bodySmall, color = Gray500)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("근접하면 자동 녹음", style = MaterialTheme.typography.titleSmall, color = Gray900)
                    Text(
                        if (rec.recording) "녹음 중 · ${rec.file}" else rec.message.ifBlank { "방문 시작에 녹음을 켜고 종료에 끕니다. STT·저장은 2차" },
                        style = MaterialTheme.typography.bodySmall, color = if (rec.recording) Red else Gray500,
                    )
                }
                Switch(checked = autoRecord, onCheckedChange = { autoRecord = it; s.autoRecord = it }, colors = SwitchDefaults.colors(checkedTrackColor = Blue))
            }
            if (rec.recording) {
                Spacer(Modifier.height(6.dp))
                SecondaryButton("녹음만 중지", Modifier.fillMaxWidth()) { c.recorder.stop("manual") }
            }
            if (!c.ranger.supported) Text("이 폰은 Android 16 미만이라 주소 고정 측거를 쓸 수 없습니다", color = Red, style = MaterialTheme.typography.bodySmall)
        }

        if (useFake) {
            SectionTitle("시연 (가짜 서버)")
            AppCard(color = BlueLight) {
                Text("경보를 발생시켜 알림·배너·경보 탭을 확인합니다. 방문은 근접 감시로 시작되고, 종료 3초 뒤 초안이 옵니다.", style = MaterialTheme.typography.bodySmall, color = Gray700)
                Spacer(Modifier.height(6.dp))
                st.patients.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${p.name} · ${p.roomLabel} ${p.bedLabel}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Gray900)
                        TextButton(onClick = { c.fake.triggerEvent(p.emrPatientId) }) { Text("낙상 의심 경보", color = Red) }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
