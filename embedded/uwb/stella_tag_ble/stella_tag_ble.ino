// [환자 태그] Arduino Stella: BLE로 대기하다가 간호사 폰이 연결해 주소를 보내면 그 폰과 UWB 측거 세션을 연다.
//
// 흐름
//   1) 보드: BLE 광고(NUS 서비스, 이름 NG-TAG-3333)로 대기. UWB 세션은 아직 없음.
//   2) 폰: BLE로 연결 → RX에 START 메시지 쓰기
//        START = 0x0B | 폰 UWB 주소 2B | 세션 ID 4B(빅엔디언) | 채널 1B | 프리앰블 1B   (9바이트)
//   3) 보드: 그 값으로 대답(RESPONDER/CONTROLEE) 세션을 만들고 시작 → TX로 0x02 | 상태 1B 알림
//   4) 폰: 0x02를 받으면 자기 쪽 측거 세션(부르는 쪽) 시작
//   5) 폰이 0x0C를 쓰거나 BLE가 끊기면 보드는 세션을 닫고 다시 광고 대기
// 폰이 측거를 잠깐 멈췄다 다시 시작하면 보드 세션이 IDLE이 되므로 1초마다 보고 다시 start()한다.
//
// 이 보드의 UWB 주소는 DEV_ADDR, BLE 이름은 "NG-TAG-" + 주소 4자리. 간호사 앱은 설정의 태그 주소와 이 이름을 맞춰 연결한다.
// 폰 쪽 고정값(폰이 정함): 채널 9, 240 ms, 슬롯 6, 정적 STS 키 vendor 0x0708 + IV 01~06, 라운드 호핑 1.
#include "StellaUWB.h"
#include <ArduinoBLE.h>

uint8_t DEV_ADDR[] = {0x33, 0x33};
const char *BLE_NAME = "NG-TAG-3333";

const uint32_t UWB_INTERVAL_MS = 240;
const uint32_t STATE_CHECK_MS = 1000;
const uint8_t SESSION_IDLE = 0x03;

const uint8_t MSG_START = 0x0B;
const uint8_t MSG_STOP = 0x0C;
const uint8_t RSP_STARTED = 0x02;
const uint8_t RSP_STOPPED = 0x03;

BLEService nusService("6E400001-B5A3-F393-E0A9-E50E24DCCA9E");
BLECharacteristic rxChar("6E400002-B5A3-F393-E0A9-E50E24DCCA9E", BLEWrite | BLEWriteWithoutResponse, 20);
BLECharacteristic txChar("6E400003-B5A3-F393-E0A9-E50E24DCCA9E", BLENotify, 20);

UWBMacAddress srcAddr(UWBMacAddress::Size::SHORT, DEV_ADDR);
UWBTracker *session = nullptr;
uint32_t sessionId = 0;
uint8_t peerAddr[2] = {0, 0};
uint32_t stateAt = 0;
bool wasConnected = false;

void rangingHandler(UWBRangingData &data) {
  if (data.measureType() != (uint8_t)uwb::MeasurementType::TWO_WAY) return;
  RangingMeasures twr = data.twoWayRangingMeasure();
  for (int i = 0; i < data.available(); i++) {
    if (twr[i].status == 0 && twr[i].distance != 0xFFFF) {
      Serial.print("# uwb ");
      Serial.print(twr[i].distance);
      Serial.print(" t=");
      Serial.println(millis());
    }
  }
}

void notify(uint8_t code, uint8_t status) {
  uint8_t msg[2] = {code, status};
  txChar.writeValue(msg, 2);
}

void stopSession(const char *why) {
  if (session == nullptr) return;
  session->stop();
  UWBSessionManager.deleteSession(sessionId);
  delete session;
  session = nullptr;
  Serial.print("# uwb session closed (");
  Serial.print(why);
  Serial.println(")");
}

// 폰이 보낸 값으로 대답 세션을 만들고 시작한다
void startSession(const uint8_t *addr, uint32_t id, uint8_t channel, uint8_t preamble) {
  stopSession("restart");
  peerAddr[0] = addr[0]; peerAddr[1] = addr[1];
  sessionId = id;
  UWBMacAddress dstAddr(UWBMacAddress::Size::SHORT, peerAddr);
  session = new UWBTracker(id, srcAddr, dstAddr, uwb::DeviceRole::RESPONDER, uwb::DeviceType::CONTROLEE);
  session->appParams.channel(channel);
  session->appParams.rangingDuration(UWB_INTERVAL_MS);
  session->appParams.slotPerRR(6);
  session->appParams.preambleCodeIndex(preamble);
  UWBSessionManager.addSession(*session);
  uwb::Status initSt = session->init();
  uint8_t stsIv[6] = {0x01, 0x02, 0x03, 0x04, 0x05, 0x06};
  uwb::Status stsSt = session->staticSts(0x0708, stsIv);
  uwb::Status hopSt = session->appConfig(uwb::AppConfigId::HoppingMode, 1);
  uwb::Status startSt = session->start();

  Serial.print("# uwb session peer=");
  Serial.print(peerAddr[0], HEX); Serial.print(':'); Serial.print(peerAddr[1], HEX);
  Serial.print(" id=0x"); Serial.print(id, HEX);
  Serial.print(" ch="); Serial.print(channel);
  Serial.print(" preamble="); Serial.print(preamble);
  Serial.print(" init=0x"); Serial.print((int)initSt, HEX);
  Serial.print(" sts=0x"); Serial.print((int)stsSt, HEX);
  Serial.print(" hop=0x"); Serial.print((int)hopSt, HEX);
  Serial.print(" start=0x"); Serial.println((int)startSt, HEX);
  notify(RSP_STARTED, (uint8_t)startSt);
}

void handleRx() {
  int n = rxChar.valueLength();
  const uint8_t *v = rxChar.value();
  if (n < 1) return;
  if (v[0] == MSG_START && n >= 9) {
    uint32_t id = ((uint32_t)v[3] << 24) | ((uint32_t)v[4] << 16) | ((uint32_t)v[5] << 8) | v[6];
    startSession(&v[1], id, v[7], v[8]);
  } else if (v[0] == MSG_STOP) {
    stopSession("phone stop");
    notify(RSP_STOPPED, 0);
  } else {
    Serial.print("# ble unknown msg 0x");
    Serial.print(v[0], HEX);
    Serial.print(" len=");
    Serial.println(n);
  }
}

void setup() {
  Serial.begin(115200);
  uint32_t t = millis();
  while (!Serial && millis() - t < 3000) delay(10);
  delay(1000);

  UWB.registerRangingCallback(rangingHandler);
  UWB.begin(Serial, uwb::LogLevel::UWB_INFO_LEVEL);
  while (UWB.state() != 0) delay(10);
  Serial.println("# uwb ready (no session yet)");

  if (!BLE.begin()) {
    Serial.println("# ble begin failed");
    while (true) delay(1000);
  }
  BLE.setLocalName(BLE_NAME);
  BLE.setDeviceName(BLE_NAME);
  BLE.setAdvertisedService(nusService);
  nusService.addCharacteristic(rxChar);
  nusService.addCharacteristic(txChar);
  BLE.addService(nusService);
  BLE.setAdvertisingInterval(160);  // 100 ms
  BLE.advertise();
  Serial.print("# ble advertising ");
  Serial.println(BLE_NAME);
  stateAt = millis();
}

void loop() {
  BLE.poll();
  BLEDevice central = BLE.central();
  bool connected = central && central.connected();
  if (connected && !wasConnected) {
    Serial.print("# ble connected ");
    Serial.println(central.address());
  }
  if (!connected && wasConnected) {
    Serial.println("# ble disconnected");
    stopSession("ble lost");
    BLE.advertise();
  }
  wasConnected = connected;

  if (rxChar.written()) handleRx();

  if (millis() - stateAt < STATE_CHECK_MS) return;
  stateAt = millis();
  if (session == nullptr) return;
  uint8_t st = 0xFF;
  if (session->state(st) != uwb::Status::SUCCESS || st != SESSION_IDLE) return;
  uwb::Status s = session->start();
  Serial.print("# uwb restart=0x");
  Serial.println((int)s, HEX);
}
