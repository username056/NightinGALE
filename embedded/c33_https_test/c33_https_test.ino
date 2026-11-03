// C33 → 서버 HTTPS 전송 시험(S15P31C101-484). C33 이 Wi-Fi 로 우리 서버에 데이터를 보낼 수 있는지 본다(낙상 가속도·위치 등).
// 보내는 곳은 낙상 수신 API(FD-01)지만, 확인하는 것은 Wi-Fi·HTTPS·인증서·서비스 키 경로라 다른 데이터에도 같다.
//   1) Wi-Fi(2.4GHz) 연결 → 1초마다 가짜 묶음을 HTTPS 로 POST → 응답 코드·걸린 시간 출력
//   2) UWB 측거를 같이 돌려 Wi-Fi 와 함께 되는지 본다(계획서 C15). 켜는 순서를 TEST_UWB 로 고른다.
//      1: Wi-Fi 먼저 연결하고 첫 POST 가 끝난 뒤 UWB 시작(C 순서, 미검증)
//      2: UWB 먼저 시작하고 측거가 도는 것을 본 뒤 Wi-Fi 연결(B 순서. 핫스팟 시험에서 측거가 멈췄다, ../README.md)
// 태그 ID 는 서버에 없는 c33-smoke-test 라서 서버는 저장하지 않고 200 + UNKNOWN_DEVICE 로 답한다.
// 짝(TEST_UWB 1·2): Stella 에 ../uwb_twr/stella_controlee. UWB 세션은 ../uwb_wifi_coexist 와 같다.
#include <WiFiC3.h>
#include <WiFiSSLClient.h>
#include "arduino_secrets.h"
#include "isrg_roots.h"

// 0: HTTPS 만 / 1: Wi-Fi 먼저 → UWB / 2: UWB 먼저 → Wi-Fi
#define TEST_UWB 0

#if TEST_UWB
#include <PortentaUWBShield.h>
#endif

#define HOST "server.example.com"
#define PATH "/api/internal/sensor-batches"
#define POST_INTERVAL_MS 1000
#define WIFI_TIMEOUT_MS 20000
#define RESPONSE_TIMEOUT_MS 5000
#define HANDSHAKE_TIMEOUT_S 15
// 50Hz 0.5초 묶음
#define SAMPLES 25
// TEST_UWB 2 에서 Wi-Fi 를 붙이기 전에 측거만 도는 시간
#define UWB_ONLY_MS 10000

WiFiSSLClient client;
bool wifiUp = false;
uint32_t postCount = 0;
uint32_t postOk = 0;
uint32_t postFail = 0;
uint32_t tlsConnects = 0;
uint32_t lastPostMs = 0;
uint32_t nextSeq = 1;

static char body[2048];
static char response[256];

#if TEST_UWB
volatile uint32_t cbCount = 0;  // 측거 콜백 수
volatile uint32_t okCount = 0;  // status 0이고 distance가 유효한 측정 수
volatile uint16_t lastDistance = 0xFFFF;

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
  UWB.begin(Serial, uwb::LogLevel::UWB_INFO_LEVEL);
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
#endif

void startWifi() {
  Serial.print("[WIFI] firmware ");
  Serial.println(WiFi.firmwareVersion());
  Serial.print("[WIFI] connecting to ");
  Serial.println(SECRET_SSID);
  WiFi.begin(SECRET_SSID, SECRET_PASS);
  uint32_t startTime = millis();
  while (WiFi.status() != WL_CONNECTED) {
    if (millis() - startTime > WIFI_TIMEOUT_MS) {
      Serial.print("[WIFI] FAIL timeout status=");
      Serial.println(WiFi.status());
      return;
    }
    delay(250);
  }
  Serial.print("[WIFI] connected ip=");
  Serial.print(WiFi.localIP());
  Serial.print(" rssi=");
  Serial.println(WiFi.RSSI());
  wifiUp = true;
}

// FD-01 본문. 태그 하나, 50Hz 샘플 SAMPLES 개(태그 시각은 순번 × 20ms)
size_t buildBody() {
  int n = snprintf(body, sizeof(body),
                   "{\"gatewayId\":\"c33-test\",\"clockSynced\":false,\"accel\":[{\"tagId\":\"c33-smoke-test\","
                   "\"bootId\":\"smoke\",\"placement\":\"chest_left\",\"rangeG\":8,\"samples\":[");
  for (int i = 0; i < SAMPLES; i++) {
    unsigned long seq = nextSeq + i;
    n += snprintf(body + n, sizeof(body) - n, "%s{\"seq\":%lu,\"tMs\":%lu,\"ax\":0.02,\"ay\":-0.01,\"az\":0.99}",
                  i ? "," : "", seq, seq * 20);
  }
  n += snprintf(body + n, sizeof(body) - n, "]}]}");
  nextSeq += SAMPLES;
  return n;
}

// 끊겼으면 다시 연결한다. 연결해 둔 채로 다음 요청에 다시 쓴다(keep-alive). TLS 연결은 수 초 걸릴 수 있다
bool ensureConnected() {
  if (client.connected())
    return true;
  uint32_t t0 = millis();
  if (!client.connect(HOST, 443)) {
    char err[96];
    client.lastError(err, sizeof(err));
    Serial.print("[HTTP] TLS connect FAIL ms=");
    Serial.print(millis() - t0);
    Serial.print(" err=");
    Serial.println(err);
    return false;
  }
  tlsConnects++;
  Serial.print("[HTTP] TLS connected ms=");
  Serial.println(millis() - t0);
  return true;
}

// 줄 끝(\n)까지 읽는다. \r 은 뺀다
bool readLine(char *buf, size_t cap, uint32_t deadline) {
  size_t n = 0;
  while ((int32_t)(deadline - millis()) > 0) {
    int c = client.read();
    if (c < 0) {
      if (!client.connected())
        return false;
      delay(1);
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
bool readBody(long len, size_t &stored, uint32_t deadline) {
  for (long i = 0; i < len;) {
    if ((int32_t)(deadline - millis()) <= 0)
      return false;
    int c = client.read();
    if (c < 0) {
      if (!client.connected())
        return false;
      delay(1);
      continue;
    }
    if (stored + 1 < sizeof(response))
      response[stored++] = (char)c;
    i++;
  }
  return true;
}

// 상태 코드. 실패면 -1. 본문은 Content-Length 와 chunked 둘 다 읽어 연결을 다시 쓸 수 있게 한다
int readResponse(bool &keepAlive) {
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

// 처음 3번의 POST 는 단계마다 한 줄 찍는다. 멈추면 마지막 줄이 멈춘 단계다
#define TRACE(step)                    \
  if (postCount <= 3) {                \
    Serial.print("[TRACE] #");         \
    Serial.print(postCount);           \
    Serial.println(" " step);          \
  }

void postOnce() {
  size_t len = buildBody();
  uint32_t t0 = millis();
  postCount++;
  TRACE("connected?");
  bool reused = client.connected();
  TRACE("ensureConnected");
  if (!ensureConnected()) {
    postFail++;
    return;
  }
  char header[256];
  int headerLen = snprintf(header, sizeof(header),
                           "POST " PATH " HTTP/1.1\r\nHost: " HOST "\r\nContent-Type: application/json\r\n"
                           "X-Service-Key: %s\r\nConnection: keep-alive\r\nContent-Length: %u\r\n\r\n",
                           SECRET_GATEWAY_KEY, (unsigned int)len);
  TRACE("write");
  client.write((const uint8_t *)header, headerLen);
  client.write((const uint8_t *)body, len);
  TRACE("readResponse");
  bool keepAlive;
  int status = readResponse(keepAlive);
  lastPostMs = millis() - t0;
  if (status == 200)
    postOk++;
  else
    postFail++;
  if (status <= 0 || !keepAlive)
    client.stop();
  // 처음 3번과 실패만 응답 본문까지 찍는다
  if (postCount <= 3 || status != 200) {
    Serial.print("[HTTP] #");
    Serial.print(postCount);
    Serial.print(" status=");
    Serial.print(status);
    Serial.print(" ms=");
    Serial.print(lastPostMs);
    Serial.print(" reused=");
    Serial.print(reused ? 1 : 0);
    Serial.print(" body=");
    Serial.println(response);
  }
}

void setup() {
  Serial.begin(115200);
  delay(2000);
  Serial.print("=== C33 HTTPS FD-01 test, TEST_UWB=");
  Serial.print(TEST_UWB);
  Serial.println(" ===");
  client.setCACert(ISRG_ROOTS);
  client.setHandshakeTimeout(HANDSHAKE_TIMEOUT_S);
#if TEST_UWB == 2
  startUwb();
  // Wi-Fi 없이 측거가 도는지 먼저 본다
  uint32_t uwbOnlyStart = millis();
  uint32_t prevCb = 0;
  while (millis() - uwbOnlyStart < UWB_ONLY_MS) {
    delay(1000);
    uint32_t cb = cbCount;
    Serial.print("[STAT] uwb-only cb=");
    Serial.print(cb - prevCb);
    Serial.print(" d=");
    Serial.println(lastDistance);
    prevCb = cb;
  }
#endif
  startWifi();
  if (wifiUp)
    postOnce();
#if TEST_UWB == 1
  startUwb();
#endif
}

void loop() {
  static uint32_t lastPost = 0;
  static uint32_t lastStat = 0;
  static uint32_t prevOk = 0, prevFail = 0;
#if TEST_UWB
  static uint32_t prevCb = 0, prevUwbOk = 0;
#endif
  uint32_t now = millis();
  if (lastStat == 0)
    Serial.println("[TRACE] loop start");

  if (wifiUp && now - lastPost >= POST_INTERVAL_MS) {
    lastPost = now;
    postOnce();
    now = millis();
  }

  // 1초마다 직전 1초의 POST 성공·실패 수(와 측거 콜백·성공 수)를 찍는다
  if (now - lastStat >= 1000) {
    lastStat = now;
    Serial.print("[STAT] t_ms=");
    Serial.print(now);
#if TEST_UWB
    uint32_t cb = cbCount, ok = okCount;
    Serial.print(" cb=");
    Serial.print(cb - prevCb);
    Serial.print(" ok=");
    Serial.print(ok - prevUwbOk);
    Serial.print(" d=");
    Serial.print(lastDistance);
    prevCb = cb;
    prevUwbOk = ok;
#endif
    Serial.print(" wifi=");
    Serial.print(WiFi.status());
    Serial.print(" post_ok=");
    Serial.print(postOk - prevOk);
    Serial.print(" post_fail=");
    Serial.print(postFail - prevFail);
    Serial.print(" last_ms=");
    Serial.print(lastPostMs);
    Serial.print(" tls_connects=");
    Serial.println(tlsConnects);
    prevOk = postOk;
    prevFail = postFail;
  }
  delay(10);
}
