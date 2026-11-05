// Stella 앵커 C 가 UWB 측거를 유지하면서 측정을 BLE 로 C33 에 보낼 수 있는지 본다.
// 측거는 ../../uwb_onetomany/stella_onetomany 와 같다(개시자 0x1111, 세션 0x11223344). 짝 태그는 Stella #2 의 공식
// StellaUWB/UWB_MulticastResponder(0x2222). BLE 는 중앙으로 ../c33_ble_receiver(UWB·Wi-Fi 없는 C33)에 붙는다.
// 기록 형식·UUID 는 ../../c33_relay_coex_test/c33_relay 와 같다. 나중에 받는 쪽을 중계 C33 으로 바꾸면 그대로 이어진다.
// 기록: little-endian seq(4) stella_ms(4) distance(2). 태그 0x2222 측정 하나마다 하나. 실패한 측정은 distance 0xFFFF.
// 측거 콜백에서는 BLE 를 부르지 않는다. 링 버퍼에 넣고 loop() 가 꺼내 보낸다.
#include <ArduinoBLE.h>
#include "StellaUWB.h"

// c33_relay 와 같아야 한다
#define RELAY_SERVICE_UUID "7c1a0101-5e3f-4b8e-9a2d-1f6c0b5e9a10"
#define RELAY_RX_UUID "7c1a0102-5e3f-4b8e-9a2d-1f6c0b5e9a10"
#define RECORD_LEN 10
// 측거만 도는 시간. 이 동안의 [STAT] 이 같은 실행 안의 기준값이 된다
#define BLE_DELAY_MS 10000
#define STAT_INTERVAL_MS 5000
// 200ms 측거면 32개 ≈ 6.4초. 끊긴 동안 넘치는 것은 ring_drop 으로 센다
#define RING_SIZE 32
// 응답 있는 쓰기로 바꾸려면 true. 기본은 앵커가 실제로 쓸 응답 없는 쓰기
#define WRITE_WITH_RESPONSE false

struct Record {
  uint32_t seq;
  uint32_t stellaMs;
  uint16_t distance;
};

// 측거 콜백이 넣고(head) loop() 가 꺼낸다(tail)
static Record ring[RING_SIZE];
static volatile uint32_t ringHead = 0, ringTail = 0;
static volatile uint32_t cbCount = 0, okCount = 0, ringDrop = 0;
static volatile uint16_t lastDistance = 0xFFFF;
// 마지막 실패 측정의 status(0 이면 아직 실패 없음). 2 는 태그 응답 없음(위 U4 시험)
static volatile uint8_t lastFailStatus = 0;
static uint32_t nextSeq = 0;

static uint32_t sent = 0, writeFail = 0, connects = 0, connectFail = 0;
static bool bleUp = false;

void rangingHandler(UWBRangingData &data) {
  if (data.measureType() != (uint8_t)uwb::MeasurementType::TWO_WAY)
    return;
  cbCount = cbCount + 1;
  RangingMeasures twr = data.twoWayRangingMeasure();
  for (int i = 0; i < data.available(); i++) {
    const uwb::twr_mesr &m = twr[i];
    if (m.peer_addr[0] != 0x22 || m.peer_addr[1] != 0x22)
      continue;
    bool ok = m.status == 0 && m.distance != 0xFFFF;
    if (ok) {
      okCount = okCount + 1;
      lastDistance = m.distance;
    } else {
      lastFailStatus = m.status;
    }
    // BLE 를 켜기 전에는 쌓지 않는다. seq 는 BLE 로 보낼 기록에만 붙인다
    if (!bleUp)
      continue;
    if (ringHead - ringTail >= RING_SIZE) {
      ringDrop = ringDrop + 1;
      nextSeq++;  // 버린 기록도 seq 를 쓴다. C33 의 lost 에 잡힌다
      continue;
    }
    Record &r = ring[ringHead % RING_SIZE];
    r.seq = nextSeq++;
    r.stellaMs = millis();
    r.distance = ok ? m.distance : 0xFFFF;
    ringHead = ringHead + 1;
  }
}

static void startUwb() {
  uint8_t devAddr[] = {0x11, 0x11};
  UWBMacAddress srcAddr(UWBMacAddress::Size::SHORT, devAddr);
  uint8_t tag[] = {0x22, 0x22};
  UWBMacAddress tagAddr(UWBMacAddress::Size::SHORT, tag);
  UWBMacAddressList dest(UWBMacAddress::Size::SHORT);
  dest.add(tagAddr);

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

static bool sendRecord(BLECharacteristic &c, const Record &r) {
  uint8_t buf[RECORD_LEN];
  memcpy(buf, &r.seq, 4);
  memcpy(buf + 4, &r.stellaMs, 4);
  memcpy(buf + 8, &r.distance, 2);
  return c.writeValue(buf, RECORD_LEN, WRITE_WITH_RESPONSE);
}

// 직전 5초: cb·ok(200ms 측거면 약 25). 누적: 나머지. ble: -1 아직 안 켬, 0 찾는 중, 1 연결됨
static void printStat(int ble) {
  static uint32_t prevCb = 0, prevOk = 0, prevSent = 0;
  uint32_t cb = cbCount, ok = okCount;
  Serial.print("[STAT] t_ms=");
  Serial.print(millis());
  Serial.print(" cb=");
  Serial.print(cb - prevCb);
  Serial.print(" ok=");
  Serial.print(ok - prevOk);
  Serial.print(" d=");
  Serial.print(lastDistance);
  Serial.print(" fail_st=");
  Serial.print(lastFailStatus);
  Serial.print(" | ble=");
  Serial.print(ble);
  Serial.print(" sent=");
  Serial.print(sent - prevSent);
  Serial.print(" ring=");
  Serial.print(ringHead - ringTail);
  Serial.print(" ring_drop=");
  Serial.print(ringDrop);
  Serial.print(" write_fail=");
  Serial.print(writeFail);
  Serial.print(" connects=");
  Serial.print(connects);
  Serial.print(" connect_fail=");
  Serial.println(connectFail);
  prevCb = cb;
  prevOk = ok;
  prevSent = sent;
}

// 연결해서 끊길 때까지 링 버퍼를 비운다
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
  uint32_t lastStat = millis();
  while (peer.connected()) {
    while (ringTail != ringHead) {
      if (sendRecord(rx, ring[ringTail % RING_SIZE]))
        sent++;
      else
        writeFail++;
      ringTail = ringTail + 1;
    }
    if (millis() - lastStat >= STAT_INTERVAL_MS) {
      lastStat = millis();
      printStat(1);
    }
    BLE.poll();
    delay(5);
  }
  Serial.println("[BLE] disconnected");
}

void setup() {
  Serial.begin(115200);
  uint32_t t = millis();
  while (!Serial && (millis() - t < 3000))
    delay(10);
  delay(1000);
  Serial.println("=== Stella anchor C: UWB ranging + BLE send ===");
  startUwb();
}

void loop() {
  static uint32_t lastStat = 0;
  static uint32_t bootMs = millis();
  if (!bleUp) {
    if (millis() - bootMs >= BLE_DELAY_MS) {
      Serial.println("[BLE] begin");
      if (!BLE.begin()) {
        Serial.println("[BLE] FAIL begin");
        bootMs = millis();  // 기준값 구간을 이어 가며 다시 시도한다
      } else {
        bleUp = true;
      }
    }
    if (millis() - lastStat >= STAT_INTERVAL_MS) {
      lastStat = millis();
      printStat(-1);
    }
    delay(10);
    return;
  }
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
