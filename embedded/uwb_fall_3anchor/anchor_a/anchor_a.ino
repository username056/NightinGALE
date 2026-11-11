// 앵커 3개 구성의 앵커 A(C33): 낙상 게이트웨이(B 방식, 1:1 UWB 세션)에서 UWB 세션만 앵커 A 로 바꿨다.
//   UWB(1:N, 11/10): 태그(../tag)의 1:N 세션 0x000E0001 에 응답자로 참여(MAC 0x00A1, preamble 10, 태그 0x0021)
//        100ms(10Hz), 슬롯 10개. 태그·앵커 B·C 와 같아야 한다(UWB_INTERVAL_MS, UWB_SLOTS)
//   A 거리는 전처럼 FD-01 의 uwb 필드로 간다(서버에는 anchor=GATEWAY_ID 로 찍힌다. ng-relay 는 A 로 바꿔 보인다)
//   BLE·HTTPS·링버퍼는 그대로. USE_UWB 기본 1
//   mmWave(11/11, USE_MMWAVE 기본 1): C4001(DFRobot SEN0609, 24GHz)을 Serial1(D13 RX ← 센서 TX, D14 TX → 센서 RX, 5V·GND, 9600)로 읽어
//        사람(움직임) 있음/없음이 바뀌면 POST /api/internal/mmwave 로 보낸다(바뀌지 않아도 3초마다). 서버는 가속도 낙상 뒤 있음 → 없음이
//        와야 경보를 만든다. 센서 모드·임계값은 센서에 저장된 값을 쓴다(거리·속도 모드, setThrFactor 85, setRange 0.6 4)
//
// Portenta C33 + UWB Shield 낙상 게이트웨이(B 방식): Stella 가속도를 BLE 로 받아 Wi-Fi HTTPS 로 서버(FD-01)에 직접 보낸다.
// 노트북 ng-relay 가 하던 일(시각 계산, 묶음 전송, ackSeq 까지 지우기, 실패 시 다시 보내기)을 보드가 한다.
//
// 단계(계획): USE_UWB 0 = 1단계(BLE + Wi-Fi 만, 진단용), USE_UWB 1 = 2단계(BLE + UWB + Wi-Fi, 목표 구성)
// 필요: 공존 패치 코어(renesas_portenta 1.6.0 + S15P31C101 embedded/uwb_wifi_coex 0001~0004),
//       PortentaUWBWiFiCoex, Arduino_SE05X 0.0.2, ArduinoBLE, PortentaUWBShield
// 짝: ../tag (BLE UUID 끝 000002, UWB 는 위 앵커 A 세션)
//
// 태스크(FreeRTOS)
//   loop()       우선순위 4  BLE.poll() → 패킷 해석 → 링버퍼에 넣기, 시리얼 출력. 매 바퀴 delay() 로 쉰다(공존 규칙)
//   https 태스크 우선순위 1  0.5초마다 링버퍼 → FD-01 POST → ackSeq 까지 지움. 실패하면 남겨 두고 다시 보낸다
//   UWB 콜백                 거리를 큐에 넣기만 한다(네트워크 호출 없음)
// 링버퍼는 loop() 하나만 쓰고 https 태스크 하나만 지우는 단일 생산자·단일 소비자라 잠금 없이 head/tail 로만 나눈다.
//
// 시리얼 출력은 c33_anchor_fall 과 같다(ng-collect·ng-monitor 로 그대로 기록할 수 있다)
//   U,rx_ms,status,distance / A,seq,t_us,rx_ms,ax_g,ay_g,az_g / T,rx_ms,vdd_mv,reset,boot_id / # ...
//   # net ...  전송 상태(5초마다)
//   # mmw ...  mmWave 상태(5초마다), M,rx_ms,0|1  mmWave 있음/없음이 바뀐 순간
//   [coex] ... 공존 계층 통계(5초마다). timeout·err 0, heap_min 이 줄지 않으면 정상
#include <WiFiC3.h>
#include <WiFiSSLClient.h>
#include <ArduinoBLE.h>
#include <PortentaUWBShield.h>
#include <PortentaUWBWiFiCoex.h>
#include "arduino_secrets.h"
#include "isrg_roots.h"

#ifndef USE_UWB
#define USE_UWB 1
#endif
#ifndef USE_MMWAVE
#define USE_MMWAVE 1
#endif

// ───── UWB 앵커 A (계획서 4.2) ─────
#define MY_MAC_LO 0xA1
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
#define UWB_RECOVER_MS 10000
#define UWB_LOST_REBOOT_MS 600000UL

// ───── BLE 짝 2 UUID (../tag 과 같게) ─────
#define SVC_UUID   "4e470001-0b5e-4c8a-9d3e-2a6f1c000002"
#define ACCEL_UUID "4e470002-0b5e-4c8a-9d3e-2a6f1c000002"

// ───── 서버 ─────
#define HOST "server.example.com"
#define PATH "/api/internal/sensor-batches"
// 태그 BLE(가속도)가 끊기면 A 거리를 실어 보낼 FD-01 요청이 없어 위치까지 끊겼다(11/10 복도, 25초). 그동안은 A 거리만 이 경로로 보낸다
#define RANGES_PATH "/api/internal/uwb-ranges"
// 가속도를 이만큼 못 받으면 A 거리를 따로 보낸다
#define RANGES_ONLY_AFTER_MS 1000
#define GATEWAY_ID "c33-02"
#define TAG_ID "patient-tag-01"
#define PLACEMENT "chest_left"
#define MMWAVE_PATH "/api/internal/mmwave"
#define MMWAVE_ID "a-c4001"

const uint32_t POST_INTERVAL_MS = 500;
const uint32_t RETRY_DELAY_MS = 1000;
const uint32_t RESPONSE_TIMEOUT_MS = 5000;
const int HANDSHAKE_TIMEOUT_S = 15;
const uint16_t MAX_PER_POST = 100;    // 밀렸을 때 한 번에 보내는 최대 샘플 수(서버 한도 500). 본문 약 6.5KB
const uint32_t RING_N = 3000;         // 50Hz 60초 분량(약 60KB). 서버 재배포로 backend 가 약 22초 멈춘 적이 있어 여유를 둔다

#ifndef HTTPS_TASK_STACK_WORDS
#define HTTPS_TASK_STACK_WORDS 2048   // 8KB, FreeRTOS 힙에서 나간다
#endif

const uint8_t HDR = 17;
const uint32_t TAG_MS = 1000;
const uint32_t STAT_MS = 5000;
const uint32_t RESCAN_MS = 10000;

// ───── 링버퍼 (loop 가 넣고 https 태스크가 지운다) ─────
struct Samp {
  uint32_t boot;
  uint32_t seq;
  uint32_t tMs;          // Stella 부팅 기준 ms
  int16_t mx, my, mz;    // mg
};
static Samp ring[RING_N];
static volatile uint32_t rHead = 0, rTail = 0;  // 계속 늘어나는 번호. 칸은 % RING_N
static volatile uint32_t g_ringDrop = 0;

static void ringPush(const Samp &s) {
  if (rHead - rTail >= RING_N) {       // 가득 차면 새 샘플을 버린다(소비자 쪽 번호를 건드리지 않기 위해)
    g_ringDrop = g_ringDrop + 1;
    return;
  }
  ring[rHead % RING_N] = s;
  __DMB();
  rHead = rHead + 1;
}

// ───── 전송 상태 (https 태스크가 쓰고 loop 가 읽는다) ─────
static WiFiSSLClient client;
static char body[MAX_PER_POST * 80 + 1536];  // 샘플 + 측거 최대 20개(약 900B)
static char response[512];
static volatile uint32_t g_postOk = 0, g_postFail = 0, g_tlsConnects = 0, g_tlsFail = 0;
static volatile uint32_t g_sent = 0, g_lastMs = 0, g_maxMs = 0, g_rejected = 0;
static volatile int g_lastStatus = 0;
static volatile uint32_t g_ackSeq = 0;
static const char *volatile g_step = "idle";
static char g_lastErr[96] = "";
static char g_lastResult[24] = "";

// ───── BLE / 가속도 (loop 만 쓴다) ─────
BLEDevice tag;
BLECharacteristic accel;
bool linked = false;
uint32_t expectSeq = 0;
bool haveSeq = false;
uint32_t rxSamples = 0, lostSamples = 0, badPkts = 0;
uint32_t statAt = 0, tagAt = 0, scanAt = 0;
uint16_t tagVdd = 0;
uint32_t tagBoot = 0;
// Stella 시각(t_us, 32비트 µs 라 약 71.6분마다 한 바퀴)을 부팅마다 이어 붙인다(ng-relay stella_ms 와 같다)
uint32_t unwrapLast = 0;
uint64_t unwrapAdd = 0;
bool unwrapHave = false;

// ───── UWB ─────
#if USE_UWB
struct Range { uint32_t ms; uint8_t status; uint16_t dist; };
const uint8_t RQ = 16;
volatile Range rq[RQ];
volatile uint8_t rqHead = 0, rqTail = 0;
uint32_t rangeOk = 0, rangeFail = 0;


// ───── UWB 세션 다시 열기(응답자) ─────
static UWBSession *g_sess = nullptr;
static volatile uint32_t g_lastOkMs = 0;
// C33(SR150)은 stop·deInit·init·start 로 세션을 다시 열어도 태그 세션에 다시 붙지 못했고(0x25 계속), 새로 부팅하면 바로 붙었다(11/10).
// 다만 측거가 몇 초 없다고 바로 재부팅하면 안 된다: 넘어져 복도로 나가 몸·벽에 가린 동안 A·B 가 재부팅해 A(낙상 BLE)가 45초,
// B·C 가 13~17초 끊겼다(11/10 13:14, 태그는 재부팅하지 않았고 계속 측거 중). 그래서 "태그가 살아 있는데 이 앵커만 못 받는" 증거가
// 있을 때만 재부팅하고, 그 밖에는 UWB_LOST_REBOOT_MS(10분) 동안 아무 측거가 없을 때만 다시 시작한다
// 앵커 A: 태그와 BLE 가 끊겼다 다시 붙은 뒤(태그 재부팅 → 태그가 1:N 세션을 새로 시작) UWB_RECOVER_MS 동안 측거가 없으면 재부팅.
// 가려서 측거만 없는 동안에는 기다린다(낙상 BLE 를 끊지 않는다)
#define UWB_REBOOT_MIN_UP_MS 60000
static uint32_t g_relinkAt = 0;  // 태그 BLE 다시 연결 시각(0 = 없음). 첫 연결은 세지 않는다
static bool g_everLinked = false;
static void uwbReboot(const char *why, uint32_t now) {
  Serial.print("# uwb no range for ");
  Serial.print(now - g_lastOkMs);
  Serial.print(" ms (");
  Serial.print(why);
  Serial.println(") -> reboot");
  Serial.flush();
  delay(50);
  NVIC_SystemReset();
}
static void uwbWatchdog() {
  uint32_t now = millis();
  if (!g_sess || now < UWB_REBOOT_MIN_UP_MS) return;
  if (g_relinkAt && (int32_t)(g_lastOkMs - g_relinkAt) > 0) g_relinkAt = 0;  // 다시 붙은 뒤 측거 성공: 세션 정상
  if (g_relinkAt && linked && now - g_relinkAt > UWB_RECOVER_MS && now - g_lastOkMs > UWB_RECOVER_MS) uwbReboot("tag relinked", now);
  if (now - g_lastOkMs > UWB_LOST_REBOOT_MS) uwbReboot("long", now);
}
// C33 라이브러리에는 멀티캐스트 응답자가 없어 직접 만든다(Stella 의 MulticastResponder 와 같은 값, 11/10 시험 100%)
class O2mResponder : public UWBSession {
 public:
  O2mResponder(uint32_t id, UWBMacAddress src, UWBMacAddress dst) {
    sessionID(id);
    sessionType(uwb::SessionType::RANGING);
    rangingParams.deviceRole(uwb::DeviceRole::RESPONDER);
    rangingParams.deviceType(uwb::DeviceType::CONTROLEE);
    rangingParams.multiNodeMode(uwb::MultiNodeMode::MULTICAST);
    rangingParams.rangingRoundUsage(uwb::RangingMethod::DS_TWR);
    rangingParams.scheduledMode(uwb::ScheduledMode::TIME_SCHEDULED);
    rangingParams.macAddrMode((uint8_t)uwb::MacAddressMode::SHORT);
    rangingParams.deviceMacAddr(src);
    appParams.destinationMacAddr(dst);
    appParams.frameConfig(uwb::RfFrameConfig::SP3);
    appParams.stsConfig(uwb::StsConfig::StaticSts);
    appParams.stsSegments(1);
    appParams.sfdId(2);
  }
};

void rangingHandler(UWBRangingData &data) {
  if (data.measureType() != (uint8_t)uwb::MeasurementType::TWO_WAY) return;
  RangingMeasures twr = data.twoWayRangingMeasure();
  for (int i = 0; i < data.available(); i++) {
    if (twr[i].status == 0 && twr[i].distance != 0xFFFF) g_lastOkMs = millis();
    uint8_t next = (rqHead + 1) % RQ;
    if (next == rqTail) return;
    rq[rqHead].ms = millis();
    rq[rqHead].status = twr[i].status;
    rq[rqHead].dist = twr[i].distance;
    rqHead = next;
  }
}

// 서버로 함께 보낼 측거(FD-01 의 선택 필드 uwb). loop 가 넣고 https 태스크가 보낸 뒤 지운다. 차면 새 값을 버린다(확인용이라 손실 허용)
const uint32_t UR_N = 64;
struct UpRange { uint32_t ms; uint8_t status; uint16_t dist; };
static UpRange ur[UR_N];
static volatile uint32_t urHead = 0, urTail = 0;
static volatile uint32_t g_rangesOnly = 0;  // 가속도 없이 A 거리만 보낸 요청 수

// 인자를 구조체로 받지 않는다(Arduino 빌드가 함수 원형을 파일 맨 위에 만들어 Range 정의보다 앞에 온다)
static void urPush(uint32_t ms, uint8_t status, uint16_t dist) {
  if (urHead - urTail >= UR_N) return;
  ur[urHead % UR_N] = {ms, status, dist};
  __DMB();
  urHead = urHead + 1;
}

void printRanges() {
  while (rqTail != rqHead) {
    Range r = {rq[rqTail].ms, rq[rqTail].status, rq[rqTail].dist};
    rqTail = (rqTail + 1) % RQ;
    if (r.status == 0 && r.dist != 0xFFFF) rangeOk++;
    else rangeFail++;
    urPush(r.ms, r.status, r.dist);
    Serial.print("U,");
    Serial.print(r.ms);
    Serial.print(',');
    Serial.print(r.status);
    Serial.print(',');
    Serial.println(r.dist);
  }
}

void startUwb() {
  uint8_t me[] = {MY_MAC_LO, 0x00};
  uint8_t tagMac[] = {0x21, 0x00};
  UWBMacAddress src(UWBMacAddress::Size::SHORT, me);
  UWBMacAddress tagAddr(UWBMacAddress::Size::SHORT, tagMac);
  UWB.registerRangingCallback(rangingHandler);
  UWB.begin(Serial, uwb::LogLevel::UWB_ERROR_LEVEL);
  uint32_t t0 = millis();
  while (UWB.state() != 0) {
    if (millis() - t0 > 10000) {
      Serial.println("# uwb not ready");
      break;
    }
    delay(50);
  }
  static O2mResponder session(O2M_SESSION, src, tagAddr);
  session.appParams.channel(9);  // 국내 허용 대역(7.2~10.2GHz) 안. 기본값도 9 지만 명시한다
  session.appParams.preambleCodeIndex(O2M_PREAMBLE);
  session.appParams.rangingDuration(UWB_INTERVAL_MS);
  session.appParams.slotPerRR(UWB_SLOTS);
  UWBSessionManager.addSession(session);
  uwb::Status result = session.init();
  Serial.print("# uwb anchor=A o2m session=0x");
  Serial.print(O2M_SESSION, HEX);
  Serial.print(" init=0x");
  Serial.print((int)result, HEX);
  delay(500);
  if (result == uwb::Status::SUCCESS) result = session.start();
  Serial.print(" start=0x");
  Serial.println((int)result, HEX);
  g_sess = &session;
  g_lastOkMs = millis();
}
#endif

// ───── mmWave C4001 (loop 가 읽고 https 태스크가 보낸다) ─────
#if USE_MMWAVE
// 대상 없음(0)이 이만큼 이어져야 "없음" 으로 바꾼다(0.1초짜리 0 은 잡음). 바뀐 시각은 0 이 시작된 때
#ifndef MMW_ABSENT_MS
#define MMW_ABSENT_MS 1000
#endif
const uint32_t MMW_REPORT_MS = 3000;   // 바뀜이 없어도 이 간격으로 지금 상태를 보낸다(서버가 처음 상태를 알게)
const uint32_t MMW_SILENT_MS = 3000;   // 센서 줄이 이만큼 없으면 상태를 모름으로 되돌린다(선 빠짐 등)
struct MmwChange { uint32_t ms; uint8_t present; };
const uint32_t MC_N = 16;
static MmwChange mc[MC_N];
static volatile uint32_t mcHead = 0, mcTail = 0;
static volatile int8_t g_mmState = -1;          // -1 모름, 0 없음, 1 있음 (loop 가 쓰고 https 태스크가 읽는다)
static volatile uint32_t g_mmPostOk = 0, g_mmPostFail = 0;
static uint32_t g_mmLastTry = 0;  // https 태스크만 쓴다
static bool g_mmLastOk = true;
static uint32_t mmLines = 0, mmBad = 0, mmChanges = 0, mmLastLineAt = 0, mmZeroSince = 0;
static char mmLine[96];
static uint8_t mmLen = 0;

static void mmPush(uint32_t ms, uint8_t present) {
  if (mcHead - mcTail >= MC_N) return;  // 차면 버린다(3초마다 지금 상태를 다시 보내므로 상태는 맞춰진다)
  mc[mcHead % MC_N] = {ms, present};
  __DMB();
  mcHead = mcHead + 1;
  mmChanges++;
  Serial.print("M,");
  Serial.print(ms);
  Serial.print(',');
  Serial.println(present);
}

// 센서 줄 하나: $DFDMD,대상수,... (거리·속도 모드) 또는 $DFHPD,0|1,... (존재 모드). 대상이 있으면 1
static void mmTarget(bool target, uint32_t now) {
  if (target) {
    mmZeroSince = 0;
    if (g_mmState != 1) {
      if (g_mmState == 0) mmPush(now, 1);  // 모름 → 있음은 바뀜이 아니다(서버는 지금 상태로 안다)
      g_mmState = 1;
    }
    return;
  }
  if (!mmZeroSince) mmZeroSince = now;
  if (g_mmState != 0 && now - mmZeroSince >= MMW_ABSENT_MS) {
    if (g_mmState == 1) mmPush(mmZeroSince, 0);
    g_mmState = 0;
  }
}

static void readMmwave() {
  uint32_t now = millis();
  while (Serial1.available()) {
    char c = Serial1.read();
    if (c != '\n') {
      if (c != '\r' && mmLen + 1 < sizeof(mmLine)) mmLine[mmLen++] = c;
      continue;
    }
    mmLine[mmLen] = 0;
    mmLen = 0;
    int n = -1;
    if (sscanf(mmLine, "$DFDMD,%d", &n) == 1 || sscanf(mmLine, "$DFHPD,%d", &n) == 1) {
      mmLines++;
      mmLastLineAt = now;
      mmTarget(n > 0, now);
    } else if (mmLine[0] == '$') {
      mmBad++;
    }
  }
  if (g_mmState != -1 && mmLastLineAt && now - mmLastLineAt > MMW_SILENT_MS) {
    Serial.println("# mmw silent -> unknown");
    g_mmState = -1;
    mmZeroSince = 0;
  }
}
#endif

// ───── BLE 패킷 ─────
uint32_t get32(const uint8_t *p) {
  return p[0] | (p[1] << 8) | (p[2] << 16) | ((uint32_t)p[3] << 24);
}

int16_t get16(const uint8_t *p) {
  return (int16_t)(p[0] | (p[1] << 8));
}

uint32_t stellaMs(uint32_t tUs) {
  if (unwrapHave && tUs < unwrapLast && unwrapLast - tUs > 0x80000000UL) unwrapAdd += 0x100000000ULL;
  unwrapLast = tUs;
  unwrapHave = true;
  return (uint32_t)((tUs + unwrapAdd) / 1000);
}

// 진단: loop() 바퀴 사이 최대 간격과 BLE 알림 사이 최대 간격(5초마다 출력 후 0). 둘 다 길면 MCU 가 멈춘 것, 알림만 길면 무선 쪽
uint32_t loopGapMax = 0, pktGapMax = 0, lastLoopAt = 0, lastPktAt = 0;

void handlePacket(const uint8_t *d, int len) {
  uint32_t rx = millis();
  if (lastPktAt && rx - lastPktAt > pktGapMax) pktGapMax = rx - lastPktAt;
  lastPktAt = rx;
  if (len < HDR || len != HDR + d[8] * 6) {
    badPkts++;
    Serial.print("# bad packet len=");
    Serial.println(len);
    return;
  }
  uint32_t seq = get32(d);
  uint32_t t = get32(d + 4);
  uint8_t n = d[8];
  float mgPerLsb = d[9] / 2.0f;  // 12-bit: ±2g→1, ±4g→2, ±8g→4 mg/LSB
  tagVdd = d[10] | (d[11] << 8);
  uint32_t boot = get32(d + 13);

  if (boot != tagBoot) {
    if (haveSeq) {
      Serial.print("# tag reboot boot_id ");
      Serial.print(tagBoot, HEX);
      Serial.print(" -> ");
      Serial.println(boot, HEX);
    }
    haveSeq = false;
    unwrapHave = false;
    unwrapAdd = 0;
  }
  tagBoot = boot;

  if (!haveSeq || rx - tagAt >= TAG_MS) {
    tagAt = rx;
    char id[9];
    snprintf(id, sizeof(id), "%08lX", (unsigned long)boot);
    Serial.print("T,");
    Serial.print(rx);
    Serial.print(',');
    Serial.print(tagVdd);
    Serial.print(',');
    Serial.print(d[12]);
    Serial.print(',');
    Serial.println(id);
  }

  if (haveSeq && seq != expectSeq) {
    if (seq < expectSeq) {
      Serial.print("# tag reboot? seq ");
      Serial.print(expectSeq);
      Serial.print(" -> ");
      Serial.println(seq);
    } else {
      lostSamples += seq - expectSeq;
      Serial.print("# gap ");
      Serial.print(seq - expectSeq);
      Serial.print(" samples before seq ");
      Serial.println(seq);
    }
  }
  expectSeq = seq + n;
  haveSeq = true;
  rxSamples += n;

  uint32_t ms0 = stellaMs(t);
  for (uint8_t i = 0; i < n; i++) {
    const uint8_t *p = d + HDR + i * 6;
    Samp s;
    s.boot = boot;
    s.seq = seq + i;
    s.tMs = ms0 + i * 20;
    float g[3];
    for (int k = 0; k < 3; k++) g[k] = get16(p + 2 * k) * mgPerLsb / 1000.0f;
    s.mx = (int16_t)lroundf(g[0] * 1000);
    s.my = (int16_t)lroundf(g[1] * 1000);
    s.mz = (int16_t)lroundf(g[2] * 1000);
    ringPush(s);

    Serial.print("A,");
    Serial.print(seq + i);
    Serial.print(',');
    Serial.print(t);
    Serial.print(',');
    Serial.print(rx);
    for (int k = 0; k < 3; k++) {
      Serial.print(',');
      Serial.print(g[k], 3);
    }
    Serial.println();
  }
}

void tryLink(BLEDevice found) {
  Serial.print("# found ");
  Serial.print(found.address());
  Serial.print(" rssi=");
  Serial.println(found.rssi());
  BLE.stopScan();
  // 연결 단계는 몇 초 걸릴 수 있다(그동안 이 태스크는 쉬지 않는다). 처음 연결과 재연결 때만 일어난다
  if (found.connect() && found.discoverAttributes()) {
    BLECharacteristic c = found.characteristic(ACCEL_UUID);
    if (c && c.canSubscribe() && c.subscribe()) {
      tag = found;
      accel = c;
      linked = true;
#if USE_UWB
      if (g_everLinked) g_relinkAt = millis();
      g_everLinked = true;
#endif
      haveSeq = false;
      Serial.println("# ble subscribed");
      return;
    }
  }
  Serial.println("# ble link failed");
  found.disconnect();
  BLE.scanForUuid(SVC_UUID);
}

// ───── HTTPS (팀 c33_https_coex_test 의 연결·응답 읽기 코드를 가져왔다) ─────
static bool ensureConnected() {
  if (client.connected()) return true;
  g_step = "tls_connect";
  if (!client.connect(HOST, 443)) {
    client.lastError(g_lastErr, sizeof(g_lastErr));
    g_tlsFail = g_tlsFail + 1;
    client.stop();
    return false;
  }
  g_tlsConnects = g_tlsConnects + 1;
  return true;
}

static bool readLine(char *buf, size_t cap, uint32_t deadline) {
  size_t n = 0;
  while ((int32_t)(deadline - millis()) > 0) {
    int c = client.read();
    if (c < 0) {
      if (!client.connected()) return false;
      vTaskDelay(1);
      continue;
    }
    if (c == '\n') {
      if (n > 0 && buf[n - 1] == '\r') n--;
      buf[n] = 0;
      return true;
    }
    if (n + 1 < cap) buf[n++] = (char)c;
  }
  return false;
}

static bool readBody(long len, size_t &stored, uint32_t deadline) {
  for (long i = 0; i < len;) {
    if ((int32_t)(deadline - millis()) <= 0) return false;
    int c = client.read();
    if (c < 0) {
      if (!client.connected()) return false;
      vTaskDelay(1);
      continue;
    }
    if (stored + 1 < sizeof(response)) response[stored++] = (char)c;
    i++;
  }
  return true;
}

static int readResponse(bool &keepAlive) {
  uint32_t deadline = millis() + RESPONSE_TIMEOUT_MS;
  char line[160];
  size_t stored = 0;
  response[0] = 0;
  keepAlive = true;
  if (!readLine(line, sizeof(line), deadline)) return -1;
  int status = -1;
  sscanf(line, "HTTP/%*s %d", &status);
  long contentLength = -1;
  bool chunked = false;
  while (readLine(line, sizeof(line), deadline)) {
    if (line[0] == 0) break;
    if (strncasecmp(line, "Content-Length:", 15) == 0) contentLength = atol(line + 15);
    else if (strncasecmp(line, "Transfer-Encoding:", 18) == 0 && strstr(line, "chunked")) chunked = true;
    else if (strncasecmp(line, "Connection:", 11) == 0 && strstr(line, "close")) keepAlive = false;
  }
  bool complete = true;
  if (chunked) {
    while (true) {
      if (!readLine(line, sizeof(line), deadline)) {
        complete = false;
        break;
      }
      long size = strtol(line, NULL, 16);
      if (size <= 0) {
        readLine(line, sizeof(line), deadline);
        break;
      }
      if (!readBody(size, stored, deadline) || !readLine(line, sizeof(line), deadline)) {
        complete = false;
        break;
      }
    }
  } else if (contentLength >= 0) {
    complete = readBody(contentLength, stored, deadline);
  } else {
    complete = false;
  }
  response[stored] = 0;
  if (!complete) keepAlive = false;
  return status;
}

// 링버퍼 앞에서 같은 부팅 샘플을 최대 MAX_PER_POST 개 묶는다. 묶은 개수를 돌려준다
#if USE_UWB
const uint8_t UR_MAX = 20;
static uint32_t s_urEnd = 0;
#endif

static uint16_t buildBody(uint32_t &boot, size_t &len) {
  uint32_t head = rHead;
  __DMB();
  uint32_t i = rTail;
  if (i == head) return 0;
  boot = ring[i % RING_N].boot;
  int n = snprintf(body, sizeof(body),
                   "{\"gatewayId\":\"" GATEWAY_ID "\",\"clockSynced\":false,\"accel\":[{\"tagId\":\"" TAG_ID
                   "\",\"bootId\":\"%08lX\",\"placement\":\"" PLACEMENT "\",\"rangeG\":8,\"samples\":[",
                   (unsigned long)boot);
  uint16_t cnt = 0;
  for (; i != head && cnt < MAX_PER_POST; i++) {
    const Samp &s = ring[i % RING_N];
    if (s.boot != boot) break;
    // printf 의 %f 를 쓰지 않는다(코어 newlib-nano 는 기본으로 실수 출력을 빼 둔다). mg 정수를 g 소수 셋째 자리로 쓴다
    n += snprintf(body + n, sizeof(body) - n, "%s{\"seq\":%lu,\"tMs\":%lu,\"ax\":%s%d.%03d,\"ay\":%s%d.%03d,\"az\":%s%d.%03d}",
                  cnt ? "," : "", (unsigned long)s.seq, (unsigned long)s.tMs,
                  s.mx < 0 ? "-" : "", abs(s.mx) / 1000, abs(s.mx) % 1000,
                  s.my < 0 ? "-" : "", abs(s.my) / 1000, abs(s.my) % 1000,
                  s.mz < 0 ? "-" : "", abs(s.mz) / 1000, abs(s.mz) % 1000);
    cnt++;
  }
#if USE_UWB
  // 이번 요청에 실을 측거(최대 UR_MAX 개). 200 을 받으면 urTail 을 s_urEnd 로 옮긴다
  n += snprintf(body + n, sizeof(body) - n, "],\"uwb\":[");
  uint32_t uh = urHead;
  __DMB();
  uint32_t u = urTail;
  for (uint8_t k = 0; u != uh && k < UR_MAX; u++, k++) {
    const UpRange &r = ur[u % UR_N];
    n += snprintf(body + n, sizeof(body) - n, "%s{\"ms\":%lu,\"status\":%u,\"distanceCm\":%u}", k ? "," : "",
                  (unsigned long)r.ms, (unsigned)r.status, (unsigned)r.dist);
  }
  s_urEnd = u;
  n += snprintf(body + n, sizeof(body) - n, "]}]}");
#else
  n += snprintf(body + n, sizeof(body) - n, "]}]}");
#endif
  len = n;
  return cnt;
}

// 응답 results[0] 의 ackSeq·status 를 꺼낸다(본문이 작아 문자열 검색으로 충분하다)
static bool parseResult(uint32_t &ack, bool &haveAck, char *st, size_t cap) {
  st[0] = 0;
  haveAck = false;
  const char *a = strstr(response, "\"ackSeq\":");
  if (a) {
    a += 9;
    if (*a >= '0' && *a <= '9') {
      ack = strtoul(a, NULL, 10);
      haveAck = true;
    }
  }
  const char *s = strstr(response, "\"status\":\"");
  if (!s) return false;
  s += 10;
  size_t k = 0;
  while (*s && *s != '"' && k + 1 < cap) st[k++] = *s++;
  st[k] = 0;
  return true;
}

// 한 번 보낸다. 다음 묶음을 바로 이어 보내도 되면 true
static bool postOnce() {
  uint32_t boot = 0;
  size_t len = 0;
  uint16_t cnt = buildBody(boot, len);
  if (cnt == 0) return false;
  uint32_t t0 = millis();
  if (!ensureConnected()) {
    g_postFail = g_postFail + 1;
    g_lastStatus = -1;
    return false;
  }
  char header[256];
  int headerLen = snprintf(header, sizeof(header),
                           "POST " PATH " HTTP/1.1\r\nHost: " HOST "\r\nContent-Type: application/json\r\n"
                           "X-Service-Key: %s\r\nConnection: keep-alive\r\nContent-Length: %u\r\n\r\n",
                           SECRET_GATEWAY_KEY, (unsigned int)len);
  g_step = "write";
  bool written = client.write((const uint8_t *)header, headerLen) == (size_t)headerLen &&
                 client.write((const uint8_t *)body, len) == len;
  int status = -1;
  bool keepAlive = false;
  if (written) {
    g_step = "read";
    status = readResponse(keepAlive);
  }
  uint32_t dt = millis() - t0;
  g_lastMs = dt;
  if (dt > g_maxMs) g_maxMs = dt;
  g_lastStatus = status;
  if (status <= 0 || !keepAlive) client.stop();
  if (status != 200) {
    g_postFail = g_postFail + 1;
    return false;
  }
  g_postOk = g_postOk + 1;
#if USE_UWB
  urTail = s_urEnd;  // 실어 보낸 측거는 받았으니 지운다
#endif

  uint32_t ack = 0;
  bool haveAck = false;
  char st[24];
  parseResult(ack, haveAck, st, sizeof(st));
  strncpy(g_lastResult, st, sizeof(g_lastResult) - 1);
  bool keep = strcmp(st, "STORED") == 0 || strcmp(st, "TRUNCATED") == 0;
  if (haveAck) g_ackSeq = ack;

  // ackSeq 까지 지운다. STORED/TRUNCATED 가 아니면(UNKNOWN_DEVICE·INVALID) 다시 보내도 같으므로 그 부팅 샘플을 모두 버린다
  uint32_t head = rHead;
  __DMB();
  uint32_t t = rTail, removed = 0;
  while (t != head) {
    const Samp &s = ring[t % RING_N];
    if (s.boot != boot) break;
    if (keep && !(haveAck && s.seq <= ack)) break;
    t++;
    removed++;
  }
  __DMB();
  rTail = t;
  g_sent = g_sent + removed;
  if (!keep) g_rejected = g_rejected + removed;
  return keep && (strcmp(st, "TRUNCATED") == 0 || cnt >= MAX_PER_POST);
}

#if USE_UWB
// 가속도 없이 A 거리만 보낸다(POST /api/internal/uwb-ranges, 앵커 B 와 같은 형식). anchorId 는 FD-01 로 갈 때와 같은 게이트웨이 ID 라
// 서버·위치 서버·웹에서 같은 앵커(A)로 묶인다
static void postRangesOnce() {
  uint32_t uh = urHead;
  __DMB();
  uint32_t u = urTail;
  if (u == uh) return;
  int n = snprintf(body, sizeof(body), "{\"gatewayId\":\"" GATEWAY_ID "\",\"ranges\":[");
  for (uint8_t k = 0; u != uh && k < UR_MAX; u++, k++) {
    const UpRange &r = ur[u % UR_N];
    n += snprintf(body + n, sizeof(body) - n,
                  "%s{\"anchorId\":\"" GATEWAY_ID "\",\"tagId\":\"" TAG_ID "\",\"ms\":%lu,\"status\":%u,\"distanceCm\":%u}",
                  k ? "," : "", (unsigned long)r.ms, (unsigned)r.status, (unsigned)r.dist);
  }
  n += snprintf(body + n, sizeof(body) - n, "]}");
  if (!ensureConnected()) {
    g_postFail = g_postFail + 1;
    g_lastStatus = -1;
    return;
  }
  char header[256];
  int headerLen = snprintf(header, sizeof(header),
                           "POST " RANGES_PATH " HTTP/1.1\r\nHost: " HOST "\r\nContent-Type: application/json\r\n"
                           "X-Service-Key: %s\r\nConnection: keep-alive\r\nContent-Length: %u\r\n\r\n",
                           SECRET_GATEWAY_KEY, (unsigned int)n);
  g_step = "write-ranges";
  bool written = client.write((const uint8_t *)header, headerLen) == (size_t)headerLen &&
                 client.write((const uint8_t *)body, n) == (size_t)n;
  int status = -1;
  bool keepAlive = false;
  if (written) {
    g_step = "read-ranges";
    status = readResponse(keepAlive);
  }
  g_lastStatus = status;
  if (status <= 0 || !keepAlive) client.stop();
  if (status != 200) {
    g_postFail = g_postFail + 1;
    return;
  }
  g_postOk = g_postOk + 1;
  g_rangesOnly = g_rangesOnly + 1;
  urTail = u;
}
#endif

#if USE_MMWAVE
// mmWave 상태 보고. 바뀜이 쌓였거나 MMW_REPORT_MS 가 지났으면 보낸다. 상태를 모르면(센서 줄 없음) 보내지 않는다
static void postMmwaveOnce() {
  int8_t st = g_mmState;
  uint32_t h = mcHead;
  __DMB();
  uint32_t u = mcTail;
  uint32_t now = millis();
  if (st < 0 && u == h) return;
  // 바뀜이 있으면 바로, 없으면 3초마다. 실패했으면(서버 재배포 등) 바뀜이 있어도 1초 쉬고 다시(가속도 전송을 막지 않게)
  uint32_t gap = u == h ? MMW_REPORT_MS : (g_mmLastOk ? 0 : 1000);
  if (g_mmLastTry && now - g_mmLastTry < gap) return;
  g_mmLastTry = now;
  g_mmLastOk = false;
  // 지금 상태: 모르면 마지막 바뀜의 상태
  bool present = st >= 0 ? st == 1 : mc[(h - 1) % MC_N].present;
  int n = snprintf(body, sizeof(body),
                   "{\"gatewayId\":\"" GATEWAY_ID "\",\"sensorId\":\"" MMWAVE_ID "\",\"present\":%s,\"changes\":[",
                   present ? "true" : "false");
  for (uint8_t k = 0; u != h; u++, k++) {
    const MmwChange &c = mc[u % MC_N];
    n += snprintf(body + n, sizeof(body) - n, "%s{\"ageMs\":%lu,\"present\":%s}", k ? "," : "",
                  (unsigned long)(now - c.ms), c.present ? "true" : "false");
  }
  n += snprintf(body + n, sizeof(body) - n, "]}");
  if (!ensureConnected()) {
    g_mmPostFail = g_mmPostFail + 1;
    return;
  }
  char header[256];
  int headerLen = snprintf(header, sizeof(header),
                           "POST " MMWAVE_PATH " HTTP/1.1\r\nHost: " HOST "\r\nContent-Type: application/json\r\n"
                           "X-Service-Key: %s\r\nConnection: keep-alive\r\nContent-Length: %u\r\n\r\n",
                           SECRET_GATEWAY_KEY, (unsigned int)n);
  g_step = "write-mmwave";
  bool written = client.write((const uint8_t *)header, headerLen) == (size_t)headerLen &&
                 client.write((const uint8_t *)body, n) == (size_t)n;
  int status = -1;
  bool keepAlive = false;
  if (written) {
    g_step = "read-mmwave";
    status = readResponse(keepAlive);
  }
  if (status <= 0 || !keepAlive) client.stop();
  if (status != 200) {
    g_mmPostFail = g_mmPostFail + 1;
    return;
  }
  g_mmPostOk = g_mmPostOk + 1;
  g_mmLastOk = true;
  mcTail = u;
}
#endif

// Wi-Fi 상태·신호는 https 태스크만 묻는다. loop() 가 WiFi.* 를 부르면 TLS 연결 중 lwIP·ESP 버스를 기다리며
// 2.6초 멈춰 그동안의 BLE 알림을 놓쳤다(2026-11-05, TLS 재연결마다 130샘플 누락)
static volatile int g_wifiStatus = 0;
static volatile int g_rssi = 0;

static void httpsTask(void *) {
  for (;;) {
    uint32_t t0 = millis();
    bool ok = true;
    g_wifiStatus = WiFi.status();
    if (g_wifiStatus == WL_CONNECTED) {
      g_rssi = WiFi.RSSI();
#if USE_MMWAVE
      postMmwaveOnce();  // 낙상 확인이 늦지 않게 가속도보다 먼저(작은 요청)
#endif
      while (postOnce()) {}  // 밀린 만큼 이어서 보낸다
#if USE_UWB
      // 가속도가 끊긴 동안(태그 BLE 끊김)에는 A 거리만 따로 보낸다. 가속도가 오면 전처럼 FD-01 에 실린다
      if (rHead == rTail && (!linked || millis() - lastPktAt > RANGES_ONLY_AFTER_MS)) {
        postRangesOnce();  // 한 번만(0.5초에 측거 약 5개, 한 요청에 20개까지). 반복하면 보내는 동안 새 측거가 계속 와 끝나지 않았다
      }
#endif
      ok = g_lastStatus == 200 || rHead == rTail;
    }
    g_step = "idle";
    uint32_t wait = ok ? POST_INTERVAL_MS : RETRY_DELAY_MS;
    uint32_t dt = millis() - t0;
    vTaskDelay(pdMS_TO_TICKS(dt < wait ? wait - dt : 1));
  }
}

// ───── 상태 출력 ─────
void printStats() {
  Serial.print("# stats");
#if USE_UWB
  Serial.print(" uwb_ok=");
  Serial.print(rangeOk);
  Serial.print(" uwb_fail=");
  Serial.print(rangeFail);
#endif
  Serial.print(" acc_rx=");
  Serial.print(rxSamples);
  Serial.print(" acc_lost=");
  Serial.print(lostSamples);
  Serial.print(" bad=");
  Serial.print(badPkts);
  Serial.print(" tag_vdd=");
  Serial.print(tagVdd);
  Serial.print(" ble=");
  Serial.print(linked ? "linked" : "scanning");
  Serial.print(" loop_gap_max=");
  Serial.print(loopGapMax);
  Serial.print(" pkt_gap_max=");
  Serial.println(pktGapMax);
  loopGapMax = 0;
  pktGapMax = 0;

  Serial.print("# net wifi=");
  Serial.print(g_wifiStatus);
  Serial.print(" rssi=");
  Serial.print(g_rssi);
  Serial.print(" post_ok=");
  Serial.print(g_postOk);
#if USE_UWB
  Serial.print(" ranges_only=");
  Serial.print(g_rangesOnly);
#endif
  Serial.print(" post_fail=");
  Serial.print(g_postFail);
  Serial.print(" status=");
  Serial.print(g_lastStatus);
  Serial.print(" result=");
  Serial.print(g_lastResult);
  Serial.print(" sent=");
  Serial.print(g_sent);
  Serial.print(" rejected=");
  Serial.print(g_rejected);
  Serial.print(" ack=");
  Serial.print(g_ackSeq);
  Serial.print(" queued=");
  Serial.print(rHead - rTail);
  Serial.print(" ring_drop=");
  Serial.print(g_ringDrop);
  Serial.print(" last_ms=");
  Serial.print(g_lastMs);
  Serial.print(" max_ms=");
  Serial.print(g_maxMs);
  Serial.print(" tls=");
  Serial.print(g_tlsConnects);
  Serial.print('/');
  Serial.print(g_tlsFail);
  Serial.print(" step=");
  Serial.println(g_step);
  if (g_lastErr[0]) {
    Serial.print("# net last TLS error: ");
    Serial.println(g_lastErr);
  }
#if USE_MMWAVE
  Serial.print("# mmw state=");
  Serial.print(g_mmState);
  Serial.print(" lines=");
  Serial.print(mmLines);
  Serial.print(" bad=");
  Serial.print(mmBad);
  Serial.print(" changes=");
  Serial.print(mmChanges);
  Serial.print(" queued=");
  Serial.print(mcHead - mcTail);
  Serial.print(" post_ok=");
  Serial.print(g_mmPostOk);
  Serial.print(" post_fail=");
  Serial.println(g_mmPostFail);
#endif
  UWBWiFiCoex.printStats(Serial);
}

void setup() {
  Serial.begin(115200);
  uint32_t t = millis();
  while (!Serial && millis() - t < 3000) delay(10);
  Serial.print("# anchor_a USE_UWB=");
  Serial.print(USE_UWB);
  Serial.print(" USE_MMWAVE=");
  Serial.println(USE_MMWAVE);
#if USE_MMWAVE
  Serial1.begin(9600);  // C4001. 모드·설정은 센서에 저장된 값 그대로(보내지 않는다)
#endif
  UWBWiFiCoex.printBootReport(Serial);

  client.setCACert(ISRG_ROOTS);
  client.setHandshakeTimeout(HANDSHAKE_TIMEOUT_S);

  // 1) Wi-Fi (공존 규칙: Wi-Fi → UWBWiFiCoex.begin() → UWB)
  Serial.print("# wifi connecting ");
  Serial.println(SECRET_SSID);
  while (WiFi.begin(SECRET_SSID, SECRET_PASS) != WL_CONNECTED) {
    Serial.println("# wifi retry");
    delay(1000);
  }
  Serial.print("# wifi connected ip=");
  Serial.print(WiFi.localIP());
  Serial.print(" rssi=");
  Serial.println(WiFi.RSSI());

  // 2) 공존 계층
  if (!UWBWiFiCoex.begin()) {
    Serial.println("# coex begin failed (FreeRTOS heap?)");
    while (true) delay(1000);
  }

  // 3) BLE (ESP32-C3 는 Wi-Fi 때 이미 초기화돼 다시 리셋하지 않는다)
  if (BLE.begin()) {
    BLE.scanForUuid(SVC_UUID);
    Serial.println("# ble scanning for NG-TAG");
  } else {
    Serial.println("# BLE.begin failed");
  }

#if USE_UWB
  // 4) UWB
  startUwb();
#endif

  // 5) HTTPS 태스크. UWB 태스크(2·4)·loop()(4)보다 낮은 우선순위
  if (xTaskCreate(httpsTask, "https", HTTPS_TASK_STACK_WORDS, nullptr, 1, nullptr) != pdPASS) {
    Serial.println("# https task create failed (FreeRTOS heap?)");
    while (true) delay(1000);
  }
  // 워치독은 1단계에서는 켜지 않는다. 멈추면 그 자체가 시험 결과다(공존 워치독은 최대 약 2.6초라 BLE 연결 단계보다 짧다)
  statAt = millis();
}

void loop() {
  UWBWiFiCoex.loopTick();
  uint32_t nowMs = millis();
  if (lastLoopAt && nowMs - lastLoopAt > loopGapMax) loopGapMax = nowMs - lastLoopAt;
  lastLoopAt = nowMs;
  BLE.poll();
#if USE_UWB
  printRanges();
  uwbWatchdog();
#endif
#if USE_MMWAVE
  readMmwave();
#endif

  if (linked) {
    if (!tag.connected()) {
      linked = false;
      Serial.println("# ble disconnected");
      BLE.scanForUuid(SVC_UUID);
    } else if (accel.valueUpdated()) {
      handlePacket(accel.value(), accel.valueLength());
    }
  } else {
    BLEDevice found = BLE.available();
    if (found) {
      tryLink(found);
      scanAt = millis();
    } else if (millis() - scanAt >= RESCAN_MS) {
      BLE.stopScan();
      BLE.scanForUuid(SVC_UUID);
      scanAt = millis();
    }
  }

  if (millis() - statAt >= STAT_MS) {
    statAt = millis();
    printStats();
  }
  delay(5);  // loop() 는 UWB 메인 태스크와 같은 우선순위(4)라 반드시 쉰다. 알림은 5Hz 라 5ms 면 충분하다
}
