// Arduino Stella 환자 태그(앵커 3개 구성): SC7A20 가속도 BLE 전송 + UWB 응답 세션 3개(앵커 A·B·C).
// 낙상 태그(1:1 UWB 세션)에서 UWB 부분만 앵커 3개 세션(MulticastResponder × 3)으로 바꿨다. 가속도·BLE 패킷은 그대로다.
//   UWB: 태그 MAC 0x0021, MulticastResponder 최대 4개(계획서 4.2, SESSIONS)
//     A 세션 0x000A0001 ↔ 0x00A1 preamble 9  (../anchor_a, 낙상 게이트웨이 겸 앵커)
//     B 세션 0x000B0001 ↔ 0x00B1 preamble 10 (../anchor_b)
//     C 세션 0x000C0001 ↔ 0x00C1 preamble 11 (../anchor_c)
//     D 세션 0x000D0001 ↔ 0x00D1 preamble 12: 간호사 폰(컨트롤러)과 1:1. 폰이 정하는 값(240ms, 슬롯 6, 정적 STS
//       0x0708 + IV 01~06, 라운드 호핑 1)에 맞춘다(../../uwb/stella_tag_phone). 폰 앱(android/uwb-ble-test 고정 측거):
//       내 주소 00:D1, 상대 00:21, 세션 0x000D0001, 채널 9, 프리앰블 12. 폰을 안 쓰면 SESSIONS=3 으로 빌드
//   BLE: 짝 2 UUID(끝 000002) 그대로. ../anchor_a 가 연결해 가속도를 받는다
// 가속도: SC7A20(Wire1 우선, 0x18/0x19, WHO_AM_I=0x11, ±8g, 12-bit). 속도는 50Hz.
// UWB 측거 주기 108ms(9.3Hz), 슬롯 9개. 앵커 3대와 같아야 한다(UWB_INTERVAL_MS, UWB_SLOTS).
// 시리얼: 5초마다 "# uwb A ok=.. fail=.. d=.. B .. C .." (태그 쪽에서 본 앵커별 측거 수)
// 샘플 10개(0.2초)를 한 BLE notification으로 묶어 보낸다. 패킷(리틀 엔디언):
//   u32 seq(첫 샘플) | u32 t_us(첫 샘플) | u8 n | u8 range_g | u16 vdd_mv | u8 reset | u32 boot_id | n × (i16 ax, i16 ay, i16 az)
//   → 17 + 6n 바이트. vdd_mv는 nRF52840 전원 전압(1초마다 측정), reset은 부팅 원인(RESETREAS 요약, 아래 resetReason),
//   boot_id는 부팅마다 새로 뽑는 난수(재부팅 구분, Our_DataSet·accel_sample의 boot_id)
// seq는 연결 여부와 관계없이 50Hz로 증가하므로 수신 쪽에서 누락을 셀 수 있다. 재부팅하면 0부터 다시 센다.
// 하드웨어 워치독은 쓰지 않는다. nRF52840 WDT는 소프트 리셋으로 멈추지 않아 업로드용 부트로더를 4초 만에 끊었다.
#include "StellaUWB.h"
#include <ArduinoBLE.h>
#include <Wire.h>

// BLE 는 짝 2 UUID. 다른 짝과 같은 UUID 를 쓰면 BLE 가 서로 간섭한다
#define SVC_UUID   "4e470001-0b5e-4c8a-9d3e-2a6f1c000002"
#define ACCEL_UUID "4e470002-0b5e-4c8a-9d3e-2a6f1c000002"

#define REG_WHO_AM_I  0x0F
#define REG_CTRL1     0x20
#define REG_CTRL4     0x23
#define REG_OUT_X_L   0x28
#define WHO_AM_I_VAL  0x11

const uint32_t PERIOD_US = 20000;  // 50Hz
// SAADC로 VDD를 잰다(끄면 vdd_mv = 0)
#define MEASURE_VDD 1
// 1이면 시리얼 포트가 열릴 때까지 최대 30초 기다린다(부팅 로그를 처음부터 볼 때)
#ifndef UWB_DEBUG
#define UWB_DEBUG 0
#endif
#ifndef UWB_INTERVAL_MS
#define UWB_INTERVAL_MS 108  // 9.3Hz. 슬롯 시간(9 × 2ms = 18ms)의 정수배여야 세션이 시작된다(111·110·150 은 start=0x2)
#endif
#ifndef UWB_SLOTS
#define UWB_SLOTS 9          // DS-TWR 최소 6. 앵커 3개 × 9.3Hz × 18ms ≈ 0.5초/초
#endif
#ifndef SESSIONS
#define SESSIONS 4           // 1 = A 만, 2 = A·B, 3 = A·B·C, 4 = A·B·C·D
// 주의(11/06 실측): 앵커가 없는 세션을 열면 태그가 그 세션을 기다리느라 다른 세션도 느려진다(첫 세션이면 다른 앵커가 0).
// 앵커 D 를 켜지 않을 때는 -DSESSIONS=3 으로 빌드한다
#endif
const uint8_t RANGE_G = 8;
const uint8_t BATCH = 10;
const uint8_t HDR = 17;
const uint8_t PKT_LEN = HDR + BATCH * 6;

const uint32_t UWB_STAT_MS = 5000;
uint32_t uwbInterval = UWB_INTERVAL_MS;
uint8_t uwbSlots = UWB_SLOTS;
int useBle = 1;      // UWB_DEBUG: cfg 세 번째 값 0 이면 BLE 를 켜지 않는다
int setParams = 1;  // UWB_DEBUG: cfg 네 번째 값 0 이면 주기·슬롯을 설정하지 않는다(생성자 기본 200ms/25)
int useAccel = 1;   // UWB_DEBUG: cfg 다섯 번째 값 0 이면 가속도를 읽지 않는다

BLEService accelService(SVC_UUID);
BLECharacteristic accelChar(ACCEL_UUID, BLERead | BLENotify, PKT_LEN, true);

TwoWire *bus = nullptr;
uint8_t addr = 0;
bool accelOk = false;
uint32_t seq = 0;
uint32_t nextUs = 0;

uint8_t pkt[PKT_LEN];
uint8_t nInPkt = 0;

uint16_t vddMv = 0;
uint32_t vddAt = 0;
uint8_t resetReason = 0;
uint32_t bootId = 0;

// 앵커별 측거 수(콜백이 세고 loop 가 5초마다 찍는다). 거리는 앵커가 서버로 보낸다. 태그는 확인용으로만 센다
struct Peer { uint8_t lo; const char *name; volatile uint32_t ok, fail; volatile uint16_t d; volatile uint8_t st; };
static Peer peers[4] = {{0xA1, "A", 0, 0, 0xFFFF, 0}, {0xB1, "B", 0, 0, 0xFFFF, 0}, {0xC1, "C", 0, 0, 0xFFFF, 0},
                        {0xD1, "D", 0, 0, 0xFFFF, 0}};
uint32_t uwbStatAt = 0;

#if SESSIONS >= 4
// 폰(세션 D) 쉬기: 폰이 측거하지 않는데 D 를 열어 두면 태그가 D 를 기다리느라 A·B·C 가 1.7 Hz 로 떨어진다(11/09 실측,
// 폰이 붙으면 8.7 Hz). 그래서 D 성공이 PHONE_IDLE_MS 동안 없으면 D 를 멈추고, PHONE_PROBE_EVERY_MS 마다 다시 열어 폰을 찾는다
const uint32_t PHONE_IDLE_MS = 2500;          // 폰 240ms 주기로 10번쯤
const uint32_t PHONE_PROBE_EVERY_MS = 15000;  // 폰이 없을 때 A·B·C 가 느려지는 것은 15초 중 2.5초뿐
UWBTracker *phone = nullptr;
bool phoneOn = false;
uint32_t phoneOnAt = 0, phoneOffAt = 0;
volatile uint32_t phoneOkAt = 0;  // 마지막 D 성공(콜백이 쓴다)
#endif

void rangingHandler(UWBRangingData &data) {
  if (data.measureType() != (uint8_t)uwb::MeasurementType::TWO_WAY) return;
  RangingMeasures twr = data.twoWayRangingMeasure();
  for (int i = 0; i < data.available(); i++) {
    for (int k = 0; k < SESSIONS; k++) {
      if (twr[i].peer_addr[0] != peers[k].lo || twr[i].peer_addr[1] != 0x00) continue;
      if (twr[i].status == 0 && twr[i].distance != 0xFFFF) {
        peers[k].ok = peers[k].ok + 1;
        peers[k].d = twr[i].distance;
#if SESSIONS >= 4
        if (k == 3) phoneOkAt = millis();
#endif
      } else {
        peers[k].fail = peers[k].fail + 1;
        peers[k].st = twr[i].status;
      }
    }
  }
}

void printUwbStats() {
  static uint32_t pok[4] = {0, 0, 0, 0}, pfail[4] = {0, 0, 0, 0};
  Serial.print("# uwb");
  for (int k = 0; k < SESSIONS; k++) {
    uint32_t o = peers[k].ok, f = peers[k].fail;
    Serial.print(' ');
    Serial.print(peers[k].name);
    Serial.print(" ok=");
    Serial.print(o - pok[k]);
    Serial.print(" fail=");
    Serial.print(f - pfail[k]);
    Serial.print(" d=");
    Serial.print(peers[k].d);
    Serial.print(" st=0x");
    Serial.print(peers[k].st, HEX);
    pok[k] = o;
    pfail[k] = f;
  }
  Serial.println();
}

// 세션 D: 간호사 폰. 폰(Android)이 정하는 값에 맞춘다(../../uwb/stella_tag_phone 에서 확인한 값)
void startPhoneSession(UWBTracker &s) {
  s.appParams.channel(9);
  s.appParams.preambleCodeIndex(12);
  s.appParams.rangingDuration(240);  // 폰 기본 주기. 라운드(슬롯 6 × 2ms)의 정수배
  s.appParams.slotPerRR(6);
  UWBSessionManager.addSession(s);
  uwb::Status r = s.init();
  // appParams 에 setter 가 없어 init() 뒤 start() 전에 칩에 바로 쓴다
  uint8_t stsIv[6] = {0x01, 0x02, 0x03, 0x04, 0x05, 0x06};
  uwb::Status sts = s.staticSts(0x0708, stsIv);
  uwb::Status hop = s.appConfig(uwb::AppConfigId::HoppingMode, 1);
  if (r == uwb::Status::SUCCESS) r = s.start();
  Serial.print("# uwb session D(phone) id=0xD0001 sts=0x");
  Serial.print((int)sts, HEX);
  Serial.print(" hop=0x");
  Serial.print((int)hop, HEX);
  Serial.print(" start=0x");
  Serial.println((int)r, HEX);
}

#if SESSIONS >= 4
// 폰이 안 보이면 D 를 멈추고, 멈춘 동안 주기적으로 다시 열어 본다. stop() 은 설정(STS·호핑)을 남겨 start() 로 다시 연다
void phoneTick() {
  if (!phone) return;
  uint32_t now = millis();
  if (phoneOn) {
    uint32_t last = (int32_t)(phoneOkAt - phoneOnAt) > 0 ? phoneOkAt : phoneOnAt;
    // 콜백이 now 를 읽은 뒤에 phoneOkAt 을 더 늦게 쓸 수 있다. 부호 없는 뺄셈이면 아주 큰 값이 되어 폰이 붙어 있는데도
    // 멈췄다(11/09). 부호 있는 차이로 본다
    if ((int32_t)(now - last) >= (int32_t)PHONE_IDLE_MS) {
      uwb::Status r = phone->stop();
      phoneOn = false;
      phoneOffAt = now;
      Serial.print("# phone D idle -> stop=0x");
      Serial.println((int)r, HEX);
    }
  } else if (now - phoneOffAt >= PHONE_PROBE_EVERY_MS) {
    uwb::Status r = phone->start();
    phoneOn = true;
    phoneOnAt = now;
    Serial.print("# phone D probe start=0x");
    Serial.println((int)r, HEX);
  }
}
#endif

// MulticastResponder 는 지역 변수 주소를 받아도 생성자에서 복사한다(u5_tag_stella 에서 확인)
void startSession(MulticastResponder &s, const char *name, uint32_t id, uint8_t pre) {
  s.appParams.channel(9);  // 국내 허용 대역(7.2~10.2GHz) 안. 기본값도 9 지만 명시한다
  s.appParams.preambleCodeIndex(pre);
  if (setParams) {
    s.appParams.rangingDuration(uwbInterval);
    s.appParams.slotPerRR(uwbSlots);
  }
  UWBSessionManager.addSession(s);
  uwb::Status r = s.init();
  Serial.print("# uwb session ");
  Serial.print(name);
  Serial.print(" id=0x");
  Serial.print(id, HEX);
  Serial.print(" init=0x");
  Serial.print((int)r, HEX);
  if (r == uwb::Status::SUCCESS) r = s.start();
  Serial.print(" start=0x");
  Serial.println((int)r, HEX);
}

// UWB_DEBUG 빌드: 부팅 때 3초 동안 시리얼로 "cfg <주기ms> <슬롯>" 을 받아 바꿔 본다. loop 에서 "reset" 이면 재부팅
void readCfg() {
#if UWB_DEBUG
  Serial.println("# cfg? (cfg <interval_ms> <slots>)");
  String line;
  for (uint32_t t = millis(); millis() - t < 3000;) {
    while (Serial.available()) {
      char ch = Serial.read();
      if (ch == '\n') {
        unsigned iv = 0, sl = 0;
        int bl = 1, sp = 1, ac = 1;
        if (sscanf(line.c_str(), "cfg %u %u %d %d %d", &iv, &sl, &bl, &sp, &ac) >= 2) {
          setParams = sp;
          useAccel = ac;
          uwbInterval = iv;
          uwbSlots = sl;
          useBle = bl;
        }
        line = "";
      } else {
        line += ch;
      }
    }
    delay(10);
  }
#endif
  Serial.print("# uwb interval=");
  Serial.print(uwbInterval);
  Serial.print(" slots=");
  Serial.print(uwbSlots);
  Serial.print(" ble=");
  Serial.print(useBle);
  Serial.print(" set=");
  Serial.print(setParams);
  Serial.print(" accel=");
  Serial.println(useAccel);
}

void startUwb() {
  readCfg();
  uint8_t me[] = {0x21, 0x00};
  uint8_t a[] = {0xA1, 0x00}, b[] = {0xB1, 0x00}, c[] = {0xC1, 0x00}, d[] = {0xD1, 0x00};
  UWBMacAddress src(UWBMacAddress::Size::SHORT, me);
  UWBMacAddress aAddr(UWBMacAddress::Size::SHORT, a), bAddr(UWBMacAddress::Size::SHORT, b),
      cAddr(UWBMacAddress::Size::SHORT, c), dAddr(UWBMacAddress::Size::SHORT, d);
  UWB.registerRangingCallback(rangingHandler);
  UWB.begin();
  for (uint32_t t = millis(); UWB.state() != 0 && millis() - t < 10000;) delay(10);
  static MulticastResponder sA(0x000A0001, src, aAddr);
  startSession(sA, "A", 0x000A0001, 9);
#if SESSIONS >= 2
  static MulticastResponder sB(0x000B0001, src, bAddr);
  startSession(sB, "B", 0x000B0001, 10);
#endif
#if SESSIONS >= 3
  static MulticastResponder sC(0x000C0001, src, cAddr);
  startSession(sC, "C", 0x000C0001, 11);
#endif
#if SESSIONS >= 4
  // 폰은 1:1 세션(UWBTracker 컨트롤리)이고 주기·슬롯·STS·호핑을 폰이 정한다
  static UWBTracker sD(0x000D0001, src, dAddr, uwb::DeviceRole::RESPONDER, uwb::DeviceType::CONTROLEE);
  startPhoneSession(sD);
  phone = &sD;
  phoneOn = true;
  phoneOnAt = millis();
#endif
}

bool readRegs(uint8_t reg, uint8_t *buf, uint8_t n) {
  bus->beginTransmission(addr);
  bus->write(n > 1 ? (reg | 0x80) : reg);  // 0x80: 주소 자동 증가
  if (bus->endTransmission(false) != 0) return false;
  if (bus->requestFrom(addr, n) != n) return false;
  for (uint8_t i = 0; i < n; i++) buf[i] = bus->read();
  return true;
}

bool writeReg(uint8_t reg, uint8_t val) {
  bus->beginTransmission(addr);
  bus->write(reg);
  bus->write(val);
  return bus->endTransmission() == 0;
}

bool probe(TwoWire &w, const char *name) {
  w.begin();
  w.setClock(400000);
  for (uint8_t a = 0x18; a <= 0x19; a++) {
    bus = &w;
    addr = a;
    uint8_t id = 0;
    if (readRegs(REG_WHO_AM_I, &id, 1) && id == WHO_AM_I_VAL) {
      Serial.print("# SC7A20 on ");
      Serial.print(name);
      Serial.print(" 0x");
      Serial.println(a, HEX);
      return true;
    }
  }
  bus = nullptr;
  return false;
}

// RESETREAS 하위 4비트(0x01 핀, 0x02 워치독, 0x04 소프트, 0x08 lockup)와 16~19비트(0x10 OFF 깨어남 …)를 한 바이트로.
// 0이면 전원 켜짐. 읽은 뒤 지워야 다음 부팅에서 섞이지 않는다.
uint8_t readResetReason() {
  uint32_t r = NRF_POWER->RESETREAS;
  NRF_POWER->RESETREAS = r;
  return (r & 0x0F) | ((r >> 12) & 0xF0);
}

// SAADC로 VDD를 직접 잰다. 내부 0.6V 기준 × 이득 1/6 → 0~3.6V, 12-bit.
uint16_t readVddMv() {
  volatile int16_t result = 0;
  NRF_SAADC->ENABLE = 1;
  NRF_SAADC->RESOLUTION = SAADC_RESOLUTION_VAL_12bit;
  NRF_SAADC->CH[0].PSELP = SAADC_CH_PSELP_PSELP_VDD;
  NRF_SAADC->CH[0].PSELN = SAADC_CH_PSELN_PSELN_NC;
  NRF_SAADC->CH[0].CONFIG = (SAADC_CH_CONFIG_GAIN_Gain1_6 << SAADC_CH_CONFIG_GAIN_Pos)
                          | (SAADC_CH_CONFIG_REFSEL_Internal << SAADC_CH_CONFIG_REFSEL_Pos)
                          | (SAADC_CH_CONFIG_TACQ_10us << SAADC_CH_CONFIG_TACQ_Pos);
  NRF_SAADC->RESULT.PTR = (uint32_t)&result;
  NRF_SAADC->RESULT.MAXCNT = 1;

  NRF_SAADC->EVENTS_STARTED = 0;
  NRF_SAADC->TASKS_START = 1;
  while (!NRF_SAADC->EVENTS_STARTED) {}
  NRF_SAADC->EVENTS_END = 0;
  NRF_SAADC->TASKS_SAMPLE = 1;
  while (!NRF_SAADC->EVENTS_END) {}
  NRF_SAADC->EVENTS_STOPPED = 0;
  NRF_SAADC->TASKS_STOP = 1;
  while (!NRF_SAADC->EVENTS_STOPPED) {}

  NRF_SAADC->CH[0].PSELP = SAADC_CH_PSELP_PSELP_NC;
  NRF_SAADC->ENABLE = 0;
  return result < 0 ? 0 : (uint32_t)result * 3600 / 4096;
}

// 하드웨어 난수기(RNG)로 32비트 값을 만든다. BLE 스택이 RNG를 쓰기 전(setup 처음)에 부른다
uint32_t randomBootId() {
  uint32_t v = 0;
  NRF_RNG->CONFIG = RNG_CONFIG_DERCEN_Msk;  // 편향 보정
  NRF_RNG->EVENTS_VALRDY = 0;
  NRF_RNG->TASKS_START = 1;
  for (int i = 0; i < 4; i++) {
    while (!NRF_RNG->EVENTS_VALRDY) {}
    NRF_RNG->EVENTS_VALRDY = 0;
    v = (v << 8) | (NRF_RNG->VALUE & 0xFF);
  }
  NRF_RNG->TASKS_STOP = 1;
  return v;
}

void put32(uint8_t *p, uint32_t v) {
  for (int i = 0; i < 4; i++) p[i] = v >> (8 * i);
}

void put16(uint8_t *p, int16_t v) {
  p[0] = v;
  p[1] = (uint16_t)v >> 8;
}

void setup() {
  resetReason = readResetReason();
  bootId = randomBootId();
  Serial.begin(115200);
  uint32_t t = millis();
  while (!Serial && millis() - t < (UWB_DEBUG ? 30000 : 3000)) delay(10);
  Serial.print("# reset reason 0x");
  Serial.println(resetReason, HEX);

  accelOk = probe(Wire1, "Wire1") || probe(Wire, "Wire");
  if (accelOk) {
    writeReg(REG_CTRL1, 0x47);  // ODR 50Hz, 정상 모드, XYZ 활성
    writeReg(REG_CTRL4, 0xA8);  // BDU, ±8g, 고해상도
  } else {
    // 가속도계가 없어도 UWB 태그 역할은 계속한다
    Serial.println("# SC7A20 not found (I2C 버스·주소 0x18/0x19 확인)");
  }

  // UWB 는 시리얼 대기 뒤 1초 더 기다렸다가 시작한다(1:1 낙상 태그와 같은 순서)
  delay(1000);
  startUwb();

  // BLE는 UWB 세션을 시작한 뒤에 켠다(UWB 초기화 중 앵커 연결을 피하려는 것. 효과는 확인하지 않았다)
  if (useBle && BLE.begin()) {
    BLE.setLocalName("NG-TAG");
    BLE.setAdvertisedService(accelService);
    accelService.addCharacteristic(accelChar);
    BLE.addService(accelService);
    BLE.advertise();
    Serial.print("# advertising as NG-TAG ");
    Serial.println(BLE.address());
  } else {
    Serial.println("# BLE.begin failed");
  }

  if (MEASURE_VDD) vddMv = readVddMv();
  vddAt = millis();
  nextUs = micros();
}

void loop() {
  BLE.poll();
#if UWB_DEBUG
  if (Serial.available() && Serial.read() == '!') NVIC_SystemReset();
#endif

  if (millis() - vddAt >= 1000) {
    vddAt = millis();
    if (MEASURE_VDD) vddMv = readVddMv();
  }

  if (millis() - uwbStatAt >= UWB_STAT_MS) {
    uwbStatAt = millis();
    printUwbStats();
  }
#if SESSIONS >= 4
  phoneTick();
#endif

  if (!useAccel || !accelOk || (int32_t)(micros() - nextUs) < 0) return;
  nextUs += PERIOD_US;

  uint8_t b[6];
  uint32_t now = micros();
  bool ok = readRegs(REG_OUT_X_L, b, 6);
  uint32_t s = seq++;
  if (!ok) {
    // 읽기 실패 샘플은 보내지 않고 묶음을 끊는다. 수신 쪽에서는 seq 공백으로 보인다.
    nInPkt = 0;
    return;
  }

  if (nInPkt == 0) {
    put32(pkt, s);
    put32(pkt + 4, now);
    pkt[9] = RANGE_G;
  }
  uint8_t *p = pkt + HDR + nInPkt * 6;
  for (int i = 0; i < 3; i++) put16(p + 2 * i, (int16_t)(b[2 * i] | (b[2 * i + 1] << 8)) >> 4);
  nInPkt++;

  if (nInPkt == BATCH) {
    pkt[8] = nInPkt;
    pkt[10] = vddMv;
    pkt[11] = vddMv >> 8;
    pkt[12] = resetReason;
    put32(pkt + 13, bootId);
    if (BLE.connected() && accelChar.subscribed()) accelChar.writeValue(pkt, HDR + nInPkt * 6);
    nInPkt = 0;
  }
}
