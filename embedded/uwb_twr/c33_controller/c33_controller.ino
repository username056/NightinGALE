// Portenta C33 + UWB Shield 1:1 TWR Controller (MAC 0x1111 -> 0x2222, 세션 0x11223344)
// 출처: https://github.com/Truesense-it/PortentaUWBShield/issues/5#issuecomment-6439233572 (MomooXI, 2026-10-27)
// 공식 UWB_RangingController로는 세션 시작이 실패해 이 코드를 그대로 썼다. 짝은 ../c33_controlee
#include <PortentaUWBShield.h>

void rangingHandler(UWBRangingData &data) {
  Serial.print("[RANGING] Type: ");
  Serial.print(data.measureType());
  Serial.print(" | Measurement: ");
  Serial.println(data.available());

  if (data.measureType() != (uint8_t)uwb::MeasurementType::TWO_WAY)
      return;


  RangingMeasures twr = data.twoWayRangingMeasure();

  for (int i = 0; i < data.available(); i++) {
    Serial.print("[MEASUREMENT] Status: ");
    Serial.print(twr[i].status);
    Serial.print(" | Distance raw: ");
    Serial.println(twr[i].distance);

  if (twr[i].status == 0 && twr[i].distance != 0xFFFF) {
    Serial.print("[OK] Distance: ");
    Serial.print(twr[i].distance);
    Serial.println(" cm");
      }
    }
  }


void setup() {
  Serial.begin(115200);
  delay(2000);

  Serial.println("=== A1 CONTROLLER ===");
  uint8_t local[] = {0x11, 0x11};
  uint8_t remote[] = {0x22, 0x22};
  UWBMacAddress src(UWBMacAddress::Size::SHORT, local);
  UWBMacAddress dst(UWBMacAddress::Size::SHORT, remote);
  UWB.registerRangingCallback(rangingHandler);
  Serial.println("[1] UWB.begin");
  UWB.begin(Serial, uwb::LogLevel::UWB_RX_LEVEL);
  uint32_t startTime = millis();

  while (UWB.state() != 0) {
    if (millis() - startTime > 10000) {
      Serial.println("[FAil] UWB not ready");
      while (true)
      delay(1000);
      }
    delay(50);
    }

  Serial.println("[2] UWB ready");


  static UWBRangingController session( 0x11223344, src, dst );
  UWBSessionManager.addSession(session);
  Serial.println("[3] Session init");
  uwb::Status result = session.init();
  Serial.print("[INIT] Status: 0x");
  Serial.println((int)result, HEX);

  if (result != uwb::Status::SUCCESS) {
    Serial.println("[FAIL] Init");
    return; }

  delay(500);
  Serial.println("[4] Session start"); result = session.start();
  Serial.print("[START] Status: 0x");
  Serial.println((int)result, HEX);

  if (result == uwb::Status::SUCCESS) {
    Serial.println("[OK] Start accepted");
    }
    else {
      Serial.println("[FAIL] Start failed");
      }
    }

void loop() { delay(1000); }
