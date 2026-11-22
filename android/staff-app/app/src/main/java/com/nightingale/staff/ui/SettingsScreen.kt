package com.nightingale.staff.ui

import androidx.compose.material3.RadioButton
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.nightingale.staff.data.TagProfile
import com.nightingale.staff.AppContainer
import com.nightingale.staff.data.VisitEndRequest
import com.nightingale.staff.data.VisitStartRequest
import com.nightingale.staff.ui.theme.Blue
import com.nightingale.staff.ui.theme.BlueLight
import com.nightingale.staff.ui.theme.Gray500
import com.nightingale.staff.ui.theme.Gray700
import com.nightingale.staff.ui.theme.Gray900
import com.nightingale.staff.ui.theme.Green
import com.nightingale.staff.ui.theme.GreenLight
import com.nightingale.staff.ui.theme.Red
import com.nightingale.staff.ui.theme.RedLight
import kotlinx.coroutines.launch
import java.time.Instant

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
    var keepRecordings by remember { mutableStateOf(s.keepRecordings) }
    var speechMode by remember { mutableStateOf(s.speechMode) }
    var useFake by remember { mutableStateOf(s.useFake) }
    var url by remember { mutableStateOf(s.serverUrl) }
    var token by remember { mutableStateOf(s.token) }
    var wardId by remember { mutableStateOf(s.wardId) }
    var staffId by remember { mutableStateOf(s.staffId) }
    var staffName by remember { mutableStateOf(s.staffName) }
    var tagAddr by remember { mutableStateOf(s.proximityTagAddress) }
    var tagCode by remember { mutableStateOf(s.proximityTagCode) }
    var patientIds by remember { mutableStateOf(s.patientIds) }
    var myAddr by remember { mutableStateOf(s.myUwbAddress) }
    var sessionId by remember { mutableStateOf(s.uwbSessionId) }
    var channel by remember { mutableStateOf(s.uwbChannel.toString()) }
    var preamble by remember { mutableStateOf(s.uwbPreamble.toString()) }
    val connected = st.connection.contains("연결됨")
    val scope = rememberCoroutineScope()
    var enrolling by remember { mutableStateOf(false) }
    var enrollBusy by remember { mutableStateOf(false) }
    var enrolled by remember { mutableStateOf(c.captures.isEnrolled()) }
    var enrollMsg by remember { mutableStateOf("") }
    var demoMsg by remember { mutableStateOf("") }
    // 시연용 계정(mock-emr 시드의 nurse01 / demo1234, 가짜 값)을 디버그 빌드에서만 미리 채워 로그인만 누르면 되게 한다. release 빌드는 빈칸
    var loginId by remember { mutableStateOf(if (s.isDebugBuild) "nurse01" else "") }
    var password by remember { mutableStateOf(if (s.isDebugBuild) "demo1234" else "") }
    var loginMsg by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("설정", subtitle = "${s.staffName} · ${st.wardName.ifBlank { s.wardId }}") {
            Pill(st.connection, if (connected) GreenLight else RedLight, if (connected) Green else Red)
        }
        st.error?.let { Text(it, color = Red, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = PagePadding)) }

        // 구역 이름은 홈 '지도'처럼 흰 상자 안 맨 위에 둔다. 첫 상자 윗선이 홈 지도 상자 윗선과 같은 자리에 온다
        AppCard {
            CardHeading("서버")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("앱 안의 가짜 서버", style = MaterialTheme.typography.titleSmall, color = Gray900)
                    Text("DB·백엔드 준비 전 시연용. 끄면 아래 주소로 붙습니다", style = MaterialTheme.typography.bodySmall, color = Gray500)
                }
                Switch(checked = useFake, onCheckedChange = { useFake = it }, colors = SwitchDefaults.colors(checkedTrackColor = Blue))
            }
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTextField(url, { url = it }, "서버 주소", enabled = !useFake)
                AppTextField(token, { token = it }, "액세스 토큰 (로그인하면 자동)", enabled = !useFake)
                AppTextField(patientIds, { patientIds = it }, "환자 ID 목록 (명단 API 전까지, 쉼표)", enabled = !useFake)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTextField(wardId, { wardId = it }, "병동", Modifier.weight(1f))
                    AppTextField(staffId, { staffId = it }, "직원 ID", Modifier.weight(1f))
                    AppTextField(staffName, { staffName = it }, "이름", Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(12.dp))
            PrimaryButton("저장하고 연결", Modifier.fillMaxWidth()) {
                s.useFake = useFake; s.serverUrl = url; s.token = token; s.wardId = wardId; s.staffId = staffId; s.staffName = staffName; s.patientIds = patientIds
                c.reconnect()
            }
            if (!useFake) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTextField(loginId, { loginId = it }, "아이디", Modifier.weight(1f))
                    AppTextField(password, { password = it }, "비밀번호", Modifier.weight(1f), visualTransformation = PasswordVisualTransformation())
                }
                Spacer(Modifier.height(8.dp))
                SecondaryButton("서버 로그인", Modifier.fillMaxWidth()) {
                    s.serverUrl = url
                    scope.launch {
                        loginMsg = try {
                            c.login(loginId.trim(), password)
                            // 로그인 칸은 가짜 서버 스위치를 끈 때만 보인다. 로그인하면 진짜 서버로 저장해, '저장하고 연결'을 따로 안 눌러도 진짜 서버로 붙는다
                            s.useFake = false
                            password = ""
                            token = s.token; staffId = s.staffId; staffName = s.staffName; wardId = s.wardId
                            c.reconnect()
                            "로그인했습니다: ${s.staffName}"
                        } catch (e: Exception) { "로그인 실패: ${e.message}" }
                    }
                }
                if (loginMsg.isNotBlank()) Text(loginMsg, style = MaterialTheme.typography.bodySmall, color = Gray500, modifier = Modifier.padding(top = 6.dp))
            }
        }

        AppCard {
            CardHeading("UWB 근접 방문")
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
                        if (useBleLink) "태그(NG-TAG-주소)에 BLE로 붙어 내 주소를 보내고 태그가 세션을 열면 측거 · ${link.phase}" + (link.message.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "") + " · 앵커 3개 태그 펌웨어는 지원 안 함"
                        else "꺼 두면 태그 펌웨어가 항상 열어 둔 폰 세션으로 바로 측거합니다(앵커 3개 태그는 이 방식)",
                        style = MaterialTheme.typography.bodySmall, color = Gray500,
                    )
                }
                Switch(checked = useBleLink, onCheckedChange = { useBleLink = it; s.useBleLink = it }, colors = SwitchDefaults.colors(checkedTrackColor = Blue))
            }
            Spacer(Modifier.height(10.dp))
            Text("환자 태그와 1 m 안에 1초 있으면 방문 시작, 1 m 밖으로 1초 나가면 종료, 30분이면 자동 종료됩니다.", style = MaterialTheme.typography.bodySmall, color = Gray700)
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTextField(tagAddr, { tagAddr = it }, "태그 주소", Modifier.weight(1f))
                    AppTextField(myAddr, { myAddr = it }, "내 주소", Modifier.weight(1f))
                }
                if (!useFake) AppTextField(tagCode, { tagCode = it }, "태그 장치 코드 (서버, 예 patient-tag-01)")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTextField(sessionId, { sessionId = it }, "세션 ID", Modifier.weight(1.4f))
                    AppTextField(channel, { channel = it }, "채널", Modifier.weight(0.8f))
                    AppTextField(preamble, { preamble = it }, "프리앰블", Modifier.weight(1f))
                }
                Text(
                    "태그 펌웨어 값: 태그 ${TagProfile.TAG_ADDRESS} · 내 ${TagProfile.MY_ADDRESS} · 세션 ${TagProfile.SESSION_ID} · 채널 ${TagProfile.CHANNEL} · 프리앰블 ${TagProfile.PREAMBLE}. 측거가 안 되면 두 주소를 ${TagProfile.TAG_ADDRESS_ALT} · ${TagProfile.MY_ADDRESS_ALT} 로 바꿔 보세요",
                    style = MaterialTheme.typography.bodySmall, color = Gray500,
                )
                SecondaryButton("태그 펌웨어 값으로 채우기", Modifier.fillMaxWidth()) {
                    tagAddr = TagProfile.TAG_ADDRESS; myAddr = TagProfile.MY_ADDRESS; sessionId = TagProfile.SESSION_ID
                    channel = TagProfile.CHANNEL.toString(); preamble = TagProfile.PREAMBLE.toString()
                    if (useBleLink) { useBleLink = false; s.useBleLink = false }
                    s.proximityTagAddress = tagAddr; s.myUwbAddress = myAddr; s.uwbSessionId = sessionId
                    s.uwbChannel = TagProfile.CHANNEL; s.uwbPreamble = TagProfile.PREAMBLE
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("근접 감시 시작", Modifier.weight(1.4f), enabled = !prox.running && link.phase in listOf("꺼짐", "끊김")) {
                    s.proximityTagAddress = tagAddr; s.proximityTagCode = tagCode; s.myUwbAddress = myAddr; s.uwbSessionId = sessionId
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
                        if (rec.recording) "녹음 중 · ${rec.file}" else rec.message.ifBlank { "방문 시작에 녹음을 켜고 종료에 끕니다. 끝나면 폰에서 음성을 처리합니다" },
                        style = MaterialTheme.typography.bodySmall, color = if (rec.recording) Red else Gray500,
                    )
                }
                Switch(checked = autoRecord, onCheckedChange = { autoRecord = it; s.autoRecord = it }, colors = SwitchDefaults.colors(checkedTrackColor = Blue))
            }
            Spacer(Modifier.height(10.dp))
            Text("녹음 처리 방식", style = MaterialTheme.typography.titleSmall, color = Gray900)
            com.nightingale.staff.data.SpeechMode.entries.forEach { m ->
                Row(
                    Modifier.fillMaxWidth().clickable { speechMode = m; s.speechMode = m }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = speechMode == m, onClick = { speechMode = m; s.speechMode = m })
                    Column(Modifier.weight(1f)) {
                        Text(m.label, style = MaterialTheme.typography.bodyMedium, color = Gray900)
                        Text(m.description, style = MaterialTheme.typography.bodySmall, color = Gray500)
                    }
                }
            }
            if (rec.recording) {
                Spacer(Modifier.height(6.dp))
                SecondaryButton("녹음만 중지", Modifier.fillMaxWidth()) { c.recorder.stop("manual") }
            }
            if (!c.ranger.supported) Text("이 폰은 Android 16 미만이라 주소 고정 측거를 쓸 수 없습니다", color = Red, style = MaterialTheme.typography.bodySmall)
        }

        if (s.isDebugBuild) {
            AppCard {
                CardHeading("개발용")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("방문 녹음 원본 보관 (개발용)", style = MaterialTheme.typography.titleSmall, color = Gray900)
                        Text("처리 후 지우지 않고 앱 files/recordings 에 남깁니다. 환자 음성이 남으니 실제 환자에게 쓰지 마세요. release 빌드에는 없습니다", style = MaterialTheme.typography.bodySmall, color = Gray500)
                    }
                    Switch(checked = keepRecordings, onCheckedChange = { keepRecordings = it; s.keepRecordings = it }, colors = SwitchDefaults.colors(checkedTrackColor = Blue))
                }
                Spacer(Modifier.height(10.dp))
                Text("태그 없이 녹음·STT·서버 전송 시험. 태그 ${s.proximityTagAddress} 로 방문을 엽니다", style = MaterialTheme.typography.bodySmall, color = Gray700)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        scope.launch {
                            demoMsg = try {
                                val visitId = rec.visitId
                                if (visitId != null) {
                                    c.recorder.stop("manual")
                                    c.store.api.endVisit(visitId, VisitEndRequest("manual", Instant.now().toString()))
                                    "방문을 닫았습니다. 결과는 기록 탭에 나옵니다"
                                } else {
                                    c.recorder.start(c.store.api.startVisit(VisitStartRequest(tagId = c.tagCode(s.proximityTagAddress), startedAt = Instant.now().toString())))
                                    "녹음 중입니다"
                                }
                            } catch (e: Exception) { "실패: ${e.message}" }
                        }
                    }) { Text(if (rec.recording) "방문 녹음 종료" else "방문 녹음 시작", color = Blue) }
                }
                if (demoMsg.isNotBlank()) Text(demoMsg, style = MaterialTheme.typography.bodySmall, color = Gray500)
            }
        }

        AppCard {
            CardHeading("간호사 음성 등록")
            Text(if (enrolled) "${s.staffId} 등록됨" else "등록 안 됨. 화자를 추정하고 낮은 신뢰로 표시합니다", style = MaterialTheme.typography.titleSmall, color = Gray900)
            Text("조용한 곳에서 10~20초 문장을 읽어 주세요. 음성은 지우고 특징값만 이 폰에 저장합니다", style = MaterialTheme.typography.bodySmall, color = Gray500)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton(if (enrolling) "정지하고 등록" else "녹음 시작", Modifier.weight(1.4f), enabled = !enrollBusy && !rec.recording) {
                    if (enrolling) {
                        enrolling = false
                        enrollBusy = true
                        enrollMsg = "등록 중"
                        scope.launch {
                            enrollMsg = c.captures.finishEnrollment()
                            enrolled = c.captures.isEnrolled()
                            enrollBusy = false
                        }
                    } else if (c.captures.startEnrollment()) {
                        enrolling = true
                        enrollMsg = "녹음 중"
                    } else {
                        enrollMsg = "녹음을 시작하지 못했습니다. 마이크 권한을 확인해 주세요"
                    }
                }
                SecondaryButton("삭제", Modifier.weight(1f), enabled = enrolled && !enrolling && !enrollBusy) {
                    c.captures.deleteEnrollment()
                    enrolled = false
                    enrollMsg = "삭제했습니다"
                }
            }
            if (enrollMsg.isNotBlank()) Text(enrollMsg, style = MaterialTheme.typography.bodySmall, color = Gray500, modifier = Modifier.padding(top = 8.dp))
        }

        if (useFake) {
            AppCard(color = BlueLight) {
                CardHeading("시연 (가짜 서버)")
                Text("낙상 의심·위험 구역 접근 알림을 발생시켜 소리·배너·알림 탭을 확인합니다. 방문은 근접 감시로 시작되고, 종료 3초 뒤 초안이 옵니다.", style = MaterialTheme.typography.bodySmall, color = Gray700)
                Spacer(Modifier.height(6.dp))
                // 환자마다 이름 아래에 경보 버튼 두 개(한 줄에 다 넣으면 좁다). 위험 구역 접근은 서버가 내는 낙상 외 유일한 경보
                st.patients.forEach { p ->
                    Text("${p.name} · ${p.roomLabel} ${p.bedLabel}", style = MaterialTheme.typography.bodyMedium, color = Gray900, modifier = Modifier.padding(top = 6.dp))
                    Row {
                        TextButton(onClick = { c.fake.triggerEvent(p.emrPatientId) }) { Text("낙상 의심 알림", color = Red) }
                        TextButton(onClick = { c.fake.triggerEvent(p.emrPatientId, "exit_approach") }) { Text("위험 구역 접근 알림", color = Red) }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
