# LoRa 동작 원리 조사

Jira: S15P31C101-63

LoRa가 약한 신호를 멀리 보내는 원리, 설정값(SF·BW·CR)이 속도·거리·전송 시간에 주는 영향, 국내 920MHz 대역 규칙을 정리했다.

## 1. 조사 배경

- 현재 계획에서 LoRa는 **필요성 확인** 항목이다(dev `docs/계획서/프로젝트_계획서_스마트요양병원시스템_초안.md` 6.4, 7.5). 앵커 A는 LoRa, 앵커 B는 C33 Wi-Fi로 올려서 수신률·지연·설치 편의를 비교한다.
- 쓰는 이유는 앵커를 병원 전산망에 붙이지 않고 간호스테이션까지 보내는 것이다. 그래서 "벽 몇 장 너머까지, 얼마나 자주, 얼마나 빨리" 보낼 수 있는지가 판단 기준이다.

## 2. 변조: CSS(Chirp Spread Spectrum)

- LoRa는 주파수가 시간에 따라 계속 올라가는 신호(chirp)로 데이터를 보낸다. 한 심볼은 chirp가 어디서 시작하는지(위상 이동)로 SF비트를 담는다.
- 신호를 넓은 대역에 퍼뜨렸다가 받는 쪽에서 다시 모으기 때문에, **잡음보다 약한 신호(SNR이 음수)도 복조**된다. Semtech는 SF12에서 SNR −20dB까지 복조된다고 적고 있다.
- 대신 속도가 매우 느리다. 수백 bps\~수십 kbps 수준이고 짧은 메시지용이다.

## 3. 설정값 3개

| 설정 | 뜻 | 올리면 | 내리면 |
|---|---|---|---|
| SF (Spreading Factor) | 심볼 하나에 쓰는 chip 수 = 2^SF. SX126x는 SF5\~12, SX127x는 SF6\~12 | 멀리 감(감도 약 2.5dB/단계 좋아짐), 전송 시간 2배씩 | 빨라지고 가까워짐 |
| BW (Bandwidth) | 신호가 차지하는 폭. 125/250/500kHz 등 | 빨라짐, 감도 약 3dB 나빠짐(2배마다) | 느려지고 멀리 감 |
| CR (Coding Rate) | 오류 정정 비율 4/5\~4/8 | 잡음에 강해짐, 길어짐 | 짧아짐 |

- 심볼 시간 `Tsym = 2^SF / BW`
- 비트율 `Rb = SF × (BW / 2^SF) × 4/(4+CR)` (CR은 1\~4, 4/5면 1)
- 심볼 시간이 16ms를 넘으면(125kHz에서 SF11·SF12) **LDRO(저속 최적화)**를 켜야 한다. 송수신 양쪽이 같아야 한다.
- SF별 복조 가능 최소 SNR: SF7 −7.5dB, SF8 −10, SF9 −12.5, SF10 −15, SF11 −17.5, SF12 −20dB(Semtech 데이터시트 표 기준).

## 4. 패킷 구조

| 부분 | 길이 | 내용 |
|---|---|---|
| 프리앰블 | 보통 8심볼 + 4.25 | 수신기가 신호를 잡는 구간. 양쪽 길이가 같아야 함 |
| 동기 워드 | 프리앰블 안 | 네트워크 구분. 사설망 0x12, LoRaWAN 공용망 0x34(SX127x 표기). 다르면 서로 무시 |
| 헤더(명시형) | 몇 심볼 | 페이로드 길이, CR, CRC 여부 |
| 페이로드 | 최대 255바이트 | 우리 데이터 |
| CRC | 2바이트 | 오류 검출 |

전송 시간(ToA)은 Semtech 계산식(AN1200.13)으로 구한다.

```
Tpreamble = (프리앰블 + 4.25) × Tsym
페이로드 심볼 = 8 + max(ceil((8·PL − 4·SF + 28 + 16·CRC − 20·IH) / (4·(SF − 2·DE))) × (CR + 4), 0)
ToA = Tpreamble + 페이로드 심볼 × Tsym
(PL 바이트 수, IH 암시형 헤더면 1, DE는 LDRO 켜면 1)
```

## 5. 계산 결과 (프리앰블 8, 명시형 헤더, CRC 켬, CR 4/5)

23바이트는 인기척 계획서 9.4의 바이너리 패킷 크기, 64바이트는 Meshtastic 문자 메시지로 실었을 때의 대략적인 크기(헤더·암호화 포함 가정)다.

| BW | SF | 비트율 | 23B 전송 시간 | 64B 전송 시간 | 최소 SNR |
|---|---|---|---|---|---|
| 125kHz | 7 | 5.5kbps | 62ms | 118ms | −7.5dB |
| 125kHz | 9 | 1.8kbps | 206ms | 390ms | −12.5dB |
| 125kHz | 10 | 0.98kbps | 371ms | 698ms | −15dB |
| 125kHz | 11 | 0.54kbps | 823ms | 1,561ms | −17.5dB |
| 125kHz | 12 | 0.29kbps | 1,483ms | 2,794ms | −20dB |
| 250kHz | 7 | 10.9kbps | 31ms | 59ms | −7.5dB |
| 250kHz | 9 | 3.5kbps | 103ms | 195ms | −12.5dB |
| 250kHz | 11 | 1.07kbps | 371ms | 657ms | −17.5dB |

- 250kHz 비트율은 Meshtastic 공식 표(SHORT_FAST 10.94, MEDIUM_FAST 3.52, LONG_FAST 1.07kbps)와 같다. Meshtastic 기본값 LONG_FAST는 SF11·250kHz·CR 4/5다.
- 모두 계산값이다. 실제로는 재전송·중계·LBT 대기가 더해진다.

## 6. LoRa · LoRaWAN · Meshtastic

| 이름 | 층 | 하는 일 | 우리 해당 |
|---|---|---|---|
| LoRa | 물리층(변조) | 칩이 신호를 만들고 받음. 기기끼리 직접(P2P) 쓸 수 있음 | RadioLib로 직접 제어하면 이것 |
| LoRaWAN | MAC·네트워크 | 기기 → 게이트웨이 → 네트워크 서버(별 모양). 가입·암호화·채널 관리. 기기끼리 중계 없음(별도 Relay 규격 TS011) | 게이트웨이·네트워크 서버가 필요해 우리 규모엔 과함 |
| Meshtastic | 펌웨어(메시) | LoRa 위에서 기기끼리 메시지를 중계. 암호화 채널, 시리얼 모듈, 앱 | 계획서 6.4·7.5의 기본안 |

## 7. 국내 920MHz 대역 규칙

| 항목 | 내용 | 출처 |
|---|---|---|
| 대역 | 917\~923.5MHz, RFID/USN용 비면허 대역. 앞쪽 채널은 고정형 RFID 리더(4W EIRP)가 쓰고, LoRa는 뒤쪽 채널을 씀 | 신고하지 아니하고 개설할 수 있는 무선국용 무선설비 기술기준, 2017 KIEES 논문 |
| 간섭 회피 | 주파수 호핑 또는 송신 전 신호 감지(LBT) 중 하나. 검색된 기준에서 LBT는 송신 전 5ms 이상 수신 | 같은 기술기준 |
| LoRaWAN KR920 | 920.9\~923.3MHz, 최대 EIRP 14dBm, LBT 필수, 듀티 제한 없음. 기본 채널 922.1·922.3·922.5MHz. 최고 데이터율 DR5(SF7·125kHz) | TTN·Actility 표, RadioLib `LoRaWANBands.cpp` |
| Meshtastic KR | `lora.region KR` = 920.0\~923.0MHz, 듀티 100%, 펌웨어 내부 출력 상한 23dBm | Meshtastic 문서, 펌웨어 `RadioInterface.cpp` |

- Meshtastic은 출력 상한이 23dBm이라 기본(0=자동)으로 두면 국내 기준보다 세게 나갈 수 있다. 계획서대로 `lora.tx_power 12`(안테나 2dBi → EIRP 약 14dBm)로 고정한다.
- 922MHz 이하 10dBm, 이상 14dBm이라는 2차 자료(나무위키)가 있으나 고시 원문으로 확인하지 못했다.

## 8. 결론: 우리 설계에 반영할 것

- **앵커 거리값을 그대로 LoRa로 올릴 수 없다.** UWB 계획서는 앵커가 200ms마다(초당 5회) 측정값을 보낸다. SF9·125kHz에서 23B 한 번이 206ms라 초당 5번이면 채널을 100% 넘게 쓴다. LONG_FAST(371ms\~)는 더 안 된다.
- 그래서 LoRa를 쓰면 **경보·상태값·묶음 요약**(예: 낙상·이탈 경보 즉시, 하트비트 30초, 위치 요약 수 초 간격)만 싣고, 실시간 거리 스트림은 Wi-Fi나 시리얼로 보낸다. 이 점을 LoRa 필요성 비교(계획서 7.5.1)의 판단 근거에 넣는다.
- 병원 실내는 벽·층 때문에 SF를 올려야 할 수 있다. SF를 한 단계 올릴 때마다 전송 시간이 2배라, 실측으로 "수신률 90% 이상 나오는 가장 낮은 SF"를 고른다.
- 출력은 12dBm 고정, 지역은 KR, LBT 동작을 지킨다.

## 확인 필요

- [ ] 국내 고시 원문의 920MHz 대 출력 한도와 LBT 세부 조건(감지 시간·임계값)
- [ ] Meshtastic의 송신 전 채널 감지가 국내 LBT 요건과 같은지
- [ ] 간호스테이션까지 벽 2\~3장에서 SF7·9·11별 수신률과 RSSI·SNR
- [ ] Meshtastic 문자 1건의 실제 공중 길이(헤더·암호화 포함 바이트 수)

## 참고

- Semtech LoRa FAQ(SF12 SNR −20dB 복조): https://www.semtech.com/design-support/faq/faq-lora
- Semtech LoRa Modem Design Guide(SF·BW별 감도·전송 시간): https://www.mouser.com/pdfdocs/semtech-lora-modem-design.pdf
- Meshtastic 무선 설정(프리셋별 비트율): https://meshtastic.org/docs/overview/radio-settings/
- Meshtastic 초기 설정(Region KR): https://meshtastic.org/docs/getting-started/initial-config/
- Meshtastic 펌웨어 지역 정의: https://github.com/meshtastic/firmware/blob/master/src/mesh/RadioInterface.cpp
- RadioLib LoRaWAN 지역 대역(KR920): https://github.com/jgromes/RadioLib/blob/master/src/protocols/LoRaWAN/LoRaWANBands.cpp
- TTN 지역 파라미터: https://www.thethingsnetwork.org/docs/lorawan/regional-parameters/
- Actility 지역별 주파수 계획: https://www.actility.com/lorawan-other-frequency-plans/
- 국내 RFID/USN 대역 LoRa 듀티 분석(한국전자파학회 2017): https://www.jkiees.org/archive/view_article?pid=jkiees-28-2-113
