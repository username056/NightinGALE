// Stella 앵커 BLE 송신 시험의 받는 쪽. C33 은 UWB·Wi-Fi 를 켜지 않고 BLE 주변기기로 쓰기만 받는다.
// C33 BLE 주변기기는 앞 시험(../../uwb_ble_coexist)에서 확인됐으므로, 문제가 나면 원인을 Stella 쪽으로 좁힐 수 있다.
// 서비스·특성·기록 형식은 ../../c33_relay_coex_test/c33_relay 와 같다. UWB Shield 는 끼워 둬도 되고 빼도 된다.
#include <ArduinoBLE.h>

#define BLE_NAME "C33-RELAY-TEST"
#define RELAY_SERVICE_UUID "7c1a0101-5e3f-4b8e-9a2d-1f6c0b5e9a10"
#define RELAY_RX_UUID "7c1a0102-5e3f-4b8e-9a2d-1f6c0b5e9a10"
// 기록 하나: little-endian seq(4) stella_ms(4) distance(2). 실패한 측정은 distance 0xFFFF
#define RECORD_LEN 10
#define STAT_INTERVAL_MS 5000

BLEService relayService(RELAY_SERVICE_UUID);
BLECharacteristic rxChar(RELAY_RX_UUID, BLEWrite | BLEWriteWithoutResponse, RECORD_LEN, true);

// 이벤트 처리기는 loop() 의 BLE.poll() 안에서 돈다
static uint32_t rx = 0, failed = 0, badLen = 0, lost = 0, seqBack = 0;
static uint32_t connectsCount = 0, disconnectsCount = 0;
static uint32_t expectedSeq = 0;
static bool haveSeq = false;
static uint16_t lastDistance = 0xFFFF;
static uint32_t lastRxMs = 0, maxGapMs = 0;

static void onConnected(BLEDevice) {
  connectsCount++;
  lastRxMs = 0;  // 끊긴 동안의 간격은 max_gap 에 넣지 않는다
}

static void onDisconnected(BLEDevice) {
  disconnectsCount++;
}

// Stella 의 seq 는 재연결해도 이어진다. 빠진 번호는 lost(끊긴 동안 버려진 것 포함), 줄어들면 Stella 재부팅이다
static void onRxWritten(BLEDevice, BLECharacteristic c) {
  if (c.valueLength() != RECORD_LEN) {
    badLen++;
    return;
  }
  const uint8_t *v = c.value();
  uint32_t seq;
  uint16_t distance;
  memcpy(&seq, v, 4);
  memcpy(&distance, v + 8, 2);
  rx++;
  if (distance == 0xFFFF)
    failed++;
  else
    lastDistance = distance;
  if (haveSeq && seq >= expectedSeq)
    lost += seq - expectedSeq;
  else if (haveSeq)
    seqBack++;
  expectedSeq = seq + 1;
  haveSeq = true;
  // 도착 간격(C33 시각). 200ms 측거면 약 200. 크게 벌어지면 BLE 가 기록을 붙잡고 있다가 몰아 보낸 것이다
  uint32_t now = millis();
  if (lastRxMs && now - lastRxMs > maxGapMs)
    maxGapMs = now - lastRxMs;
  lastRxMs = now;
}

void setup() {
  Serial.begin(115200);
  for (uint32_t t0 = millis(); !Serial && millis() - t0 < 3000;)
    delay(10);
  Serial.println("=== C33 BLE receiver for Stella anchor test ===");
  if (!BLE.begin()) {
    Serial.println("[BLE] FAIL begin");
    while (true)
      delay(1000);
  }
  BLE.setLocalName(BLE_NAME);
  BLE.setAdvertisedService(relayService);
  relayService.addCharacteristic(rxChar);
  BLE.addService(relayService);
  rxChar.setEventHandler(BLEWritten, onRxWritten);
  BLE.setEventHandler(BLEConnected, onConnected);
  BLE.setEventHandler(BLEDisconnected, onDisconnected);
  BLE.advertise();
  Serial.print("[BLE] advertising as ");
  Serial.print(BLE_NAME);
  Serial.print(" addr=");
  Serial.println(BLE.address());
}

void loop() {
  BLE.poll();
  static uint32_t lastStat = 0;
  static uint32_t prevRx = 0, prevFailed = 0, prevLost = 0;
  uint32_t now = millis();
  if (now - lastStat >= STAT_INTERVAL_MS) {
    lastStat = now;
    // 직전 5초: rx(약 25)·failed(측거 실패 기록)·lost·max_gap. 누적: 나머지. ble: 0 광고 중, 1 연결됨
    Serial.print("[RX] t_ms=");
    Serial.print(now);
    Serial.print(" ble=");
    Serial.print(BLE.connected() ? 1 : 0);
    Serial.print(" rx=");
    Serial.print(rx - prevRx);
    Serial.print(" failed=");
    Serial.print(failed - prevFailed);
    Serial.print(" lost=");
    Serial.print(lost - prevLost);
    Serial.print(" max_gap_ms=");
    Serial.print(maxGapMs);
    Serial.print(" d=");
    Serial.print(lastDistance);
    Serial.print(" | lost_total=");
    Serial.print(lost);
    Serial.print(" bad_len=");
    Serial.print(badLen);
    Serial.print(" seq_back=");
    Serial.print(seqBack);
    Serial.print(" connects=");
    Serial.print(connectsCount);
    Serial.print(" disconnects=");
    Serial.println(disconnectsCount);
    prevRx = rx;
    prevFailed = failed;
    prevLost = lost;
    maxGapMs = 0;
  }
  delay(5);
}
