// 앵커 B(C33 + UWB Shield): 태그와 UWB 로 거리를 재서 Wi-Fi HTTPS 로 서버(POST /api/internal/uwb-ranges)에 보낸다.
// BLE 주변기기(NG-ANCHOR-B)로 앵커 C(Stella, ../anchor_c)의 거리도 받아 함께 올린다.
//
// 세션(계획서 4.2): 세션 0x000B0001, MAC 0x00B1, preamble 10, 태그 0x0021
// 필요: 공존 패치 코어 + PortentaUWBWiFiCoex, Arduino_SE05X 0.0.2, ArduinoBLE, PortentaUWBShield (../anchor_a 과 같음)
// 순서(공존 규칙·팀 c33_relay 와 같음): Wi-Fi → UWBWiFiCoex.begin() → UWB → BLE → HTTPS 태스크
//
// 태스크
//   UWB 콜백 / BLE 쓰기 처리기(loop 의 BLE.poll 안)  거리를 FreeRTOS 큐에 넣기만 한다
//   https 태스크(우선순위 1)  0.5초마다 큐에서 꺼내 POST. 실패하면 꺼낸 묶음을 들고 있다가 다시 보낸다
//   loop()(우선순위 4)        BLE.poll, 상태 출력. Wi-Fi 함수는 부르지 않는다(TLS 중 멈춤, ../anchor_a 에서 확인)
// 저장은 하지 않는다(서버도 저장 안 함). 확인용 거리라 큐가 차면 새 거리를 버린다.
#include <WiFiC3.h>
#include <WiFiSSLClient.h>
#include <ArduinoBLE.h>
#include <PortentaUWBShield.h>
#include <PortentaUWBWiFiCoex.h>
#include "arduino_secrets.h"
#include "isrg_roots.h"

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

#define ANCHOR_ID "B"
#define GATEWAY_ID "c33-anchor-b"
#define MY_MAC_LO 0xB1
#define RELAY_C 1  // 앵커 C 거리를 BLE 로 받아 함께 올린다

#define TAG_ID "patient-tag-01"
#define HOST "server.example.com"
#define PATH "/api/internal/uwb-ranges"

// 앵커 C 수신(../anchor_c 와 같아야 한다)
#define BLE_NAME "NG-ANCHOR-B"
#define RELAY_SERVICE_UUID "7c1a0201-5e3f-4b8e-9a2d-1f6c0b5e9a10"
#define RELAY_RX_UUID "7c1a0202-5e3f-4b8e-9a2d-1f6c0b5e9a10"
#define RECORD_LEN 10

const uint32_t POST_INTERVAL_MS = 500;
const uint32_t RETRY_DELAY_MS = 1000;
const uint32_t RESPONSE_TIMEOUT_MS = 5000;
const int HANDSHAKE_TIMEOUT_S = 15;
const uint32_t STAT_MS = 5000;
const uint16_t MAX_PER_POST = 60;   // 0.5초면 B+C 합쳐 약 5개. 밀렸을 때만 많아진다
const uint16_t QUEUE_DEPTH = 64;    // FreeRTOS 힙에서 약 0.8KB
#ifndef HTTPS_TASK_STACK_WORDS
#define HTTPS_TASK_STACK_WORDS 2048
#endif

struct Rng {
  char anchor;      // 'A' 'B' 'C'
  uint8_t status;   // 0 성공. 앵커 C 실패는 0xFF(Stella 기록에 상태가 없다)
  uint16_t dist;    // cm, 실패 0xFFFF
  uint32_t ms;      // 잰 앵커의 부팅 기준 시각
};

static QueueHandle_t g_q = nullptr;
static volatile uint32_t g_qDrop = 0;

static void enqueue(char anchor, uint8_t status, uint16_t dist, uint32_t ms) {
  Rng r = {anchor, status, dist, ms};
  if (xQueueSend(g_q, &r, 0) != pdTRUE) g_qDrop = g_qDrop + 1;
}

// ───── UWB ─────
static volatile uint32_t g_cb = 0, g_ok = 0;
static volatile uint16_t g_lastD = 0xFFFF;
static volatile uint8_t g_failSt = 0;


// ───── UWB 세션 다시 열기(응답자) ─────
static UWBSession *g_sess = nullptr;
static volatile uint32_t g_lastOkMs = 0;
// C33(SR150)은 stop·deInit·init·start 로 세션을 다시 열어도 태그 세션에 다시 붙지 못했고(0x25 계속), 새로 부팅하면 바로 붙었다(11/10).
// 다만 측거가 몇 초 없다고 바로 재부팅하면 안 된다: 넘어져 복도로 나가 몸·벽에 가린 동안 A·B 가 재부팅해 A(낙상 BLE)가 45초,
// B·C 가 13~17초 끊겼다(11/10 13:14, 태그는 재부팅하지 않았고 계속 측거 중). 그래서 "태그가 살아 있는데 이 앵커만 못 받는" 증거가
// 있을 때만 재부팅하고, 그 밖에는 UWB_LOST_REBOOT_MS(10분) 동안 아무 측거가 없을 때만 다시 시작한다
// 앵커 B: 앵커 C(BLE 중계)는 측거가 되는데 B 만 UWB_B_RECOVER_MS 동안 못 받으면(태그는 살아 있고 B 만 세션에서 빠짐) 재부팅.
// 10초였을 때 태그가 305호 문 바로 밖에 서면 B(복도 쪽 벽)만 가려져 B 가 멀쩡한데 재부팅했고, 그동안 B·C 가 22초 끊겼다(11/10 15:18).
// UWB 만 다시 시작하는 방법(스택 재시작·칩 리셋)은 라이브러리에서 되지 않아 시간을 늘린다. 위치는 그동안 A·C 두 앵커로 이어진다
#define UWB_B_RECOVER_MS 60000
// 셋 다 못 받으면 태그가 가렸거나 멀어진 것이라 기다린다
#define UWB_REBOOT_MIN_UP_MS 60000
static volatile uint32_t g_cOkMs = 0;  // 앵커 C 거리(성공)를 마지막으로 받은 시각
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
  if (now - g_lastOkMs > UWB_B_RECOVER_MS && g_cOkMs && now - g_cOkMs < 3000) uwbReboot("C ok, B not", now);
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
    g_cb = g_cb + 1;
    bool ok = twr[i].status == 0 && twr[i].distance != 0xFFFF;
    if (ok) g_lastOkMs = millis();
    if (ok) {
      g_ok = g_ok + 1;
      g_lastD = twr[i].distance;
    } else {
      g_failSt = twr[i].status;
    }
    if (g_q) enqueue(ANCHOR_ID[0], twr[i].status, ok ? twr[i].distance : 0xFFFF, millis());
  }
}

static void startUwb() {
  uint8_t me[] = {MY_MAC_LO, 0x00};
  uint8_t tag[] = {0x21, 0x00};
  UWBMacAddress src(UWBMacAddress::Size::SHORT, me);
  UWBMacAddress tagAddr(UWBMacAddress::Size::SHORT, tag);
  UWB.registerRangingCallback(rangingHandler);
  UWB.begin(Serial, uwb::LogLevel::UWB_ERROR_LEVEL);
  for (uint32_t t = millis(); UWB.state() != 0 && millis() - t < 10000;) delay(10);
  static O2mResponder session(O2M_SESSION, src, tagAddr);
  session.appParams.channel(9);  // 국내 허용 대역(7.2~10.2GHz) 안. 기본값도 9 지만 명시한다
  session.appParams.preambleCodeIndex(O2M_PREAMBLE);
  session.appParams.rangingDuration(UWB_INTERVAL_MS);
  session.appParams.slotPerRR(UWB_SLOTS);
  UWBSessionManager.addSession(session);
  uwb::Status r = session.init();
  Serial.print("# uwb anchor=" ANCHOR_ID " o2m session=0x");
  Serial.print(O2M_SESSION, HEX);
  Serial.print(" preamble=");
  Serial.print(O2M_PREAMBLE);
  Serial.print(" init=0x");
  Serial.print((int)r, HEX);
  delay(500);
  if (r == uwb::Status::SUCCESS) r = session.start();
  Serial.print(" start=0x");
  Serial.println((int)r, HEX);
  g_sess = &session;
  g_lastOkMs = millis();
}

// ───── BLE: 앵커 C 수신 ─────
#if RELAY_C
BLEService relayService(RELAY_SERVICE_UUID);
BLECharacteristic rxChar(RELAY_RX_UUID, BLEWrite | BLEWriteWithoutResponse, RECORD_LEN, true);
static uint32_t g_cRx = 0, g_cLost = 0, g_cBad = 0, g_cConnects = 0, g_cDisconnects = 0;
static uint32_t g_cExpect = 0;
static bool g_cHaveSeq = false;
static uint16_t g_cLastD = 0xFFFF;
static int g_bleState = -1;  // -1 시작 실패, 0 광고 중, 1 연결됨

static void onCConnected(BLEDevice) {
  g_cConnects++;
  g_bleState = 1;
}

static void onCDisconnected(BLEDevice) {
  g_cDisconnects++;
  g_bleState = 0;
}

// 기록: seq(4) stella_ms(4) distance(2). 실패는 distance 0xFFFF
static void onCWritten(BLEDevice, BLECharacteristic c) {
  if (c.valueLength() != RECORD_LEN) {
    g_cBad++;
    return;
  }
  const uint8_t *v = c.value();
  uint32_t seq, ms;
  uint16_t d;
  memcpy(&seq, v, 4);
  memcpy(&ms, v + 4, 4);
  memcpy(&d, v + 8, 2);
  g_cRx++;
  if (g_cHaveSeq && seq > g_cExpect) g_cLost += seq - g_cExpect;
  g_cExpect = seq + 1;
  g_cHaveSeq = true;
  if (d != 0xFFFF) {
    g_cLastD = d;
    g_cOkMs = millis();
  }
  enqueue('C', d == 0xFFFF ? 0xFF : 0, d, ms);
}

static void startBle() {
  if (!BLE.begin()) {
    Serial.println("# ble begin failed");
    return;
  }
  BLE.setLocalName(BLE_NAME);
  BLE.setAdvertisedService(relayService);
  relayService.addCharacteristic(rxChar);
  BLE.addService(relayService);
  rxChar.setEventHandler(BLEWritten, onCWritten);
  BLE.setEventHandler(BLEConnected, onCConnected);
  BLE.setEventHandler(BLEDisconnected, onCDisconnected);
  BLE.advertise();
  g_bleState = 0;
  Serial.print("# ble advertising " BLE_NAME " addr=");
  Serial.println(BLE.address());
}
#endif

// ───── HTTPS (../anchor_a 와 같은 연결·응답 읽기) ─────
static WiFiSSLClient client;
static char body[MAX_PER_POST * 100 + 256];
static char response[256];
static Rng pending[MAX_PER_POST];
static uint16_t pendingN = 0;
static volatile uint32_t g_postOk = 0, g_postFail = 0, g_sent = 0, g_tls = 0, g_tlsFail = 0;
static volatile uint32_t g_lastMs = 0, g_maxMs = 0;
static volatile int g_lastStatus = 0, g_wifiStatus = 0, g_rssi = 0;
static const char *volatile g_step = "idle";

static bool ensureConnected() {
  if (client.connected()) return true;
  g_step = "tls_connect";
  if (!client.connect(HOST, 443)) {
    g_tlsFail = g_tlsFail + 1;
    client.stop();
    return false;
  }
  g_tls = g_tls + 1;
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

static size_t buildBody() {
  int n = snprintf(body, sizeof(body), "{\"gatewayId\":\"" GATEWAY_ID "\",\"ranges\":[");
  for (uint16_t i = 0; i < pendingN; i++) {
    const Rng &r = pending[i];
    n += snprintf(body + n, sizeof(body) - n,
                  "%s{\"anchorId\":\"%c\",\"tagId\":\"" TAG_ID "\",\"ms\":%lu,\"status\":%u,\"distanceCm\":%u}",
                  i ? "," : "", r.anchor, (unsigned long)r.ms, (unsigned)r.status, (unsigned)r.dist);
  }
  n += snprintf(body + n, sizeof(body) - n, "]}");
  return n;
}

// 보낼 것이 있으면 한 번 보낸다. 성공하면 true
static bool postOnce() {
  if (pendingN == 0) {
    while (pendingN < MAX_PER_POST && xQueueReceive(g_q, &pending[pendingN], 0) == pdTRUE) pendingN++;
  }
  if (pendingN == 0) return true;
  size_t len = buildBody();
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
  g_sent = g_sent + pendingN;
  pendingN = 0;
  return true;
}

static void httpsTask(void *) {
  for (;;) {
    uint32_t t0 = millis();
    bool ok = true;
    g_wifiStatus = WiFi.status();
    if (g_wifiStatus == WL_CONNECTED) {
      g_rssi = WiFi.RSSI();
      ok = postOnce();
      while (ok && uxQueueMessagesWaiting(g_q) >= MAX_PER_POST) ok = postOnce();  // 밀렸으면 이어서
    }
    g_step = "idle";
    uint32_t wait = ok ? POST_INTERVAL_MS : RETRY_DELAY_MS;
    uint32_t dt = millis() - t0;
    vTaskDelay(pdMS_TO_TICKS(dt < wait ? wait - dt : 1));
  }
}

void printStats() {
  static uint32_t pcb = 0, pok = 0;
#if RELAY_C
  static uint32_t pcRx = 0;
#endif
  uint32_t cb = g_cb, ok = g_ok;
  Serial.print("# anchor=" ANCHOR_ID " cb=");
  Serial.print(cb - pcb);
  Serial.print(" ok=");
  Serial.print(ok - pok);
  Serial.print(" d=");
  Serial.print(g_lastD);
  Serial.print(" fail_st=0x");
  Serial.print(g_failSt, HEX);
#if RELAY_C
  Serial.print(" | C ble=");
  Serial.print(g_bleState);
  Serial.print(" rx=");
  Serial.print(g_cRx - pcRx);
  Serial.print(" d=");
  Serial.print(g_cLastD);
  Serial.print(" lost=");
  Serial.print(g_cLost);
  Serial.print(" bad=");
  Serial.print(g_cBad);
  Serial.print(" conn=");
  Serial.print(g_cConnects);
  Serial.print('/');
  Serial.print(g_cDisconnects);
  pcRx = g_cRx;
#endif
  Serial.println();
  Serial.print("# net wifi=");
  Serial.print(g_wifiStatus);
  Serial.print(" rssi=");
  Serial.print(g_rssi);
  Serial.print(" post_ok=");
  Serial.print(g_postOk);
  Serial.print(" post_fail=");
  Serial.print(g_postFail);
  Serial.print(" status=");
  Serial.print(g_lastStatus);
  Serial.print(" sent=");
  Serial.print(g_sent);
  Serial.print(" queued=");
  Serial.print(uxQueueMessagesWaiting(g_q) + pendingN);
  Serial.print(" q_drop=");
  Serial.print(g_qDrop);
  Serial.print(" last_ms=");
  Serial.print(g_lastMs);
  Serial.print(" max_ms=");
  Serial.print(g_maxMs);
  Serial.print(" tls=");
  Serial.print(g_tls);
  Serial.print('/');
  Serial.print(g_tlsFail);
  Serial.print(" step=");
  Serial.println(g_step);
  UWBWiFiCoex.printStats(Serial);
  pcb = cb;
  pok = ok;
}

void setup() {
  Serial.begin(115200);
  for (uint32_t t = millis(); !Serial && millis() - t < 3000;) delay(10);
  Serial.println("# anchor_b anchor=" ANCHOR_ID);
  UWBWiFiCoex.printBootReport(Serial);
  client.setCACert(ISRG_ROOTS);
  client.setHandshakeTimeout(HANDSHAKE_TIMEOUT_S);

  g_q = xQueueCreate(QUEUE_DEPTH, sizeof(Rng));

  while (WiFi.begin(SECRET_SSID, SECRET_PASS) != WL_CONNECTED) {
    Serial.println("# wifi retry");
    delay(1000);
  }
  Serial.print("# wifi connected ip=");
  Serial.println(WiFi.localIP());
  if (!UWBWiFiCoex.begin()) {
    Serial.println("# coex begin failed");
    while (true) delay(1000);
  }
  startUwb();
#if RELAY_C
  startBle();
#endif
  if (!g_q || xTaskCreate(httpsTask, "https", HTTPS_TASK_STACK_WORDS, nullptr, 1, nullptr) != pdPASS) {
    Serial.println("# https task/queue create failed (FreeRTOS heap?)");
    while (true) delay(1000);
  }
}

void loop() {
  UWBWiFiCoex.loopTick();
  uwbWatchdog();
#if RELAY_C
  BLE.poll();
#endif
  static uint32_t statAt = millis();
  if (millis() - statAt >= STAT_MS) {
    statAt = millis();
    printStats();
  }
  delay(5);
}
