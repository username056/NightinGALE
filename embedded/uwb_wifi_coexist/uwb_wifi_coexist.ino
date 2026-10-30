// C15 시험: Portenta C33 + UWB Shield에서 200ms 측거 중 Wi-Fi UDP 송신이 함께 유지되는지 확인한다(S15P31C101-429).
// 짝: Stella에 ../uwb_twr/stella_controlee. 수신: PC에서 udp_receiver.py
// UWB 세션 부분은 ../uwb_twr/c33_controller(이슈 #5 우회 코드)와 같은 순서·값을 쓴다.
#include <PortentaUWBShield.h>
#include <WiFiC3.h>
#include <WiFiUdp.h>
#include "arduino_secrets.h"

// 'A' UWB만 / 'B' UWB 세션 시작 → Wi-Fi 연결 / 'C' Wi-Fi 연결 → UWB 세션 시작
#define TEST_ORDER 'B'
// 우회 코드와 같게 둔다. 로그가 너무 많으면 uwb::LogLevel::UWB_INFO_LEVEL로 낮춰 다시 시험한다
#define UWB_LOG_LEVEL uwb::LogLevel::UWB_RX_LEVEL

#define UDP_PORT 5005
#define UDP_INTERVAL_MS 200
#define WIFI_TIMEOUT_MS 15000
// B에서 Wi-Fi를 켜기 전에 측거만 도는 시간. 이 동안의 [STAT]이 같은 실행 안의 기준값이 된다
#define B_WIFI_DELAY_MS 10000

volatile uint32_t cbCount = 0;   // 측거 콜백 수
volatile uint32_t okCount = 0;   // status 0이고 distance가 유효한 측정 수
volatile uint16_t lastDistance = 0xFFFF;

WiFiUDP udp;
bool wifiUp = false;
uint32_t udpSeq = 0;
uint32_t udpOk = 0;
uint32_t udpFail = 0;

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

void startWifi() {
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
  Serial.println(WiFi.localIP());
  udp.begin(UDP_PORT);
  wifiUp = true;
}

void sendUdp() {
  char buf[96];
  snprintf(buf, sizeof(buf), "%c,%lu,%lu,%lu,%lu,%u", TEST_ORDER, (unsigned long)udpSeq, millis(),
           (unsigned long)cbCount, (unsigned long)okCount, (unsigned int)lastDistance);
  udpSeq++;
  int began = udp.beginPacket(UDP_HOST, UDP_PORT);
  udp.write((const uint8_t *)buf, strlen(buf));
  int ended = udp.endPacket();
  if (began == 1 && ended == 1)
    udpOk++;
  else
    udpFail++;
}

void setup() {
  Serial.begin(115200);
  delay(2000);
  Serial.print("=== C15 UWB + Wi-Fi order ");
  Serial.print(TEST_ORDER);
  Serial.println(" ===");

  if (TEST_ORDER == 'C')
    startWifi();
  startUwb();
}

void loop() {
  static uint32_t lastSend = 0;
  static uint32_t lastStat = 0;
  static uint32_t prevCb = 0, prevOk = 0, prevUdpOk = 0, prevUdpFail = 0;
  static uint32_t loopStart = millis();
  static bool wifiTried = false;
  uint32_t now = millis();

  if (TEST_ORDER == 'B' && !wifiTried && now - loopStart >= B_WIFI_DELAY_MS) {
    wifiTried = true;
    startWifi();
    now = millis();
  }

  if (wifiUp && now - lastSend >= UDP_INTERVAL_MS) {
    lastSend = now;
    sendUdp();
  }

  // 1초마다 직전 1초의 콜백·성공·UDP 송신 수를 찍는다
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
    Serial.print(" wifi=");
    Serial.print(wifiUp ? WiFi.status() : -1);
    Serial.print(" udp_ok=");
    Serial.print(udpOk - prevUdpOk);
    Serial.print(" udp_fail=");
    Serial.println(udpFail - prevUdpFail);
    prevCb = cb;
    prevOk = ok;
    prevUdpOk = udpOk;
    prevUdpFail = udpFail;
  }
  delay(10);
}
