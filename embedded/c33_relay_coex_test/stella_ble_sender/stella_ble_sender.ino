// 중계 C33 시험의 BLE 상대(Stella #2). UWB 는 켜지 않고 BLE 중앙으로 ../c33_relay 에 붙어 200ms 마다 기록 하나를 쓴다.
// Stella 가 측거하면서 BLE 로 보낼 수 있는지는 따로 본다. 여기서는 C33 쪽만 시험하도록 BLE 만 쓴다.
// 기록: little-endian seq(4) stella_ms(4) distance(2). distance 는 가짜 값(100~149)이다.
// seq 는 재연결해도 이어서 C33 이 끊긴 동안 빠진 수를 셀 수 있다.
#include <ArduinoBLE.h>

// c33_relay 와 같아야 한다
#define RELAY_SERVICE_UUID "7c1a0101-5e3f-4b8e-9a2d-1f6c0b5e9a10"
#define RELAY_RX_UUID "7c1a0102-5e3f-4b8e-9a2d-1f6c0b5e9a10"
#define RECORD_LEN 10
#define SEND_INTERVAL_MS 200
#define STAT_INTERVAL_MS 5000
// 응답 있는 쓰기로 바꾸려면 true. 기본은 앵커가 실제로 쓸 응답 없는 쓰기
#define WRITE_WITH_RESPONSE false

static uint32_t seq = 0;
static uint32_t sent = 0, writeFail = 0, connects = 0, connectFail = 0;

static bool sendRecord(BLECharacteristic &c) {
  uint8_t buf[RECORD_LEN];
  uint32_t ms = millis();
  uint16_t distance = 100 + seq % 50;
  memcpy(buf, &seq, 4);
  memcpy(buf + 4, &ms, 4);
  memcpy(buf + 8, &distance, 2);
  // 실패해도 seq 를 올린다. C33 의 lost 가 이 쪽 write_fail 과 맞는지 본다
  seq++;
  return c.writeValue(buf, RECORD_LEN, WRITE_WITH_RESPONSE);
}

static void printStat(int state) {
  // state: 0 찾는 중, 1 연결됨. 값은 누적
  Serial.print("[STAT] t_ms=");
  Serial.print(millis());
  Serial.print(" state=");
  Serial.print(state);
  Serial.print(" seq=");
  Serial.print(seq);
  Serial.print(" sent=");
  Serial.print(sent);
  Serial.print(" write_fail=");
  Serial.print(writeFail);
  Serial.print(" connects=");
  Serial.print(connects);
  Serial.print(" connect_fail=");
  Serial.println(connectFail);
}

// 연결해서 끊길 때까지 보낸다
static void runConnection(BLEDevice &peer) {
  BLE.stopScan();
  Serial.print("[BLE] connecting ");
  Serial.println(peer.address());
  if (!peer.connect()) {
    connectFail++;
    return;
  }
  if (!peer.discoverAttributes()) {
    Serial.println("[BLE] discover failed");
    connectFail++;
    peer.disconnect();
    return;
  }
  BLECharacteristic rx = peer.characteristic(RELAY_RX_UUID);
  if (!rx) {
    Serial.println("[BLE] rx characteristic not found");
    connectFail++;
    peer.disconnect();
    return;
  }
  connects++;
  Serial.println("[BLE] connected");
  uint32_t lastSend = millis(), lastStat = millis();
  while (peer.connected()) {
    uint32_t now = millis();
    if (now - lastSend >= SEND_INTERVAL_MS) {
      lastSend = now;
      if (sendRecord(rx))
        sent++;
      else
        writeFail++;
    }
    if (now - lastStat >= STAT_INTERVAL_MS) {
      lastStat = now;
      printStat(1);
    }
    BLE.poll();
    delay(5);
  }
  Serial.println("[BLE] disconnected");
}

void setup() {
  Serial.begin(115200);
  for (uint32_t t0 = millis(); !Serial && millis() - t0 < 3000;)
    delay(10);
  Serial.println("=== Stella BLE sender for C33 relay test ===");
  if (!BLE.begin()) {
    Serial.println("[BLE] FAIL begin");
    while (true)
      delay(1000);
  }
}

void loop() {
  static uint32_t lastStat = 0;
  BLE.scanForUuid(RELAY_SERVICE_UUID);
  uint32_t t0 = millis();
  while (millis() - t0 < 1000) {
    BLEDevice peer = BLE.available();
    if (peer) {
      runConnection(peer);
      return;
    }
    delay(10);
  }
  BLE.stopScan();
  if (millis() - lastStat >= STAT_INTERVAL_MS) {
    lastStat = millis();
    printStat(0);
  }
}
