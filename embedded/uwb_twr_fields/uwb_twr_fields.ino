// U3: Portenta C33 + UWB Shield(Controller)가 받는 측정마다 uwb::twr_mesr의 모든 필드를 한 줄씩 찍는다(S15P31C101-493).
// 짝: Stella에 ../uwb_twr/stella_controlee. PC에서 fields_logger.py가 "F,"로 시작하는 줄만 골라 기록한다.
// UWB 세션 부분은 ../uwb_distance_log와 같다.
#include <PortentaUWBShield.h>

// 라이브러리 로그를 줄여 "F," 줄이 다른 스레드의 로그와 섞여 깨지지 않게 한다
#define UWB_LOG_LEVEL uwb::LogLevel::UWB_INFO_LEVEL

// AoA·RSSI 앱 설정(S15P31C101-494). -1이면 건드리지 않고 칩 기본값을 쓴다(493 측정은 둘 다 -1).
// AOA_RESULT_REQ(0x0D, FiRa): 0 끔, 1 방위각 ±180°·고도각 ±90°, 2 방위각만 ±90°, 3 방위각만 ±180°, 4 고도각만
// RSSI_REPORTING(0x13): 0 끔, 1 켬
#define AOA_RESULT_REQ -1
#define RSSI_REPORTING 1

// 측정 1건:
// F,board_ms,seq,interval_ms,rcr,peer,status,nlos,distance,rssi,
//   az,az_fom,el,el_fom,dest_az,dest_az_fom,dest_el,dest_el_fom,slot
// peer는 SHORT 주소 2바이트(16진수), 각도는 원시 int16(Q9.7로 추정, 128로 나누면 도)
void rangingHandler(UWBRangingData &data) {
  if (data.measureType() != (uint8_t)uwb::MeasurementType::TWO_WAY)
    return;
  RangingMeasures twr = data.twoWayRangingMeasure();
  for (int i = 0; i < data.available(); i++) {
    const uwb::twr_mesr &m = twr[i];
    char peer[5];
    snprintf(peer, sizeof(peer), "%02X%02X", m.peer_addr[1], m.peer_addr[0]);
    Serial.print("F,");
    Serial.print(millis());
    Serial.print(',');
    Serial.print(data.seqCtr());
    Serial.print(',');
    Serial.print(data.currRangeInterval());
    Serial.print(',');
    Serial.print(data.rcrIndication());
    Serial.print(',');
    Serial.print(peer);
    Serial.print(',');
    Serial.print(m.status);
    Serial.print(',');
    Serial.print(m.nlos);
    Serial.print(',');
    Serial.print(m.distance);
    Serial.print(',');
    Serial.print(m.rssi);
    Serial.print(',');
    Serial.print(m.aoa_azimuth);
    Serial.print(',');
    Serial.print(m.aoa_azimuth_fom);
    Serial.print(',');
    Serial.print(m.aoa_elevation);
    Serial.print(',');
    Serial.print(m.aoa_elevation_fom);
    Serial.print(',');
    Serial.print(m.aoa_dest_azimuth);
    Serial.print(',');
    Serial.print(m.aoa_dest_azimuth_fom);
    Serial.print(',');
    Serial.print(m.aoa_dest_elevation);
    Serial.print(',');
    Serial.print(m.aoa_dest_elevation_fom);
    Serial.print(',');
    Serial.println(m.slot_index);
  }
}

void setup() {
  Serial.begin(115200);
  delay(2000);

  uint8_t local[] = {0x11, 0x11};
  uint8_t remote[] = {0x22, 0x22};
  UWBMacAddress src(UWBMacAddress::Size::SHORT, local);
  UWBMacAddress dst(UWBMacAddress::Size::SHORT, remote);
  UWB.registerRangingCallback(rangingHandler);
  Serial.println("[UWB] begin");
  UWB.begin(Serial, UWB_LOG_LEVEL);
  uint32_t startTime = millis();
  while (UWB.state() != 0) {
    if (millis() - startTime > 10000) {
      Serial.println("[UWB] FAIL not ready");
      return;
    }
    delay(50);
  }
  static UWBRangingController session(0x11223344, src, dst);
  Serial.print("[UWB] AOA_RESULT_REQ=");
  Serial.print(AOA_RESULT_REQ);
  Serial.print(" RSSI_REPORTING=");
  Serial.println(RSSI_REPORTING);
#if AOA_RESULT_REQ >= 0
  session.appParams.addOrUpdateParam(buildScalar(uwb::AppConfigId::AoaResultReq, AOA_RESULT_REQ));
#endif
#if RSSI_REPORTING >= 0
  session.appParams.addOrUpdateParam(buildScalar(uwb::AppConfigId::RssiReporting, RSSI_REPORTING));
#endif
  UWBSessionManager.addSession(session);
  uwb::Status result = session.init();
  Serial.print("[UWB] init 0x");
  Serial.println((int)result, HEX);
  if (result != uwb::Status::SUCCESS)
    return;
  delay(500);
  result = session.start();
  Serial.print("[UWB] start 0x");
  Serial.println((int)result, HEX);
}

void loop() {
  delay(1000);
}
