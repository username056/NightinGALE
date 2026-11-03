// [폰 측거 테스트용] Arduino Stella: UWB만 남긴 최소 스케치. 간호사 폰(갤럭시 폴드5)이 컨트롤러, 이 보드가 컨트롤리다.
// 원본 ../stella_tag_fall.ino에서 가속도(SC7A20)·BLE 전송·전압 측정·부팅 원인을 빼고, UWB 설정을 폰에 맞췄다.
// 폰 쪽은 테스트 앱(android/uwb-ble-test) 스텔라 탭. 기본값이 이 스케치와 같다:
//   내 주소 44:44, 상대 주소 33:33, 세션 0x4E470002, 채널 9, 프리앰블 10
// 폰이 정하는 값에 맞춘 것(폰 logcat의 SessionSetAppConfig로 확인):
//   채널 9: 한국에서 폰은 채널 5가 막혀 있다(UciStatusRegulationUwbOff)
//   240ms, 슬롯 6개/라운드: 폰(Android) 기본값
//   정적 STS 키 vendor 0x0708 + IV 01~06: 폰 앱 세션 키 08 07 01 02 03 04 05 06
//   라운드 호핑 1: 폰이 HoppingMode=1로 보낸다
// 이 설정에서는 C33 짝(채널 5, 200ms, 슬롯 25)과 측거되지 않는다.
#include "StellaUWB.h"

// 원본 짝 2와 같은 세션 ID. 주소가 달라 C33 짝과 섞이지 않는다
#define SESSION_ID 0x4E470002
const uint32_t UWB_INTERVAL_MS = 240;
const uint32_t STATE_CHECK_MS = 1000;

// UCI 세션 상태 값(UWBSession::state()가 돌려준다)
const uint8_t SESSION_IDLE = 0x03;

// 이 보드 0x3333, 상대(간호사 폰) 0x4444. 원본(이 보드 0x2222, C33 0x1111)과 겹치지 않게 했다
uint8_t devAddr[] = {0x33, 0x33};
uint8_t peerAddr[] = {0x44, 0x44};
UWBMacAddress srcAddr(UWBMacAddress::Size::SHORT, devAddr);
UWBMacAddress dstAddr(UWBMacAddress::Size::SHORT, peerAddr);
UWBTracker uwbSession(SESSION_ID, srcAddr, dstAddr, uwb::DeviceRole::RESPONDER, uwb::DeviceType::CONTROLEE);

uint32_t stateAt = 0;

void rangingHandler(UWBRangingData &data) {
  if (data.measureType() != (uint8_t)uwb::MeasurementType::TWO_WAY) return;
  RangingMeasures twr = data.twoWayRangingMeasure();
  for (int i = 0; i < data.available(); i++) {
    if (twr[i].status == 0 && twr[i].distance != 0xFFFF) {
      Serial.print("# uwb ");
      Serial.println(twr[i].distance);
    }
  }
}

void setup() {
  Serial.begin(115200);
  uint32_t t = millis();
  while (!Serial && millis() - t < 3000) delay(10);

  // 원본과 같이 시리얼 대기 뒤 1초 더 기다렸다가 기본 로그 수준(INFO)으로 시작한다
  delay(1000);
  UWB.registerRangingCallback(rangingHandler);
  UWB.begin(Serial, uwb::LogLevel::UWB_INFO_LEVEL);
  while (UWB.state() != 0) delay(10);

  uwbSession.appParams.channel(9);
  uwbSession.appParams.rangingDuration(UWB_INTERVAL_MS);
  uwbSession.appParams.slotPerRR(6);
  UWBSessionManager.addSession(uwbSession);
  uwb::Status initSt = uwbSession.init();

  // 아래 둘은 appParams에 setter가 없어 init()으로 세션을 만든 뒤, start() 전에 칩에 바로 쓴다
  uint8_t stsIv[6] = {0x01, 0x02, 0x03, 0x04, 0x05, 0x06};
  uwb::Status stsSt = uwbSession.staticSts(0x0708, stsIv);
  uwb::Status hopSt = uwbSession.appConfig(uwb::AppConfigId::HoppingMode, 1);
  uwb::Status startSt = uwbSession.start();

  Serial.print("# uwb session init=0x");
  Serial.print((int)initSt, HEX);
  Serial.print(" sts=0x");
  Serial.print((int)stsSt, HEX);
  Serial.print(" hop=0x");
  Serial.print((int)hopSt, HEX);
  Serial.print(" start=0x");
  Serial.println((int)startSt, HEX);
  stateAt = millis();
}

void loop() {
  // 폰에서 측거를 멈추면 폰이 종료 신호를 보내고 이 보드의 세션은 IDLE로 멈춘다.
  // 폰에서 다시 측거 시작을 누르면 받을 수 있게, 1초마다 상태를 보고 IDLE이면 다시 start()한다.
  // 설정(채널·STS 키·호핑)은 세션에 남아 있어 다시 쓰지 않아도 된다
  if (millis() - stateAt < STATE_CHECK_MS) return;
  stateAt = millis();

  uint8_t st = 0xFF;
  if (uwbSession.state(st) != uwb::Status::SUCCESS || st != SESSION_IDLE) return;
  uwb::Status s = uwbSession.start();
  Serial.print("# uwb restart=0x");
  Serial.println((int)s, HEX);
}
