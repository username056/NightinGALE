// U2 실측: Portenta C33 + UWB Shield(Controller)가 받는 측정마다 한 줄씩 CSV로 찍는다(S15P31C101-307).
// 짝: Stella에 ../uwb_twr/stella_controlee. PC에서 dist_logger.py가 "M,"으로 시작하는 줄만 골라 기록한다.
// UWB 세션 부분은 ../uwb_twr/c33_controller(이슈 #5 우회 코드)와 같은 순서·값을 쓴다.
#include <PortentaUWBShield.h>

// 라이브러리 로그를 줄여 "M," 줄이 다른 스레드의 로그와 섞여 깨지지 않게 한다. 세션이 안 붙으면 UWB_RX_LEVEL(우회 코드와 같음)로 되돌려 본다
#define UWB_LOG_LEVEL uwb::LogLevel::UWB_INFO_LEVEL

// 측정 1건: M,board_ms,seq,status,distance_raw (status 0이 아니면 distance는 보통 65535)
void rangingHandler(UWBRangingData &data) {
  if (data.measureType() != (uint8_t)uwb::MeasurementType::TWO_WAY)
    return;
  RangingMeasures twr = data.twoWayRangingMeasure();
  for (int i = 0; i < data.available(); i++) {
    Serial.print("M,");
    Serial.print(millis());
    Serial.print(',');
    Serial.print(data.seqCtr());
    Serial.print(',');
    Serial.print(twr[i].status);
    Serial.print(',');
    Serial.println(twr[i].distance);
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
