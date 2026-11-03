// [동시 측거 테스트] Arduino Stella 한 대가 안드로이드 폰 두 대와 동시에 측거되는지 확인한다.
// 스텔라는 세션 두 개를 동시에 돌리고(세션마다 프리앰블 코드가 달라야 섞이지 않는다), 둘 다 폰이 부르고 이 보드가 대답한다.
//   세션 A: 이 보드 33:33 <-> 폰 1 44:44, 세션 0x4E470002, 프리앰블 10  (stella_tag_phone.ino와 같은 값)
//   세션 B: 이 보드 33:33 <-> 폰 2 55:55, 세션 0x4E470003, 프리앰블 11
// 폰 쪽은 테스트 앱(android/uwb-ble-test) 스텔라 탭에서 위 값을 넣는다. 채널 9, 240ms, 슬롯 6, 정적 STS 키, 호핑 1은 두 세션 공통.
// 시리얼 출력: "# uwb A <cm>" / "# uwb B <cm>" (상대 주소로 구분)
#include "StellaUWB.h"

const uint32_t UWB_INTERVAL_MS = 240;
const uint32_t STATE_CHECK_MS = 1000;
const uint8_t SESSION_IDLE = 0x03;  // UCI 세션 상태: 폰이 측거를 멈추면 이 값이 된다

uint8_t devAddr[] = {0x33, 0x33};
uint8_t phone1Addr[] = {0x44, 0x44};
uint8_t phone2Addr[] = {0x55, 0x55};
UWBMacAddress srcAddr(UWBMacAddress::Size::SHORT, devAddr);
UWBMacAddress dstA(UWBMacAddress::Size::SHORT, phone1Addr);
UWBMacAddress dstB(UWBMacAddress::Size::SHORT, phone2Addr);
UWBTracker sessionA(0x4E470002, srcAddr, dstA, uwb::DeviceRole::RESPONDER, uwb::DeviceType::CONTROLEE);
UWBTracker sessionB(0x4E470003, srcAddr, dstB, uwb::DeviceRole::RESPONDER, uwb::DeviceType::CONTROLEE);

uint32_t stateAt = 0;

void rangingHandler(UWBRangingData &data) {
  if (data.measureType() != (uint8_t)uwb::MeasurementType::TWO_WAY) return;
  RangingMeasures twr = data.twoWayRangingMeasure();
  for (int i = 0; i < data.available(); i++) {
    if (twr[i].status != 0 || twr[i].distance == 0xFFFF) continue;
    // 상대 주소 첫 바이트로 어느 폰인지 구분 (0x44 폰1 = A, 0x55 폰2 = B)
    char who = twr[i].peer_addr[0] == 0x44 ? 'A' : (twr[i].peer_addr[0] == 0x55 ? 'B' : '?');
    Serial.print("# uwb ");
    Serial.print(who);
    Serial.print(' ');
    Serial.print(twr[i].distance);
    Serial.print(" t=");
    Serial.println(millis());
  }
}

// 세션 하나를 폰 설정에 맞춰 만들고 시작한다
void startSession(UWBTracker &s, uint32_t preamble, const char *name) {
  s.appParams.channel(9);
  s.appParams.rangingDuration(UWB_INTERVAL_MS);
  s.appParams.slotPerRR(6);
  s.appParams.preambleCodeIndex(preamble);
  UWBSessionManager.addSession(s);
  uwb::Status initSt = s.init();
  uint8_t stsIv[6] = {0x01, 0x02, 0x03, 0x04, 0x05, 0x06};
  uwb::Status stsSt = s.staticSts(0x0708, stsIv);
  uwb::Status hopSt = s.appConfig(uwb::AppConfigId::HoppingMode, 1);
  uwb::Status startSt = s.start();
  Serial.print("# session ");
  Serial.print(name);
  Serial.print(" preamble=");
  Serial.print(preamble);
  Serial.print(" init=0x");
  Serial.print((int)initSt, HEX);
  Serial.print(" sts=0x");
  Serial.print((int)stsSt, HEX);
  Serial.print(" hop=0x");
  Serial.print((int)hopSt, HEX);
  Serial.print(" start=0x");
  Serial.println((int)startSt, HEX);
}

// 폰이 멈췄다가 다시 시작해도 받을 수 있게 IDLE이면 다시 start()
void restartIfIdle(UWBTracker &s, const char *name) {
  uint8_t st = 0xFF;
  if (s.state(st) != uwb::Status::SUCCESS || st != SESSION_IDLE) return;
  uwb::Status r = s.start();
  Serial.print("# restart ");
  Serial.print(name);
  Serial.print("=0x");
  Serial.println((int)r, HEX);
}

void setup() {
  Serial.begin(115200);
  uint32_t t = millis();
  while (!Serial && millis() - t < 3000) delay(10);
  delay(1000);
  UWB.registerRangingCallback(rangingHandler);
  UWB.begin(Serial, uwb::LogLevel::UWB_INFO_LEVEL);
  while (UWB.state() != 0) delay(10);

  startSession(sessionA, 10, "A(phone1 44:44)");
  startSession(sessionB, 11, "B(phone2 55:55)");
  stateAt = millis();
}

void loop() {
  if (millis() - stateAt < STATE_CHECK_MS) return;
  stateAt = millis();
  restartIfIdle(sessionA, "A");
  restartIfIdle(sessionB, "B");
}
