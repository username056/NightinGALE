// C33 UWB 측거 + Wi-Fi HTTPS 동시 전송 시험(공존 패치 위). 앵커 C33 이 거리 데이터를 서버에 HTTPS 로 직접 보낼 수 있는지 본다.
// 앞선 ../c33_https_test 는 패치 전 코어에서 UWB 를 켜면 client.write()·TLS 연결에서 멈췄다(../README.md).
// 필요: 패치 코어(mongwan/ArduinoCore-renesas uwb-wifi-coexist 브랜치의 0001~0004), PortentaUWBWiFiCoex 라이브러리,
//       Arduino_SE05X 0.0.2(코어 SSLClient 가 SE05X.h 를 쓴다)
// 순서는 공존 라이브러리 규칙대로 Wi-Fi 연결 → UWBWiFiCoex.begin() → UWB 시작 → HTTPS 태스크 → 워치독. 바꾸면 동작하지 않는다.
// HTTPS 는 loop() 가 아니라 우선순위 1 태스크에서 한다. 첫 TLS 연결이 약 3초라 loop() 에서 하면 워치독(2초)이 리셋한다.
// 보내는 곳·본문은 c33_https_test 와 같다(FD-01, 서버에 없는 태그라 서버는 저장하지 않고 200 + UNKNOWN_DEVICE 로 답한다).
// 짝: Stella 에 ../uwb_twr/stella_controlee(0x2222 ↔ 0x1111, 세션 0x11223344). 50cm 이상 떨어뜨린다(가까우면 0x1B).
#include <PortentaUWBShield.h>
#include <WiFiC3.h>
#include <WiFiSSLClient.h>
#include <PortentaUWBWiFiCoex.h>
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

// FD-01 본문. 태그 하나, 50Hz 샘플 SAMPLES 개(태그 시각은 순번 × 20ms)
static size_t buildBody() {
  int n = snprintf(body, sizeof(body),
                   "{\"gatewayId\":\"c33-coex-test\",\"clockSynced\":false,\"accel\":[{\"tagId\":\"c33-smoke-test\","
                   "\"bootId\":\"coex\",\"placement\":\"chest_left\",\"rangeG\":8,\"samples\":[");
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
  if (status == 200)
    g_postOk = g_postOk + 1;
  else
    g_postFail = g_postFail + 1;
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
  UWB.begin();
  while (UWB.state() != 0)
    delay(10);
  // PortentaUWBShield 1.0.2 상대 주소 버그 우회(공존 예제와 같은 순서, 하드웨어에서 확인된 순서):
  // 생성자에는 지역 주소를 넘기고, 정적 복사본으로 PEER_ADDRESS 를 다시 등록한다
  UWBMacAddress peerArg(UWBMacAddress::Size::SHORT, remote);
  static UWBMacAddress peerKeep(UWBMacAddress::Size::SHORT, remote);
  static UWBRangingController session(0x11223344, src, peerArg);
  session.appParams.destinationMacAddr(peerKeep);
  UWBSessionManager.addSession(session);
  Serial.print("[UWB] init 0x");
  Serial.println((int)session.init(), HEX);
  Serial.print("[UWB] start 0x");
  Serial.println((int)session.start(), HEX);
}

void setup() {
  Serial.begin(115200);
  for (uint32_t t0 = millis(); !Serial && millis() - t0 < 3000;)
    delay(10);
  Serial.println("=== C33 UWB + HTTPS coex test ===");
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

  // 4) HTTPS 태스크. UWB 태스크(2·4)와 loop()(4)보다 낮은 우선순위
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
  static uint32_t lastStat = 0;
  static uint32_t prevCb = 0, prevUwbOk = 0, prevOk = 0, prevFail = 0;
  uint32_t now = millis();
  if (now - lastStat >= STAT_INTERVAL_MS) {
    lastStat = now;
    uint32_t cb = g_cb, uwbOk = g_uwbOk, ok = g_postOk, fail = g_postFail;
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
  }
  delay(50);
}
