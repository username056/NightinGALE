package com.nightingale.staff.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nightingale.staff.AppContainer
import com.nightingale.staff.ui.theme.Blue
import com.nightingale.staff.ui.theme.BlueLight
import com.nightingale.staff.ui.theme.Gray100
import com.nightingale.staff.ui.theme.Gray500
import com.nightingale.staff.ui.theme.Gray700
import com.nightingale.staff.ui.theme.Green
import com.nightingale.staff.ui.theme.GreenLight
import com.nightingale.staff.ui.theme.Red
import com.nightingale.staff.ui.theme.RedLight

/**
 * 병동 지도. 환자·간호사 위치는 서버(position.updated)가 계산한 m 좌표를 받아 찍는다.
 * 열린 경보가 있는 환자는 빨간색, 위치 상태가 valid가 아니면 회색.
 */
@Composable
fun MapScreen(c: AppContainer) {
    val st by c.store.state.collectAsState()
    val map = c.map
    val alerted = st.openEvents.map { it.emrPatientId }.toSet()
    val markers = st.positions.values.mapNotNull { pos ->
        val x = pos.x ?: return@mapNotNull null
        val y = pos.y ?: return@mapNotNull null
        val u = map.fromMeters(x, y)
        when (pos.targetKind) {
            "nurse_phone" -> MapMarker(u.x, u.y, "간호사", Blue)
            else -> {
                val p = st.patient(pos.emrPatientId)
                val name = p?.name ?: pos.targetId
                val color = when {
                    pos.emrPatientId in alerted -> Red
                    pos.state != "valid" -> Gray500
                    else -> Green
                }
                MapMarker(u.x, u.y, if (p != null) "$name ${p.bedLabel}" else name, color)
            }
        }
    }
    val connected = st.connection.contains("연결됨")
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(st.wardName.ifBlank { map.name }, subtitle = "환자 ${st.patients.size}명 · 경보 ${st.openEvents.size}건") {
            Pill(st.connection, if (connected) GreenLight else RedLight, if (connected) Green else Red)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("환자", GreenLight, Green); Pill("경보 중", RedLight, Red); Pill("위치 불확실", Gray100, Gray700); Pill("간호사", BlueLight, Blue)
        }
        st.error?.let { Text(it, color = Red, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = PagePadding, vertical = 4.dp)) }
        FloorMapView(map = map, markers = markers, modifier = Modifier.fillMaxSize().padding(top = 8.dp))
    }
}
