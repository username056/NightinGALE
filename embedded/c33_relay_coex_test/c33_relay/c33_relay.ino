// 중계 C33 시험(공존 패치 위): UWB 측거 + Wi-Fi HTTPS 전송 + BLE 수신을 한 보드에서 같이 쓸 수 있는지 본다.
// 앵커 계획에서 Stella 앵커는 거리를 BLE 로 C33 한 대에 보내고, 그 C33 이 자기 거리와 함께 서버로 올린다.
// ../../c33_https_coex_test(UWB + HTTPS, 34.5분 통과)에 BLE 주변기기와 중계 큐만 더했다. HTTPS 부분은 그 스케치와 같다.
// 필요: 패치 코어(mongwan/ArduinoCore-renesas uwb-wifi-coexist 브랜치의 0001~0004), PortentaUWBWiFiCoex 라이브러리,
//       Arduino_SE05X 0.0.2, ArduinoBLE
// 순서: Wi-Fi 연결 → UWBWiFiCoex.begin() → UWB 시작 → BLE 시작 → HTTPS 태스크 → 워치독.
//   Wi-Fi 가 먼저 ESP32-C3 를 리셋해 두므로 BLE.begin() 은 리셋 없이 같은 모듈에 UART(Serial5, HCI)로 붙는다.
// C33 은 BLE 주변기기만 한다(광고하고 쓰기를 받음). Wi-Fi 와 무선을 나눠 쓰므로 스캔이 긴 중앙 역할은 Stella 가 맡는다.
// 짝: Stella #1 에 ../../uwb_twr/stella_controlee(UWB 측거), Stella #2 에 ../stella_ble_sender(BLE 로 200ms 마다 기록 전송).
// 본문은 아직 앵커 측정 형식(S15P31C101-497)이 없어 c33_https_coex_test 와 같은 FD-01 묶음을 보낸다.
//   BLE 로 받은 기록은 큐에 쌓아 두고, POST 가 200 이면 그 전에 쌓인 만큼 꺼내 relayed 로 센다(실패하면 남겨 둔다).
#include <PortentaUWBShield.h>
#include <WiFiC3.h>
#include <WiFiSSLClient.h>
#include <PortentaUWBWiFiCoex.h>
#include <ArduinoBLE.h>
#include "arduino_secrets.h"
#include "isrg_roots.h"

#define HOST "server.example.com"
#define PATH "/api/internal/sensor-batches"
#define POST_INTERVAL_MS 1000
#define RESPONSE_TIMEOUT_MS 5000
#define HANDSHAKE_TIMEOUT_S 15
// 50Hz 0.5초 묶음
#define SAMPLES 25
#define STAT_INTERVAL_MS 5000
// HTTPS 태스크 스택(워드 = 4바이트). FreeRTOS 힙(48KB)에서 나간다. TLS 버퍼는 mbedTLS 가 일반 힙(calloc)에서 잡는다.
// 태스크 생성이 실패하면 줄이고, HardFault 로 리셋되면([coex-boot] 줄) 늘린다
#ifndef HTTPS_TASK_STACK_WORDS
#define HTTPS_TASK_STACK_WORDS 2048
#endif
// 1 이면 UWB 칩과 주고받는 UCI 패킷을 모두 찍는다(측거 알림까지 찍혀 출력이 많다). init 이 실패할 때만 켠다.
// 2026-11-05 이 스케치에서 UWB init 이 "could not set app params: 2" 로 실패했을 때 이것으로 원인(자기 주소)을 찾았다
#ifndef UWB_RX_LOG
#define UWB_RX_LOG 0
#endif

// BLE. 앞 시험(uwb_ble_coexist 7c1a0001…, 폰 NUS 6E400001…)과 섞이지 않게 UUID 를 따로 둔다. stella_ble_sender 와 같아야 한다
#define BLE_NAME "C33-RELAY-TEST"
#define RELAY_SERVICE_UUID "7c1a0101-5e3f-4b8e-9a2d-1f6c0b5e9a10"
#define RELAY_RX_UUID "7c1a0102-5e3f-4b8e-9a2d-1f6c0b5e9a10"
// 기록 하나: little-endian seq(4) stella_ms(4) distance(2)
#define RECORD_LEN 10
// 중계 큐(FreeRTOS 힙). 200ms 기록이면 64개 ≈ 12.8초로, TLS 재연결(약 3초)을 넉넉히 버틴다
#define RELAY_QUEUE_DEPTH 64

struct Record {
  uint32_t seq;
  uint32_t stellaMs;
  uint16_t distance;
};

// 한 객체를 계속 쓴다. 연결 상태를 객체마다 처음 connect() 때 잡고 놓지 않는다(공존 예제 주석)
static WiFiSSLClient client;

// HTTPS 태스크가 쓰고 loop() 가 읽는다. Serial 은 loop() 만 써서 두 태스크의 출력이 섞이지 않게 한다
static volatile uint32_t g_postOk = 0, g_postFail = 0, g_tlsConnects = 0, g_tlsFail = 0;
static volatile uint32_t g_lastMs = 0, g_maxMs = 0;
static volatile int g_lastStatus = 0;
// 지금 하고 있는 단계. 멈추면 [STAT] 의 step 이 멈춘 단계다
static const char *volatile g_step = "idle";
static char g_lastErr[96] = "";

// UWB 콜백이 쓴다
static volatile uint32_t g_cb = 0, g_uwbOk = 0;
static volatile uint16_t g_lastDistance = 0xFFFF;

// BLE. 이벤트 처리기는 loop() 의 BLE.poll() 안에서 돈다
BLEService relayService(RELAY_SERVICE_UUID);
BLECharacteristic rxChar(RELAY_RX_UUID, BLEWrite | BLEWriteWithoutResponse, RECORD_LEN, true);
static bool g_bleUp = false;
static uint32_t g_bleRx = 0, g_bleBadLen = 0, g_bleLost = 0, g_bleSeqBack = 0;
static uint32_t g_bleConnects = 0, g_bleDisconnects = 0;
static uint32_t g_expectedSeq = 0;
static bool g_haveSeq = false;
static uint16_t g_bleLastDistance = 0xFFFF;

// 중계 큐. loop() 가 넣고 HTTPS 태스크가 꺼낸다
static QueueHandle_t g_relayQueue = nullptr;
static uint32_t g_queueDrop = 0, g_queueMax = 0;
static volatile uint32_t g_relayed = 0;

static char body[2048];
static char response[256];
static uint32_t nextSeq = 1;

static void rangingHandler(UWBRangingData &data) {
  if (data.measureType() != (uint8_t)uwb::MeasurementType::TWO_WAY)
    return;
  g_cb = g_cb + 1;
  RangingMeasures twr = data.twoWayRangingMeasure();
  for (int i = 0; i < data.available(); i++) {
    if (twr[i].status == 0 && twr[i].distance != 0xFFFF) {
      g_uwbOk = g_uwbOk + 1;
      g_lastDistance = twr[i].distance;
    }
  }
}

static void onBleConnected(BLEDevice) {
  g_bleConnects++;
}

static void onBleDisconnected(BLEDevice) {
  g_bleDisconnects++;
}

// Stella 의 seq 는 재연결해도 이어진다. 빠진 번호는 끊긴 동안이든 연결 중이든 lost 로 센다(BLE 링크 안에서는 순서·전달이 보장된다)
static void onRxWritten(BLEDevice, BLECharacteristic c) {
  if (c.valueLength() != RECORD_LEN) {
    g_bleBadLen++;
    return;
  }
  const uint8_t *v = c.value();
  Record r;
  memcpy(&r.seq, v, 4);
  memcpy(&r.stellaMs, v + 4, 4);
  memcpy(&r.distance, v + 8, 2);
  g_bleRx++;
  g_bleLastDistance = r.distance;
  if (g_haveSeq && r.seq >= g_expectedSeq)
    g_bleLost += r.seq - g_expectedSeq;
  else if (g_haveSeq)
    g_bleSeqBack++;  // Stella 가 다시 켜졌다
  g_expectedSeq = r.seq + 1;
  g_haveSeq = true;
  if (xQueueSend(g_relayQueue, &r, 0) != pdTRUE)
    g_queueDrop++;
  uint32_t waiting = uxQueueMessagesWaiting(g_relayQueue);
  if (waiting > g_queueMax)
    g_queueMax = waiting;
}

// FD-01 본문. 태그 하나, 50Hz 샘플 SAMPLES 개(태그 시각은 순번 × 20ms)
static size_t buildBody() {
  int n = snprintf(body, sizeof(body),
                   "{\"gatewayId\":\"c33-relay-test\",\"clockSynced\":false,\"accel\":[{\"tagId\":\"c33-smoke-test\","
                   "\"bootId\":\"relay\",\"placement\":\"chest_left\",\"rangeG\":8,\"samples\":[");
  for (int i = 0; i < SAMPLES; i++) {
    unsigned long seq = nextSeq + i;
    n += snprintf(body + n, sizeof(body) - n, "%s{\"seq\":%lu,\"tMs\":%lu,\"ax\":0.02,\"ay\":-0.01,\"az\":0.99}",
                  i ? "," : "", seq, seq * 20);
  }
  n += snprintf(body + n, sizeof(body) - n, "]}]}");
  nextSeq += SAMPLES;
  return n;
}

// 끊겼으면 다시 연결한다. 연결해 둔 채로 다음 요청에 다시 쓴다(keep-alive)
static bool ensureConnected() {
  if (client.connected())
    return true;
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

// 줄 끝(\n)까지 읽는다. \r 은 뺀다
static bool readLine(char *buf, size_t cap, uint32_t deadline) {
  size_t n = 0;
  while ((int32_t)(deadline - millis()) > 0) {
    int c = client.read();
    if (c < 0) {
      if (!client.connected())
        return false;
      vTaskDelay(1);
      continue;
    }
    if (c == '\n') {
      if (n > 0 && buf[n - 1] == '\r')
        n--;
      buf[n] = 0;
      return true;
    }
    if (n + 1 < cap)
      buf[n++] = (char)c;
  }
  return false;
}

// len 바이트를 읽고 앞부분만 response 에 이어 붙인다
static bool readBody(long len, size_t &stored, uint32_t deadline) {
  for (long i = 0; i < len;) {
    if ((int32_t)(deadline - millis()) <= 0)
      return false;
    int c = client.read();
    if (c < 0) {
      if (!client.connected())
        return false;
      vTaskDelay(1);
      continue;
    }
    if (stored + 1 < sizeof(response))
      response[stored++] = (char)c;
    i++;
  }
  return true;
}

// 상태 코드. 실패면 -1. 본문은 Content-Length 와 chunked 둘 다 끝까지 읽어 연결을 다시 쓸 수 있게 한다
static int readResponse(bool &keepAlive) {
  uint32_t deadline = millis() + RESPONSE_TIMEOUT_MS;
  char line[160];
  size_t stored = 0;
  response[0] = 0;
  keepAlive = true;
  if (!readLine(line, sizeof(line), deadline))
    return -1;
  int status = -1;
  sscanf(line, "HTTP/%*s %d", &status);
  long contentLength = -1;
  bool chunked = false;
  while (readLine(line, sizeof(line), deadline)) {
    if (line[0] == 0)
      break;
    if (strncasecmp(line, "Content-Length:", 15) == 0)
      contentLength = atol(line + 15);
    else if (strncasecmp(line, "Transfer-Encoding:", 18) == 0 && strstr(line, "chunked"))
      chunked = true;
    else if (strncasecmp(line, "Connection:", 11) == 0 && strstr(line, "close"))
      keepAlive = false;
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
        readLine(line, sizeof(line), deadline);  // 마지막 빈 줄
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
  if (!complete)
    keepAlive = false;
  return status;
}

static void postOnce() {
  // 이번 요청이 실어 갈 기록 수. 요청 중에 새로 들어온 기록은 다음 요청 몫이다
  UBaseType_t carried = uxQueueMessagesWaiting(g_relayQueue);
  size_t len = buildBody();
  uint32_t t0 = millis();
  if (!ensureConnected()) {
    g_postFail = g_postFail + 1;
    g_lastStatus = -1;
    return;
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
  if (dt > g_maxMs)
    g_maxMs = dt;
  g_lastStatus = status;
  if (status == 200) {
    g_postOk = g_postOk + 1;
    Record r;
    for (UBaseType_t i = 0; i < carried && xQueueReceive(g_relayQueue, &r, 0) == pdTRUE; i++)
      g_relayed = g_relayed + 1;
  } else {
    g_postFail = g_postFail + 1;
  }
  if (status <= 0 || !keepAlive)
    client.stop();
}

static void httpsTask(void *) {
  for (;;) {
    uint32_t t0 = millis();
    postOnce();
    g_step = "idle";
    uint32_t dt = millis() - t0;
    vTaskDelay(pdMS_TO_TICKS(dt < POST_INTERVAL_MS ? POST_INTERVAL_MS - dt : 1));
  }
}

static void startUwb() {
  uint8_t local[] = {0x11, 0x11};
  uint8_t remote[] = {0x22, 0x22};
  UWBMacAddress src(UWBMacAddress::Size::SHORT, local);
  UWB.registerRangingCallback(rangingHandler);
#if UWB_RX_LOG
  // 진단: UWB 칩과 주고받는 UCI 패킷(SET_APP_CONFIG 등)을 시리얼에 찍는다
  UWB.begin(Serial, uwb::LogLevel::UWB_RX_LEVEL);
#else
  UWB.begin();
#endif
  while (UWB.state() != 0)
    delay(10);
  // PortentaUWBShield 1.0.2 상대 주소 버그 우회(공존 예제와 같은 순서, 하드웨어에서 확인된 순서):
  // 생성자에는 지역 주소를 넘기고, 정적 복사본으로 PEER_ADDRESS 를 다시 등록한다
  UWBMacAddress peerArg(UWBMacAddress::Size::SHORT, remote);
  static UWBMacAddress peerKeep(UWBMacAddress::Size::SHORT, remote);
  static UWBRangingController session(0x11223344, src, peerArg);
  session.appParams.destinationMacAddr(peerKeep);
  UWBSessionManager.addSession(session);
  // 2026-11-05 이 스케치에서 SET_APP_CONFIG 의 MAC_ADDRESS_MODE 가 2, DEVICE_MAC_ADDRESS 가 51 07 00 … 으로 나가
  // 칩이 상대 주소를 거절했다(같은 코드의 c33_https_coex_test 는 정상). 세션이 들고 있는 값을 찍고, init 직전에 다시 넣는다
  const uint8_t *dev = session.rangingParams.deviceMacAddr();
  Serial.print("[UWB] ranging params before init: mac_mode=");
  Serial.print(session.rangingParams.macAddrMode());
  Serial.print(" dev=");
  for (int i = 0; i < 8; i++) {
    if (dev[i] < 0x10)
      Serial.print('0');
    Serial.print(dev[i], HEX);
  }
  Serial.println();
  session.rangingParams.deviceMacAddr(local, sizeof(local));
  Serial.print("[UWB] init 0x");
  Serial.println((int)session.init(), HEX);
  Serial.print("[UWB] start 0x");
  Serial.println((int)session.start(), HEX);
}

// 실패해도 멈추지 않는다. 그때도 UWB·HTTPS 가 그대로인지 [STAT] 으로 본다(ble=-1)
static void startBle() {
  Serial.println("[BLE] begin");
  if (!BLE.begin()) {
    Serial.println("[BLE] FAIL begin");
    return;
  }
  BLE.setLocalName(BLE_NAME);
  BLE.setAdvertisedService(relayService);
  relayService.addCharacteristic(rxChar);
  BLE.addService(relayService);
  rxChar.setEventHandler(BLEWritten, onRxWritten);
  BLE.setEventHandler(BLEConnected, onBleConnected);
  BLE.setEventHandler(BLEDisconnected, onBleDisconnected);
  BLE.advertise();
  Serial.print("[BLE] advertising as ");
  Serial.print(BLE_NAME);
  Serial.print(" addr=");
  Serial.println(BLE.address());
  g_bleUp = true;
}

void setup() {
  Serial.begin(115200);
  for (uint32_t t0 = millis(); !Serial && millis() - t0 < 3000;)
    delay(10);
  Serial.println("=== C33 relay test: UWB + HTTPS + BLE ===");
  // 직전 실행이 어디서 멈췄는지(assert·HardFault·워치독)
  UWBWiFiCoex.printBootReport(Serial);

  client.setCACert(ISRG_ROOTS);
  client.setHandshakeTimeout(HANDSHAKE_TIMEOUT_S);

  // 1) Wi-Fi
  Serial.print("[WIFI] connecting to ");
  Serial.println(SECRET_SSID);
  while (WiFi.begin(SECRET_SSID, SECRET_PASS) != WL_CONNECTED) {
    Serial.print(".");
    delay(1000);
  }
  Serial.print("[WIFI] connected ip=");
  Serial.print(WiFi.localIP());
  Serial.print(" rssi=");
  Serial.println(WiFi.RSSI());

  // 2) 공존 계층
  if (!UWBWiFiCoex.begin()) {
    Serial.println("[COEX] begin failed (FreeRTOS heap?)");
    while (true)
      delay(1000);
  }

  // 3) UWB
  startUwb();

  // 4) 중계 큐와 BLE
  g_relayQueue = xQueueCreate(RELAY_QUEUE_DEPTH, sizeof(Record));
  if (g_relayQueue == nullptr) {
    Serial.println("[RELAY] queue create failed (FreeRTOS heap?) -> lower RELAY_QUEUE_DEPTH");
    while (true)
      delay(1000);
  }
  startBle();

  // 5) HTTPS 태스크. UWB 태스크(2·4)와 loop()(4)보다 낮은 우선순위
  if (xTaskCreate(httpsTask, "https", HTTPS_TASK_STACK_WORDS, nullptr, 1, nullptr) != pdPASS) {
    Serial.println("[HTTPS] task create failed (FreeRTOS heap?) -> lower HTTPS_TASK_STACK_WORDS");
    while (true)
      delay(1000);
  }
  Serial.print("[HTTPS] task stack words=");
  Serial.println(HTTPS_TASK_STACK_WORDS);

  // 마지막에: loop() 가 멈추면 2초 뒤 리셋, assert·HardFault 는 바로 리셋
  UWBWiFiCoex.startWatchdog(2000);
}

void loop() {
  // loop() 는 UWB 메인 태스크와 같은 우선순위(4)라 반드시 쉬어야 한다
  UWBWiFiCoex.loopTick();
  if (g_bleUp)
    BLE.poll();
  static uint32_t lastStat = 0;
  static uint32_t prevCb = 0, prevUwbOk = 0, prevOk = 0, prevFail = 0, prevRx = 0, prevLost = 0, prevRelayed = 0;
  uint32_t now = millis();
  if (now - lastStat >= STAT_INTERVAL_MS) {
    lastStat = now;
    uint32_t cb = g_cb, uwbOk = g_uwbOk, ok = g_postOk, fail = g_postFail, relayed = g_relayed;
    // 직전 5초 값: cb·ok 는 측거(200ms 주기면 약 25), post_ok·post_fail 은 HTTPS(1초 주기면 약 5)
    Serial.print("[STAT] t_ms=");
    Serial.print(now);
    Serial.print(" cb=");
    Serial.print(cb - prevCb);
    Serial.print(" ok=");
    Serial.print(uwbOk - prevUwbOk);
    Serial.print(" d=");
    Serial.print(g_lastDistance);
    Serial.print(" | wifi=");
    Serial.print(WiFi.status());
    Serial.print(" post_ok=");
    Serial.print(ok - prevOk);
    Serial.print(" post_fail=");
    Serial.print(fail - prevFail);
    Serial.print(" status=");
    Serial.print(g_lastStatus);
    Serial.print(" last_ms=");
    Serial.print(g_lastMs);
    Serial.print(" max_ms=");
    Serial.print(g_maxMs);
    Serial.print(" tls_connects=");
    Serial.print(g_tlsConnects);
    Serial.print(" tls_fail=");
    Serial.print(g_tlsFail);
    Serial.print(" step=");
    Serial.println(g_step);
    // BLE·중계. 직전 5초: rx(200ms 기록이면 약 25)·lost·relayed. 누적: 나머지. ble: -1 시작 실패, 0 광고 중, 1 연결됨
    Serial.print("[BLE] ble=");
    Serial.print(g_bleUp ? (BLE.connected() ? 1 : 0) : -1);
    Serial.print(" rx=");
    Serial.print(g_bleRx - prevRx);
    Serial.print(" lost=");
    Serial.print(g_bleLost - prevLost);
    Serial.print(" d=");
    Serial.print(g_bleLastDistance);
    Serial.print(" relayed=");
    Serial.print(relayed - prevRelayed);
    Serial.print(" | queue=");
    Serial.print(uxQueueMessagesWaiting(g_relayQueue));
    Serial.print(" queue_max=");
    Serial.print(g_queueMax);
    Serial.print(" queue_drop=");
    Serial.print(g_queueDrop);
    Serial.print(" lost_total=");
    Serial.print(g_bleLost);
    Serial.print(" bad_len=");
    Serial.print(g_bleBadLen);
    Serial.print(" seq_back=");
    Serial.print(g_bleSeqBack);
    Serial.print(" connects=");
    Serial.print(g_bleConnects);
    Serial.print(" disconnects=");
    Serial.println(g_bleDisconnects);
    if (g_lastErr[0]) {
      Serial.print("[HTTPS] last TLS error: ");
      Serial.println(g_lastErr);
    }
    // 버스·UDP·힙 통계. heap_min 이 줄지 않고 timeout 이 0 이면 정상
    UWBWiFiCoex.printStats(Serial);
    prevCb = cb;
    prevUwbOk = uwbOk;
    prevOk = ok;
    prevFail = fail;
    prevRx = g_bleRx;
    prevLost = g_bleLost;
    prevRelayed = relayed;
  }
  // 앞 시험(50ms)보다 짧게 쉰다. BLE.poll() 이 200ms 마다 오는 쓰기를 늦지 않게 처리하게 한다
  delay(10);
}
