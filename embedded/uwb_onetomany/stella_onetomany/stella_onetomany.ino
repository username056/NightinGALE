// U4·C7: Arduino Stella가 UWBRangingOneToMany 개시자(Controller, MAC 0x1111)로 응답자 여러 개와 측거하는지 확인한다(S15P31C101-495).
// 응답자: C33+Shield ../c33_multicast_responder(0x3333), Stella #2 공식 StellaUWB/UWB_MulticastResponder(0x2222).
// 공식 StellaUWB/UWB_OneToMany에서 출력만 ../../uwb_twr_fields와 같은 "F," 형식으로 바꿨다. 목록에 있는데 응답이 없는 주소는 status가 0이 아닌 줄로 나온다.
#include "StellaUWB.h"

// 측정 1건: F,board_ms,seq,interval_ms,rcr,peer,status,nlos,distance,rssi,
//   az,az_fom,el,el_fom,dest_az,dest_az_fom,dest_el,dest_el_fom,slot
// 같은 라운드의 응답자들은 seq가 같다. Stella의 twr_mesr에는 rssi가 rssi_rx1로 있고, AoA는 늘 0이다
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
    Serial.print(m.rssi_rx1);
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
  // 시리얼 포트가 열릴 때까지 최대 3초 기다린다(../../uwb_twr/stella_controlee와 같음)
  uint32_t t = millis();
  while (!Serial && (millis() - t < 3000)) { delay(10); }
  delay(1000);

  uint8_t devAddr[] = {0x11, 0x11};
  UWBMacAddress srcAddr(UWBMacAddress::Size::SHORT, devAddr);
  uint8_t stellaResponder[] = {0x22, 0x22};
  uint8_t shieldResponder[] = {0x33, 0x33};
  UWBMacAddress stellaAddr(UWBMacAddress::Size::SHORT, stellaResponder);
  UWBMacAddress shieldAddr(UWBMacAddress::Size::SHORT, shieldResponder);
  UWBMacAddressList dest(UWBMacAddress::Size::SHORT);
  dest.add(stellaAddr);
  dest.add(shieldAddr);

  UWB.registerRangingCallback(rangingHandler);
  UWB.begin();
  Serial.println("[UWB] begin");
  while (UWB.state() != 0)
    delay(10);

  static UWBRangingOneToMany session(0x11223344, srcAddr, dest);
  UWBSessionManager.addSession(session);
  uwb::Status result = session.init();
  Serial.print("[UWB] init 0x");
  Serial.println((int)result, HEX);
  if (result != uwb::Status::SUCCESS)
    return;
  result = session.start();
  Serial.print("[UWB] start 0x");
  Serial.println((int)result, HEX);
}

void loop() {
  delay(1000);
}
