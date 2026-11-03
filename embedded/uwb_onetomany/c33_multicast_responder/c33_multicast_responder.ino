// U4·C7: Portenta C33 + UWB Shield를 Stella 개시자(../stella_onetomany, MAC 0x1111)의 멀티캐스트 세션에 응답자(MAC 0x3333)로 참가시킨다(S15P31C101-495).
// Shield 라이브러리에는 Stella의 MulticastResponder 클래스가 없어서, UWBRangingControlee를 만든 뒤 init() 전에 multiNodeMode만 MULTICAST로 바꾼다.
// 세션 시작 순서·대기는 ../../uwb_twr/c33_controlee(이슈 #5 우회 코드)와 같고, 출력은 ../../uwb_twr_fields와 같은 "F," 형식이다.
#include <PortentaUWBShield.h>

// 1이면 MULTICAST로 바꾸고, 0이면 UWBRangingControlee 기본값(UNICAST) 그대로 둔다
#define USE_MULTICAST 1
#define UWB_LOG_LEVEL uwb::LogLevel::UWB_INFO_LEVEL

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

  uint8_t local[] = {0x33, 0x33};
  uint8_t remote[] = {0x11, 0x11};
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
  static UWBRangingControlee session(0x11223344, src, dst);
#if USE_MULTICAST
  session.rangingParams.multiNodeMode(uwb::MultiNodeMode::MULTICAST);
#endif
  Serial.print("[UWB] USE_MULTICAST=");
  Serial.println(USE_MULTICAST);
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
