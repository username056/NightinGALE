# 소방 현장 지휘·관제 시스템 사례 조사

Jira: S15P31C101-94

국내외 소방 현장 지휘 체계와 대원 위치추적·관제 제품/연구 사례를 정리하고, 인기척 지휘 대시보드(계획서 13.2 화면 구성, 10.2 대원 상태)에 반영할 항목을 제안한다. 조사일은 2026-10-21이고, 출처로 확인하지 못한 내용은 "(확인 필요)"로 표시했다.

## 1. 국내 현장 지휘 체계

### 1.1 법적 근거와 조직

| 항목 | 내용 | 근거 |
|---|---|---|
| 긴급구조통제단 | 「재난 및 안전관리 기본법」에 근거해 대형 재난 때 재난현장을 총괄·조정하는 기구다. 중앙(소방청)과 시·도, 시·군·구(소방서) 단위로 둔다. | 인천중부소방서 자료, 소방청 입법예고 자료 |
| 통제단 편성 | 중앙통제단 자료에서 대응계획부가 통합지휘·조정, 상황분석·보고, 작전계획 수립, 연락관 소집·파견을 맡는 것으로 확인했다. 그 밖의 부(현장지휘부, 자원지원부 등)의 세부 임무는 원문 조문으로 확인하지 못했다. | 소방청 입법예고 자료(2020) / 나머지 (확인 필요) |
| 현장지휘소 | 지역 통제단 훈련 보도에서 "통제단 가동 → 현장지휘소 설치" 순으로 운영된다. 설치 기준 조문은 확인하지 못했다. | 경북매일 훈련 보도 / 설치 기준 (확인 필요) |
| 하위 규정 | 「긴급구조대응활동 및 현장지휘에 관한 규칙」(행정안전부령)이 표준현장지휘체계(제9조)를 두고, 재난현장 표준작전절차(SOP)는 같은 규칙 제10조에 근거한다. | 법제처 입법예고 신구조문, 교보 학술논문 |

### 1.2 대응단계와 동원령

| 구분 | 내용 (언론 보도 기준) |
|---|---|
| 대응 1단계 | 관할 소방서 인력·장비 전체가 출동한다. |
| 대응 2단계 | 인접 소방서(보도상 5~6곳) 인력·장비를 추가 동원한다. 일부 기사는 "시·도 경계를 넘는 범위"로 설명해 기준 표현이 다르다. (확인 필요) |
| 대응 3단계 | 전국 소방력 동원이 필요할 때 발령하는 최고 단계다. 소방청장 또는 시·도 소방본부장이 지휘한다. |
| 운영 방식 변화 | 2017년 제천 화재 이후 큰 불은 처음부터 높은 단계로 동원한 뒤 낮추는 하향식으로 바뀌었다는 보도가 있다. |
| 동원령(별도 제도) | 다른 시·도 소방력을 지원받는 조치로 1~3호로 나뉜다. 2023-07-27 「국가 소방 동원에 관한 규정」으로 전면 개정돼 소방청장이 통제단 가동과 무관하게 동원령을 발령할 수 있게 됐다는 보도가 있다. 호별 비율 수치는 기사마다 달라 (확인 필요). |

대응단계 공식 정의(훈령 원문)는 국가법령정보센터 접속 장애로 직접 확인하지 못했다. (확인 필요)

### 1.3 SOP와 진입 대원 관리

| 항목 | 확인된 내용 | 상태 |
|---|---|---|
| 재난현장 표준작전절차 | 규칙 제10조 근거의 현장 대응·안전관리 표준지침이다. SOP 번호 체계와 세부 항목은 원문을 확인하지 못했다. | 원문 (확인 필요) |
| 2026년 핵심절차 구호 | 소방청이 2026-08-27 "지·상·전·투"(지휘권 선언, 상황 평가, 전략·전술, 투입 결정)를 확정하고 SOP에 반영, 9월부터 순차 적용한다고 밝혔다. 배경은 안전사고에서 지휘권 선언·상황 평가 누락이 반복된 점이다. | 정책브리핑 재게재 보도 |
| 공기호흡기 사용시간 | 사용 가능 시간 = (충전압력 - 잔압 경보압력) x 용기 용량 / 분당 호흡량 공식이 국내 논문에 제시돼 있다. 같은 논문에서 피험자 5명 평균 소모량은 정지 상태 15.56 L/min이고 작업 강도·개인에 따라 크게 달랐다. | koreascience(2019) |
| 진입·퇴출 통제(진입관리판, 안전점검관) | 국내 공식 절차 문서를 찾지 못했다. 훈련 보도에서 "2인 1조, 장비 점검 후 진입"은 확인된다. | 절차 원문 (확인 필요) |

### 1.4 통신·정보시스템

| 시스템 | 내용 |
|---|---|
| 재난안전통신망(PS-LTE) | 행정안전부가 2021년 3월 전국 구축을 마치고 2021-05-14 개통했다. 경찰·소방·해경 등이 하나의 망으로 소통한다. 보도 기준 사업비 약 1조 4776억 원, 기지국 1만 5447곳, 단말 24만 대. 건물 내부 음영 대응 수준은 (확인 필요). |
| 긴급구조표준시스템 | 119 신고접수 → 소방서·안전센터 출동지령 → 재난상황 관리·통제·종료까지 긴급구조 과정을 정보화한 시스템이다. 현장 진입 대원 개인 단위 관제 기능은 확인하지 못했다. (확인 필요) |
| 차세대 119 통합시스템 | 2026-05 보도: 소방청이 총 2598억 원 규모로 3년간 추진, 2029년 전국 가동 목표. 가까운 인력·장비 자동 배치, 전국 소방 차량·인력 광역 관제, AI 신고 분석, 클라우드 백업을 포함한다. 단위가 차량·인력의 광역 관제이며, 건물 내부 대원 측위는 언급이 없다. |

### 1.5 국내 대원·요구조자 위치 관련 연구

| 연구/사업 | 기술 | 비고 |
|---|---|---|
| 한국소방산업기술원 외, 휴대전화 무선신호 활용 구조 연구(2021, 한국정보통신학회) | 현장 휴대전화 RF 신호로 위치·진입 방향 추정 | 2017 제천 화재의 고립자 위치 확인 지연을 문제로 제기. 우리 잔류자 앱/BLE 접근과 같은 문제의식이다. |
| 휴대전화 신호 + 관성센서로 투입 구조대원 수 산출 연구(koreascience CFKO202132348545243) | RF + 관성센서 | 세부 정확도 (확인 필요) |
| 한국산업기술대, 스마트 소방 디바이스(2020, KIPS) | 대원 위치 추적 + 용기 잔량 실시간 모니터링 | 측위 방식·정확도는 초록에 없음 (확인 필요) |
| PDR + UWB 융합 측위(2018, 한국통신학회지) | PDR + UWB 거리 | 군 작전용. 저자 소속 (확인 필요) |
| KIST, 드론 기반 소방관 항법 | IR-UWB 거리로 PDR 드리프트 보정, 칼만 필터 | 상대 측위 실험 |
| ETRI, 재난현장 인명탐지 레이더(2022) | IR-UWB + FMCW 레이더 | 대원 위치추적이 아니라 요구조자 생체신호 탐지다. 우리 mmWave 레이더 기능과 유사하다. |
| 제주도·과기정통부 긴급재난대응 통합 안전 서비스(2021 착수) | 건물 내 소방관 위치·움직임 실시간 관제 목표 | 측위 방식·결과 (확인 필요) |
| 국토지리정보원 의사위성 실내측위 시연(2023-02) | Pseudolite | 5 m급. 서울소방재난본부 참관. 소방청 과제는 아님 |

소방청·국립소방연구원이 직접 발주한 "현장 대원 실내 위치추적" R&D 과제는 이번 조사에서 확인하지 못했다. (확인 필요, NTIS 검색 권장)

## 2. 해외 (ICS 등)

### 2.1 NIMS/ICS와 Accountability

| 항목 | 내용 | 근거 |
|---|---|---|
| ICS 책임 | 사고지휘관(IC)이 사고 전체의 인원 책임(accountability)을 진다. NFPA 1500, 1561에 accountability 요구사항이 있다. | FIRESCOPE ICS 910 (2025-07판) |
| Passport 시스템 | 대원 이름표(헬멧·Velcro)를 차량별 passport 카드에 붙여 진입 지점·지휘판에 둔다. 진입 구역 내 대원과 외곽 지원 인원을 구분해 추적한다. 계급별 색 구분(지휘관 검정, 대장 빨강, 대원 노랑)을 쓰는 곳도 있다. | Rogers FD SOP 310, Escambia County SOG |
| PAR(Personnel Accountability Report) | 현장 인원·위치·임무를 점호하는 절차다. 대원 실종·고립 보고, 플래시오버·붕괴 같은 급변 상황, 일정 주기(예: 20분 경과마다), 화재 진압 완료 보고 시점에 실시한다. | Mountain Brook FD, Escambia County |
| ePAR | 3M Scott SEMS II Pro + Monitor Pro 소프트웨어에서 IC가 한 번 터치로 PAR 요청을 보낸다. | 3M Q&A 자료 |

### 2.2 Mayday 절차

| 항목 | 내용 | 근거 |
|---|---|---|
| 선언 | 무선 또는 육성으로 "Mayday, Mayday, Mayday"를 보내고, IC가 수신 확인할 때까지 반복한다. | Ann Arbor FD SOP 3.15 |
| 보고 내용 | LUNAR 약어(Location, Unit, Name, ...)로 위치·소속·이름을 전달한다. 나머지 글자(A, R)의 정의는 출처마다 다르다. (확인 필요) | Fire Engineering 기사 |
| 대원 행동 | PASS 경보 작동, 벽 쪽으로 이동, 신속동료구조팀(RIT/RIC) 대기 | KLC Mayday 정책 |
| 신속동료구조팀 | NFPA 1407은 RIC 훈련 표준이다. 인원이 적은 조직에서는 2-in/2-out과 연계된다. | Fire Engineering 기사 |

## 3. 대원 위치추적·관제 사례

### 3.1 POINTER (NASA JPL + DHS S&T)

- 측위: 저주파 코일 전류로 만든 자기준정적(MQS) 장을 사용한다. 건물 자재에 의한 감쇠·반사가 RF보다 적다는 점을 이용한다.
- 구성: 송신기는 건물 밖 소방차 등에 부착하고, 대원이 휴대폰 크기 수신기를 착용한다. 위치 데이터는 건물 밖 노트북으로 보낸다.
- 정확도: 2021 NASA 발표 기준, 3층 8,000 ft²(약 750 m²) 건물(West LA VA)에서 3차원 1 m 미만. 범위는 약 70 m. DHS가 말한 "센티미터 수준"은 공개 시험 결과와 연결되지 않는다.
- 상태: 2022년 상용 버전 공급 계획이 발표됐으나 실제 출시 여부는 (확인 필요).
- 한계: MQS 장은 거리에 따라 빠르게 약해져 범위가 제한된다(2015 목표 40 m, 2021 약 70 m).

### 3.2 WPI Precision Personnel Locator (PPL)

- 배경: 1999년 Worcester 창고 화재로 소방관 6명이 순직한 뒤 WPI가 연구를 시작했다.
- 측위: 무인프라 실내외 RF 측위를 목표로 했다. 착용형 장치가 콘크리트·금속 구조를 투과해 수신기로 신호를 보내고, 3차원 위치와 심박·호흡수를 보고하는 것을 목표로 했다. 세부 신호 방식은 (확인 필요).
- 성과: 시제품이 스미스소니언 항공우주박물관 "Time and Navigation" 전시(2011)에 포함됐다. 2012 워크숍에서 실종 대원 탐색 평균 시간을 절반으로 줄인 시스템을 시연했다고 보도됐다.
- 한계: 상용 제품 정보는 확인하지 못했다.

### 3.3 GLANSER / TRX Systems NEON

- GLANSER(DHS S&T, Honeywell 주관 + TRX, Argon ST): 도플러 레이더 속도계, 관성센서, 900 MHz 거리측정, 기압센서, 900 MHz 메시 통신을 결합했다. 2012 North Las Vegas 시험(20~30분 시나리오)에서 거리측정 없이 약 3 m, 층 판별 95%가 보고됐다(FireRescue1, 2014).
- NEON: GLANSER 성과 기반. 관성센서 + 지도 정보 + RF 제약을 융합하고, 중요 건물에는 사전 설치 앵커로 정밀도를 높인다. NextNav 기압 기반 Z축 데이터로 층 판별을 보강한다. Motorola APX 무전기와 연동된다고 보도됐다.
- 검증: NIST PSIAP 지원(2017~), Arlington County FD 8개월 24시간 현장시험 계획. 수치 정확도와 시험 결과는 공개 자료에서 찾지 못했다. (확인 필요)

### 3.4 MSA LUNAR / FireGrid

- 구성: 휴대형 LUNAR 장치(열화상 + 대원 간 탐색 + 클라우드 연결)와 G1 SCBA, FireGrid 소프트웨어로 이뤄진 Connected Firefighter Platform. 2019년 발표, 2021년 출시 보도.
- 측위: 실내는 FAST(대원 간 거리·방향 탐색)로 분리된 동료를 찾는다. 지휘 화면의 위치는 GPS 기반이라 FireGrid Map View는 "건물 밖에서의 추정 위치"만 보여준다.
- 통신: 셀룰러(FirstNet 지원), LUNAR 간 자체 네트워크. G1과는 Bluetooth.
- 관제 화면: 팀 배정, G1 공기 압력, 추정 잔여시간, 경보 상태, 배터리, man-down(움직임 감지) 경보, 대피 요청.
- 한계: 실내 절대 위치는 지휘 화면에 제공하지 않는다. 타사 SCBA와는 공기 데이터 연동이 안 된다.

### 3.5 3M Scott (Pak-Tracker, SEMS II Pro, Sight)

- Pak-Tracker: PASS 경보가 울리는 SCBA를 찾는 방향 탐지형 송신기·수신기. 수신기 1대가 최대 36대를 감시한다. NFPA 1970(2025판) 적합 Air-Pak에 기본 탑재.
- SEMS II Pro: 선택형 SCBA 텔레메트리. PASS·저압 알림을 중복 네트워크로 전달하고, Monitor Pro 소프트웨어로 ePAR을 지원한다.
- Scott Sight: 면체 내 열화상 디스플레이로, 위치·관제 기능이 아니다.
- 한계: 위치는 "근거리 방향 탐색"이며 지휘 화면 평면도 위 표시는 확인하지 못했다.

### 3.6 Dräger (FireGround, PSS Merlin, Sentinel/Bodyguard 7000)

- Sentinel 7000 / Bodyguard 7000: 용기 압력, 경보까지 남은 시간 표시, 데이터 로깅.
- PSS Merlin 텔레메트리: 위 정보에 무선 신호 상태를 더한다.
- FireGround: 앱은 진입 지점 한 곳의 모든 SCBA 착용자를 감시하고, 웹은 클라우드로 여러 진입 지점·사고를 원격 감시하며 사후 분석을 지원한다. 망·전원 인프라와 무관하게 동작하고 최대 1.5 km 범위라고 홍보한다.
- REGIS 300: 착용자 이름, 시작 압력, 공기량, 진입 시작·종료 시각을 기록하고 시간 초과 시 경보를 내는 진입관리판 제품이다.
- 한계: 대원의 건물 내 위치 표시는 확인하지 못했다.

### 3.7 비교 표

| 사례 | 측위 기술 | 통신 | 관제 화면 핵심 | 정확도(출처 있는 것만) | 한계 |
|---|---|---|---|---|---|
| POINTER | MQS 자기장 | 수신기 → 외부 노트북 | 3D 위치 시각화 | 3D 1 m 미만(750 m², 2021) | 범위 약 70 m, 상용화 (확인 필요) |
| WPI PPL | RF 무인프라 | (확인 필요) | 3D 위치 + 생체신호 목표 | (확인 필요) | 연구 시제품 |
| GLANSER | 관성+도플러+900 MHz 거리+기압 | 900 MHz 메시 | 3D 위치 | 약 3 m, 층 95%(2012) | 연구 과제 |
| TRX NEON | 관성+지도+RF(+앵커, +NextNav Z) | 무전기/셀룰러 | 3D 위치 | (확인 필요) | 공개 정확도 없음 |
| MSA LUNAR/FireGrid | GPS(실외) + 대원 간 FAST | 셀룰러/FirstNet, 자체망 | 팀, 공기압, 잔여시간, 경보, 배터리 | (확인 필요) | 실내 절대위치 미제공 |
| 3M Scott | 방향 탐지(Pak-Tracker) | SEMS II 텔레메트리 | PASS·저압 경보, ePAR | (확인 필요) | 근거리 탐색 위주 |
| Dräger | 위치 기능 확인 못함 | 자체 무선(최대 1.5 km), 클라우드 | 진입 지점별 착용자, 압력, 경보 시간 | 해당 없음 | 위치 없음 |
| 인기척(우리) | UWB 거리(설치 태그·대원 상호) + 서버 삼변측량 | LoRa(Meshtastic) 5초 주기 | 도면 위 대원·잔류자, 상태, 남은 인원 | 미측정 | LoRa 대역폭, 앵커 배치 의존 |

## 4. 결론 (계획서와 맞춤)

관제 제품들이 공통으로 보여주는 정보는 (1) 대원 목록과 팀 배정, (2) 공기 압력·잔여 시간, (3) 경보(PASS/man-down, 저압, 대피), (4) 진입 지점·진입 시각, (5) PAR 응답, (6) 위치(있는 경우)다. 실내 절대 위치를 지휘 화면에 안정적으로 보여주는 상용 제품은 확인하지 못했고, 이 부분이 우리 시스템의 차별점이다. 반면 우리 대시보드에는 공기·경보·점호 계열 정보가 약하다.

1. 넣을 것: 대원별 진입 시각과 경과 시간. SCBA 텔레메트리가 없으므로 공기 잔량 대신 "진입 후 경과 시간"을 표시하고, 기준 시간 초과 시 강조한다. 기준값은 1.3의 공식으로 팀이 정한다(값은 확인 필요).
2. 넣을 것: 진입 출입구 기록. ENTERED 전이 시 어느 설치 태그(출입구) 근처에서 들어갔는지 남긴다. passport·FireGround의 "진입 지점별 관리"에 대응한다.
3. 넣을 것: 긴급 경보 분리. STATIONARY가 일정 시간 넘게 지속되면 man-down 성격의 경보로 승격하고, LINK_LOST와 함께 화면 상단 경보 영역에 고정한다. 일반 상태 변화와 시각적으로 구분한다.
4. 넣을 것: 위치 신뢰도와 최종 갱신 시각. 5초 주기 패킷의 마지막 수신 시각, 삼변측량에 쓴 기준점 수, 추정 오차를 대원 마커 옆에 보여준다. GLANSER처럼 층 판별을 별도 지표로 두고 층 표시를 명확히 한다.
5. 넣을 것: 팀(2인 1조) 묶음 표시. 대원 목록을 조 단위로 묶고, 조원 간 UWB 거리가 벌어지면 경고한다(조원 이탈).
6. 검토: 원클릭 인원 점검(PAR) 요청과 철수(대피) 명령. LoRa 하향 메시지로 단말에 요청을 보내고 응답을 집계한다. Meshtastic 하향 전송 지연·성공률은 시험이 필요하다. (확인 필요)
7. 넣을 것: 이벤트 타임라인(상태 전이, 경보, 확인 완료 처리 이력). Dräger의 사후 분석처럼 훈련·시연 후 복기에 쓴다.
8. 대원 상태(10.2) 조정 제안: 현재 6개 상태는 유지하되, 경보 플래그(STATIONARY 장기화, 경과시간 초과, 조원 이탈)를 상태와 별도 속성으로 둔다. 상태를 늘리면 전이 규칙이 복잡해지므로 상태와 경보를 분리하는 편이 낫다.
9. 뺄 것: 공기 압력 수치, 대원 생체신호, 3D 뷰, 자원 자동 배치. 센서·범위가 없거나 기존 119 시스템 영역이다.
10. 용어: 대응단계(1~3단계)와 통제단 가동 여부를 화면 헤더에 사건 정보로만 표시한다(입력값). 우리 시스템이 지휘 체계를 대체하지 않고 현장지휘소의 보조 화면이라는 점을 계획서에 명시한다.

## 확인 필요

- [ ] 대응 1~3단계 공식 정의(소방청 훈령 원문), 2단계 기준 표현 차이
- [ ] 긴급구조통제단 부서 편성(현장지휘부, 자원지원부 등)과 현장지휘소 설치 기준 조문(재난안전법 시행령, 긴급구조대응활동 및 현장지휘에 관한 규칙)
- [ ] 재난현장 표준작전절차의 SOP 번호와 진입 통제·공기호흡기 잔압 경보 기준
- [ ] 국내 진입관리판·안전점검관 운영 방식(공식 문서)
- [ ] 동원령 1~3호 비율 기준
- [ ] 소방청·국립소방연구원 대원 실내 위치추적 R&D 과제 존재 여부(NTIS)
- [ ] 제주도 긴급재난대응 통합 안전 서비스의 측위 방식과 결과
- [ ] POINTER 상용화 여부, WPI PPL 신호 방식, TRX NEON 정확도 수치
- [ ] Mayday LUNAR 약어의 A, R 정의
- [ ] 진입 경과시간 경고 기준값, STATIONARY 경보 승격 시간
- [ ] Meshtastic 하향 메시지(PAR·철수) 지연과 성공률

## 참고

- 뉴시스, 소방청 최고 대응3단계·동원령 2호 발령(2023-04): https://mobile.newsis.com/view/NISX20230411_0002261883
- 보안뉴스, 국가 소방 동원체계 마련: https://m.boannews.com/html/detail.html?idx=120837
- 서울신문, 제천 이후 최고수위 우선대응(2019-07): https://m.go.seoul.co.kr/news/2019/07/31/20190731018001
- 법제처 입법예고, 긴급구조대응활동 및 현장지휘에 관한 규칙 개정안: https://opinion.lawmaking.go.kr/file/download/7942283/XA33YRGOG8ZXBH4UWBAM
- 인천소방, 긴급구조통제단 관련 자료: https://www.incheon.go.kr/119/NE030401/2065073
- 경북매일, 통제단·현장지휘소 훈련 보도: https://kbmaeil.com/article/20260929500173
- 교보 스콜라, 표준작전절차 교육 유무에 따른 인지도·수행도: https://scholar.kyobobook.co.kr/article/detail/4010037114812
- 다자비(정책브리핑 재게재), 지·상·전·투 핵심절차: https://dazabi.com/insurance_magazine/article.php?id=42668
- koreascience, 공기호흡기 공기소모량 연구(2019): https://koreascience.or.kr/article/JAKO201935236777255.pdf
- 보안뉴스, 재난안전통신망 준공·개통(2021): https://m.boannews.com/html/detail.html?idx=97537
- 서울신문, 재난안전통신망 사업 규모(2020-05): https://m.seoul.co.kr/news/2020/05/21/20200521015003
- 뉴스1, 울산소방 긴급구조표준시스템 구축: https://www.news1.kr/amp/local/ulsan/1741586
- 머니투데이, 차세대 119 통합시스템(2026-05-10): https://www.mt.co.kr/policy/2026/05/10/2026050613263320097
- koreascience, 휴대전화 무선 신호 활용 구조활동 연구(2021): https://koreascience.kr/article/CFKO202121751094212.page
- koreascience, 휴대전화 신호로 구조대원 투입 인원수 산출: https://koreascience.kr/article/CFKO202132348545243.pub?lang=ko
- koreascience, 스마트 소방 디바이스 개발(2020): https://koreascience.kr/article/CFKO202025036339340.page
- 한국통신학회, PDR·UWB 융합 측위(2018): https://journal.kics.or.kr/digital-library/36535
- KIST, 드론 기반 소방관 항법(IR-UWB+관성): https://pubs.kist.re.kr/handle/201004/114694
- 뉴시스, ETRI IR-UWB·FMCW 인명탐지 레이더(2022): https://mobile.newsis.com/view/NISX20220203_0001745422
- 데일리안, 의사위성 실내 5m급 측위(2023): https://www.dailian.co.kr/news/view/1202301/
- FIRESCOPE ICS 910: https://firescope.caloes.ca.gov/ICS%20Documents/ICS%20910.pdf
- Rogers FD SOP 310 Passport Accountability: https://ar-rogers.civicplus.com/DocumentCenter/View/45869/SOP-310---Passport-Accountability-System---2-2026
- Mountain Brook FD, Accountability at Scene: https://www.mtnbrook.org/sites/default/files/fileattachments/fire_department/page/1331/105.06_accountability_at_scene.pdf
- Escambia County, Accountability SOG: https://myescambia.com/docs/default-source/sharepoint-public-safety/fire-rescue/standard-operating-guidelines/3500-030-accountability.pdf
- Ann Arbor FD, Mayday SOP: https://www.a2gov.org/departments/fire/Documents/Standard%20Operating%20Procedures/3.15%20Mayday.pdf
- KLC, Mayday Policy: https://klc.org/UserFiles/2013%20POLICY%20Mayday.docx
- Fire Engineering, RIT Communications: https://www.fireengineering.com/firefighting/rit-communications-activities-and-deployments-at-structural-fires/
- NASA JPL, POINTER(2021): https://www.nasa.gov/centers-and-facilities/jpl/pointer-seeing-through-walls-to-help-locate-firefighters/
- DHS S&T, Responder News Fall 2015: https://www.dhs.gov/science-and-technology/news/2015/11/05/responder-news-fall-2015-project-roundup
- WPI, PPL Smithsonian 전시: https://www.wpi.edu/news/pioneering-wpi-technology-locating-firefighters-inside-buildings-featured-new-exhibit
- Firehouse, Worcester Locator Technology Workshop: https://www.firehouse.com/home/news/10756170/worcester-holds-annual-locator-technology-workshop
- FireRescue1, Firefighter location technology(2014): https://www.firerescue1.com/fire-products/communications/articles/firefighter-location-technology-whats-available-UTxxQfDihaQMVDlW
- Coordinates, TRX NIST funding for NEON: https://mycoordinates.org/trx-awarded-nist-funding-for-neon-personnel-tracker/
- NextNav, TRX partnership: https://nextnav.com/trx-systems-partners-with-nextnav-to-enhance-situational-awareness-for-first-responders/
- MSA, LUNAR 발표(2019): https://news.msasafety.com/2019-04-11-The-Future-of-Firefighting-is-About-to-Change-with-LUNAR,1
- Fire Engineering, MSA Connected Firefighter Platform(2023-05): https://www.fireengineering.com/fdic-coverage/fdic-intl-2023-postscript-msa-enhances-its-connective-firefighter-platform/
- 3M, Pak-Tracker: https://www.3m.com/3M/en_US/p/d/b5005270006/
- 3M, Air-Pak X3 Pro NFPA 1970 Q&A: https://multimedia.3m.com/mws/media/2678291O/3m-scott-air-pak-x3-pro-scba-nfpa-1970-2025-edition-q-a.jpg
- 3M, Scott Sight: https://3m.com/3M/en_US/p/d/b5005218023
- Dräger, FireGround: https://www.draeger.com/en_uk/Products/FireGround
- Dräger, REGIS 300: https://www.draeger.com/en_neeur/Products/REGIS-300
- Fire Engineering, Dräger SCBA Solutions: https://www.fireengineering.com/firefighting-equipment/drager-scba/
