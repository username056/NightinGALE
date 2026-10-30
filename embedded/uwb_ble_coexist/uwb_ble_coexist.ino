// C15 후속 시험: Portenta C33 + UWB Shield에서 200ms 측거 중 BLE Notify로 노트북에 데이터를 보낼 수 있는지 확인한다(S15P31C101-477).
// C33의 Wi-Fi는 ESP32-C3와 SPI로 붙어 UWB와 충돌하지만, BLE는 같은 모듈을 UART(Serial5, HCI)로 쓴다.
// 짝: Stella에 ../uwb_twr/stella_controlee. 수신: 노트북에서 ble_receiver.py
// UWB 세션 부분은 ../uwb_twr/c33_controller(이슈 #5 우회 코드)와 같은 순서·값을 쓴다.
#include <PortentaUWBShield.h>
#include <ArduinoBLE.h>

// 'B' UWB 세션 시작 → 10초 뒤 BLE 시작 / 'C' BLE 시작 → UWB 세션 시작
#define TEST_ORDER 'B'
// 우회 코드와 같게 둔다. 로그가 너무 많으면 uwb::LogLevel::UWB_INFO_LEVEL로 낮춰 다시 시험한다
#define UWB_LOG_LEVEL uwb::LogLevel::UWB_RX_LEVEL

#define NOTIFY_INTERVAL_MS 200
// B에서 BLE를 켜기 전에 측거만 도는 시간. 이 동안의 [STAT]이 같은 실행 안의 기준값이 된다
#define B_BLE_DELAY_MS 10000
#define BLE_NAME "C33-UWB-TEST"

// 폰 측거용 NUS(6E400001…)와 섞이지 않게 별도 UUID를 쓴다
BLEService testService("7c1a0001-5e3f-4b8e-9a2d-1f6c0b5e9a10");
// 15바이트 little-endian: order(1) seq(4) board_ms(4) cb_total(2) ok_total(2) last_distance(2)
BLECharacteristic statChar("7c1a0002-5e3f-4b8e-9a2d-1f6c0b5e9a10", BLERead | BLENotify, 15, true);

volatile uint32_t cbCount = 0;   // 측거 콜백 수
volatile uint32_t okCount = 0;   // status 0이고 distance가 유효한 측정 수
volatile uint16_t lastDistance = 0xFFFF;

bool bleUp = false;
uint32_t notifySeq = 0;
uint32_t notifyOk = 0;
uint32_t notifyFail = 0;

void rangingHandler(UWBRangingData &data) {
  cbCount++;
  if (data.measureType() != (uint8_t)uwb::MeasurementType::TWO_WAY)
    return;
  RangingMeasures twr = data.twoWayRangingMeasure();
  for (int i = 0; i < data.available(); i++) {
    if (twr[i].status == 0 && twr[i].distance != 0xFFFF) {
      okCount++;
      lastDistance = twr[i].distance;
    }
  }
}

void startUwb() {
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

void startBle() {
  Serial.println("[BLE] begin");
  if (!BLE.begin()) {
    Serial.println("[BLE] FAIL begin");
    return;
  }
  BLE.setLocalName(BLE_NAME);
  BLE.setAdvertisedService(testService);
  testService.addCharacteristic(statChar);
  BLE.addService(testService);
  BLE.advertise();
  Serial.print("[BLE] advertising as ");
  Serial.println(BLE_NAME);
  bleUp = true;
}

void sendNotify() {
  uint8_t buf[15];
  uint32_t ms = millis();
  uint16_t cb = (uint16_t)cbCount, ok = (uint16_t)okCount, d = lastDistance;
  buf[0] = TEST_ORDER;
  memcpy(&buf[1], &notifySeq, 4);
  memcpy(&buf[5], &ms, 4);
  memcpy(&buf[9], &cb, 2);
  memcpy(&buf[11], &ok, 2);
  memcpy(&buf[13], &d, 2);
  notifySeq++;
  if (statChar.writeValue(buf, sizeof(buf)))
    notifyOk++;
  else
    notifyFail++;
}

void setup() {
  Serial.begin(115200);
  delay(2000);
  Serial.print("=== C15 UWB + BLE order ");
  Serial.print(TEST_ORDER);
  Serial.println(" ===");

  if (TEST_ORDER == 'C')
    startBle();
  startUwb();
}

void loop() {
  static uint32_t lastSend = 0;
  static uint32_t lastStat = 0;
  static uint32_t prevCb = 0, prevOk = 0, prevNotifyOk = 0, prevNotifyFail = 0;
  static uint32_t loopStart = millis();
  static bool bleTried = false;
  uint32_t now = millis();

  if (TEST_ORDER == 'B' && !bleTried && now - loopStart >= B_BLE_DELAY_MS) {
    bleTried = true;
    startBle();
    now = millis();
  }

  bool linked = false;
  if (bleUp) {
    BLE.poll();
    linked = BLE.connected();
    if (linked && now - lastSend >= NOTIFY_INTERVAL_MS) {
      lastSend = now;
      sendNotify();
    }
  }

  // 1초마다 직전 1초의 콜백·성공·Notify 수를 찍는다. ble: -1 미시작, 0 광고 중, 1 연결됨
  if (now - lastStat >= 1000) {
    lastStat = now;
    uint32_t cb = cbCount, ok = okCount;
    Serial.print("[STAT] order=");
    Serial.print(TEST_ORDER);
    Serial.print(" t_ms=");
    Serial.print(now);
    Serial.print(" cb=");
    Serial.print(cb - prevCb);
    Serial.print(" ok=");
    Serial.print(ok - prevOk);
    Serial.print(" d=");
    Serial.print(lastDistance);
    Serial.print(" ble=");
    Serial.print(bleUp ? (linked ? 1 : 0) : -1);
    Serial.print(" notify_ok=");
    Serial.print(notifyOk - prevNotifyOk);
    Serial.print(" notify_fail=");
    Serial.println(notifyFail - prevNotifyFail);
    prevCb = cb;
    prevOk = ok;
    prevNotifyOk = notifyOk;
    prevNotifyFail = notifyFail;
  }
  delay(10);
}
