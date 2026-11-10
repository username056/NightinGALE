// 앵커 C(Stella): 태그와 UWB 로 거리를 재고 BLE 로 메인 앵커 B(../anchor_b)에 보낸다. B 가 서버로 올린다.
// 바탕: S15P31C101 embedded/stella_uwb_ble_test/stella_anchor_ble (S15P31C101-587, 17분 유실 0). 바꾼 것:
//   - 세션(1:N, 11/10): 태그의 1:N 세션 0x000E0001 에 응답자(MulticastResponder)로 참여. 앵커 MAC 0x00C1, preamble 10, 태그 0x0021
//   - BLE UUID: 팀 시험(7c1a0101…)과 섞이지 않게 7c1a0201… 로 바꿈. B 와 같아야 한다
//   - 오래된 기록(STALE_MS 보다 지난 것)은 보내지 않고 버린다(README: 끊긴 뒤 6초 넘은 거리가 먼저 가던 문제)
// 기록: little-endian seq(4) stella_ms(4) distance(2). 태그 측정 하나마다 하나. 실패한 측정은 distance 0xFFFF.
// 측거 콜백에서는 BLE 를 부르지 않는다. 링 버퍼에 넣고 loop() 가 꺼내 보낸다.
#include <ArduinoBLE.h>
#include "StellaUWB.h"

// 1:N(11/10): 태그(../tag)가 컨트롤러로 앵커 A·B·C 를 한 세션에서 차례로 잰다. 앵커는 응답자.
// 앵커마다 따로 세션을 열던 때는 앵커끼리 라운드가 겹쳐 0x21 로 25~50% 실패했다. 주기·슬롯은 태그와 같아야 한다
#ifndef UWB_INTERVAL_MS
#define UWB_INTERVAL_MS 100  // 10Hz. 라운드(10 × 2ms)의 정수배
#endif
#ifndef UWB_SLOTS
#define UWB_SLOTS 10
#endif
#define O2M_SESSION 0x000E0001  // 앵커 3개·태그 공통
#define O2M_PREAMBLE 10
// 성공이 이만큼 없으면 세션을 다시 연다. 태그가 세션을 다시 시작하면(재부팅) 응답자는 스스로 다시 붙지 못했다(11/10 시험)
#define UWB_RECOVER_MS 5000

// ../anchor_b 와 같아야 한다
#define RELAY_SERVICE_UUID "7c1a0201-5e3f-4b8e-9a2d-1f6c0b5e9a10"
#define RELAY_RX_UUID "7c1a0202-5e3f-4b8e-9a2d-1f6c0b5e9a10"
#define RECORD_LEN 10
// 측거만 도는 시간. 이 동안의 [STAT] 이 같은 실행 안의 기준값이 된다
#define BLE_DELAY_MS 3000
// 이보다 오래된 기록은 보내지 않는다(위치 표시에 의미 없는 지난 거리)
#define STALE_MS 2000
#define STAT_INTERVAL_MS 5000
#define BLE_LOST_REBOOT_MS 30000
// 100ms 측거면 32개 ≈ 3.2초. 끊긴 동안 넘치는 것은 ring_drop 으로 센다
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

static uint32_t sent = 0, writeFail = 0, connects = 0, connectFail = 0, stale = 0;
static bool bleUp = false;
static uint32_t lastLinkMs = 0;  // B 와 마지막으로 연결돼 있던 시각(부팅도 연결로 친다)


// ───── UWB 세션 다시 열기(응답자) ─────
static UWBSession *g_sess = nullptr;
static volatile uint32_t g_lastOkMs = 0;
static uint32_t g_restartAt = 0, g_restarts = 0;
static void uwbWatchdog() {
  uint32_t now = millis();
  if (!g_sess || now - g_lastOkMs < UWB_RECOVER_MS || now - g_restartAt < UWB_RECOVER_MS) return;
  g_restartAt = now;
  g_restarts++;
  uwb::Status a = g_sess->stop(), b = g_sess->deInit(), c = g_sess->init();
  uwb::Status d = (c == uwb::Status::SUCCESS) ? g_sess->start() : c;
  Serial.print("# uwb restart n=");
  Serial.print(g_restarts);
  Serial.print(" stop=0x");
  Serial.print((int)a, HEX);
  Serial.print(" deinit=0x");
  Serial.print((int)b, HEX);
  Serial.print(" init=0x");
  Serial.print((int)c, HEX);
  Serial.print(" start=0x");
  Serial.println((int)d, HEX);
}

void rangingHandler(UWBRangingData &data) {
  if (data.measureType() != (uint8_t)uwb::MeasurementType::TWO_WAY)
    return;
  cbCount = cbCount + 1;
  RangingMeasures twr = data.twoWayRangingMeasure();
  for (int i = 0; i < data.available(); i++) {
    const uwb::twr_mesr &m = twr[i];
    if (m.peer_addr[0] != 0x21 || m.peer_addr[1] != 0x00)
      continue;
    bool ok = m.status == 0 && m.distance != 0xFFFF;
    if (ok) g_lastOkMs = millis();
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
  uint8_t devAddr[] = {0xC1, 0x00};
  UWBMacAddress srcAddr(UWBMacAddress::Size::SHORT, devAddr);
  uint8_t tag[] = {0x21, 0x00};
  UWBMacAddress tagAddr(UWBMacAddress::Size::SHORT, tag);

  UWB.registerRangingCallback(rangingHandler);
  UWB.begin();
  Serial.println("[UWB] begin");
  while (UWB.state() != 0)
    delay(10);

  static MulticastResponder session(O2M_SESSION, srcAddr, tagAddr);
  session.appParams.channel(9);  // 국내 허용 대역(7.2~10.2GHz) 안. 기본값도 9 지만 명시한다
  session.appParams.preambleCodeIndex(O2M_PREAMBLE);
  session.appParams.rangingDuration(UWB_INTERVAL_MS);
  session.appParams.slotPerRR(UWB_SLOTS);
  UWBSessionManager.addSession(session);
  uwb::Status result = session.init();
  Serial.print("[UWB] init 0x");
  Serial.println((int)result, HEX);
  if (result != uwb::Status::SUCCESS)
    return;
  result = session.start();
  Serial.print("[UWB] start 0x");
  Serial.println((int)result, HEX);
  g_sess = &session;
  g_lastOkMs = millis();
}

static bool sendRecord(BLECharacteristic &c, const Record &r) {
  uint8_t buf[RECORD_LEN];
  memcpy(buf, &r.seq, 4);
  memcpy(buf + 4, &r.stellaMs, 4);
  memcpy(buf + 8, &r.distance, 2);
  return c.writeValue(buf, RECORD_LEN, WRITE_WITH_RESPONSE);
}

// 직전 5초: cb·ok(9Hz 측거면 약 45). 누적: 나머지. ble: -1 아직 안 켬, 0 찾는 중, 1 연결됨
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
  Serial.print(connectFail);
  Serial.print(" stale=");
  Serial.println(stale);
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
    lastLinkMs = millis();
    while (ringTail != ringHead) {
      const Record &r = ring[ringTail % RING_SIZE];
      if (millis() - r.stellaMs > STALE_MS) {
        stale++;
        ringTail = ringTail + 1;
        continue;
      }
      if (sendRecord(rx, r))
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
    uwbWatchdog();
    delay(5);
  }
  lastLinkMs = millis();
  Serial.println("[BLE] disconnected");
}

void setup() {
  Serial.begin(115200);
  uint32_t t = millis();
  while (!Serial && (millis() - t < 3000))
    delay(10);
  delay(1000);
  Serial.println("=== anchor C (Stella): UWB S_C + BLE -> anchor B ===");
  startUwb();
}

void loop() {
  uwbWatchdog();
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
  // B 가 재부팅한 뒤 C 가 B 를 다시 찾지 못하고 몇 분씩 끊겨 있었다(11/10 두 번, connects 그대로·connect_fail 0).
  // B 와 끊긴 지 BLE_LOST_REBOOT_MS 가 지나면 C 를 다시 시작한다. C 는 다른 역할이 없고 UWB 세션도 새로 붙는다
  if (millis() - lastLinkMs > BLE_LOST_REBOOT_MS) {
    Serial.println("[BLE] no link to B -> reboot");
    delay(50);
    NVIC_SystemReset();
  }
}
