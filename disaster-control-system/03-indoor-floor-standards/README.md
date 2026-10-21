# 실내 층 정보 제도·표준 조사

Jira: S15P31C101-95

미국·유럽·한국의 긴급구조 위치 제도와 IETF/NENA 표준이 층(수직 위치)을 어떻게 요구하고 표현하는지 정리하고, 인기척의 층 데이터 모델과 층 판정 방식 B(층별 설치 태그)에 줄 시사점을 도출한다. 조사일 기준 2026-10, 확인하지 못한 항목은 "(확인 필요)"로 표시했다.

## 1. 미국 FCC E911 (수평·수직 기준, dispatchable location)

### 1.1 규칙 연혁

| 문서 | 번호 | 시점 | 핵심 |
|---|---|---|---|
| Fourth Report and Order | FCC 15-9 (PS Docket 07-114) | 2015-02-03 공개, 2015-04-03 시행(일부 조항 제외) | 실내 위치 요건 신설. 수평 50m 단계, 수직은 기압 데이터 제공 + z축 지표 개발 + CMA별 배치 |
| Fifth Report and Order | FCC 19-124 | 2019-11 | z축 지표 확정: 단말 기준 ±3m, 무선 E911 통화의 80% |
| Sixth Report and Order | FCC 20-98 | 2020-07-16 채택, 07-17 공개 | 전국 배치 기한(2025-04-03) 추가, NEAD 없는 dispatchable location 규정, 층 정보는 보유 시 제공 |
| Sixth FNPRM(제안) | FCC 25-22 | 2025-03-28 공개 | z축을 HAE 외에 AGL로도 제공하도록 제안, 층 추정값 의무화 여부 의견 수렴 |

- 규정 본문은 47 CFR 9.10(i)에 있다(과거 20.18(i)에서 이동).
- 문서 번호 정정: 요청서의 "Sixth Report and Order가 ±3m 채택"은 사실과 다르다. ±3m는 Fifth(FCC 19-124), 전국 기한은 Sixth(FCC 20-98)다.

### 1.2 수평 기준 (47 CFR 9.10(i)(2)(i))

시행일(2015-04-03)부터 기산한다. 전국 사업자 기준이다.

| 기한 | 요건: dispatchable location 또는 x/y 50m 이내 |
|---|---|
| 2년 | 전체 무선 911 통화의 40% |
| 3년 | 50% |
| 5년 | 70% |
| 6년 | 80% |

비전국 사업자는 40%/50%는 같고, 70%/80%는 5·6년 또는 VoLTE 도입 시점 중 늦은 쪽이다.

### 1.3 수직(z축) 기준 (47 CFR 9.10(i)(2)(ii))

| 항목 | 내용 |
|---|---|
| 정확도 지표 | 단말 기준 위·아래 3m 이내(±3m), 무선 E911 통화의 80% |
| 기압 데이터 | 시행 3년 내 모든 사업자가 기압 센서 데이터를 PSAP에 무보정(uncompensated) 상태로 제공 |
| 상위 25 CMA | 2021-04-03까지 dispatchable location 또는 z축 기술 배치 |
| 상위 50 CMA | 2023-04-03까지 |
| 전국 | 2025-04-03까지 전국 사업자 전국 배치(FCC 20-98에서 추가) |
| 비전국 사업자 | 각 기한 +1년(전국 기한은 2026-04-03) |
| 고도 기준면 | HAE(WGS84 타원체 기준 높이)로 전달, 층 정보는 사업자가 보유한 경우 제공 |

- "80%"는 두 가지 의미로 쓰인다. 2019년 지표의 80%는 통화 비율이고, 2015년 규칙의 "z축 기술로 CMA 인구 80% 커버"는 커버리지 비율이다.
- 2021 기한은 AT&T·T-Mobile·Verizon이 지키지 못해 FCC 집행국과 동의 판결(consent decree)을 맺고 각 10만 달러를 냈으며, 기한이 2022-04-03으로 연기됐다. 세 사업자는 2022-06-02에 3m 지표 충족을 인증했다(FCC 25-22 초안 para. 10).
- 2025-04-03 전국 기한 충족 여부를 확인한 공식 자료는 찾지 못했다(확인 필요).

### 1.4 dispatchable location과 NEAD

| 항목 | 내용 |
|---|---|
| 정의 | 검증된 도로 주소 + 호실·층 등 발신자를 찾는 데 필요한 추가 정보(47 CFR 9.10(i)(1)(i)). 2015 규칙 본문은 "floor and room number"를 예로 든다 |
| NEAD | Wi-Fi AP·블루투스 비콘 MAC을 dispatchable location과 연결하려던 국가 DB. 2020-02-14 운영사(NEAD LLC)가 중단을 통보, 데이터 폐기 |
| 대체 | FCC 20-98이 NEAD 없이도 기술적으로 가능하면 dispatchable location을 제공하도록 규정 |
| 실적 | 전국 사업자 실통화 데이터에서 dispatchable location 비율은 약 0.9%(FCC 25-22 초안 para. 42) |

FCC 15-9(para. 107)는 층 정보 제공 경로를 두 가지로 정리했다. (1) 비콘·Wi-Fi AP 같은 고정 인프라에 층 정보를 입력하는 방식, (2) 단말 기압 센서로 고도를 구해 층을 추정하는 방식. 인기척의 방식 B는 (1)에 해당한다.

### 1.5 Kari's Law, RAY BAUM'S Act Section 506, MLTS

| 항목 | 내용 | 시점 |
|---|---|---|
| Kari's Law | MLTS(구내 다회선 전화)에서 접두번호 없이 911 직통, 구내 통보 | 2020-02-16 시행(2020-02-16 이후 제조·판매·설치 시스템 대상) |
| RAY BAUM'S Act Sec. 506 | 911 통화에 dispatchable location 전달 | 규칙(FCC 19-76) 2020-01-06 시행 |
| MLTS 고정 단말 | dispatchable location 자동 제공(47 CFR 9.16(b)(3)(i)) | 2021-01-06 |
| MLTS 비고정 단말 | dispatchable location 또는 대체 위치(9.16(b)(3)(ii)~(iii)) | 2022-01-06 |

- Kari's Law 시행일은 자료에 따라 2020-02-16/17로 다르게 적혀 있다(확인 필요).
- 기업 전화·VoIP는 "건물·층·호" 수준이 법적 요건이고, 이동통신은 좌표(x/y/z)가 대안으로 인정된다는 점이 다르다.

### 1.6 기술 현황

| 기술 | 내용 |
|---|---|
| DBH(device-based hybrid) | GNSS·크라우드소싱 Wi-Fi·센서를 단말에서 결합. 전국 사업자 911 통화 중 DBH 사용률 2017년 17% → 2022년 80% |
| Google Android ELS | Android 대부분 단말 지원. HTTPS 메시지에 고도(타원체·MSL)와 수직 정확도 필드를 선택 항목으로 포함 |
| Apple HELO | iOS 대부분 단말 지원(2015년 도입) |
| 시험 결과 | CTIA 테스트베드 Stage Zb(2021-12~2022-05)에서 ELS와 HELO가 합산해 ±3m·80% 이상 충족. 개별 성능은 비공개 |
| NextNav Pinnacle | 지상 기압 기준국망 + 단말 기압 센서 방식. 2021년 FirstNet ELS에 채택 |
| 기압 방식 한계 | 오차의 주원인은 단말별 센서 편향이며 단말마다 보정이 필요하다(사업자 테스트베드 보고) |

## 2. NG911·IETF 표준의 층 표현

| 표준 | 연도 | 층 관련 내용 |
|---|---|---|
| RFC 4119 (PIDF-LO) | 2005 | 위치 객체 기본 형식. civic(주소형)과 geodetic(좌표형) 위치를 담는다 |
| RFC 4776 (DHCP civic) | 2006-11 | CAtype 27 = FLR "floor", 예시 "4". 값은 UTF-8 문자열이며 형식 제약 없음. BLD(25), UNIT(26), ROOM(28) |
| RFC 5139 | 2008-02 | RFC 4119의 civic 형식을 대체. BLD·UNIT·ROOM·SEAT 등 추가. FLR은 xs:token 문자열 |
| RFC 5491 | 2009-03 | PIDF-LO 사용 지침. 3D 도형 Sphere·Ellipsoid·Prism, 3D는 EPSG 4979(WGS84), 높이 단위 m(EPSG 9001) |
| RFC 6848 | 2013-01 | civic 주소 확장 메커니즘(Pole Number 등). 층 요소 추가는 없음 |
| RFC 7459 | 2015-02 | 불확도·신뢰도 표현. 2D 도형은 수직 불확도가 무한, 3D→2D 변환 시 신뢰도 재계산 |
| NENA-STA-004 (CLDXF-US) | 2014, 개정 004.2-2024 | PIDF-LO 미국 프로파일. Floor 요소 = "구조물·동·호 안의 층(level)을 나타내는 표준화된 식별자" |
| NENA i3 (NENA-STA-010) | (확인 필요) | NG911 아키텍처. 위치는 PIDF-LO로 전달 |
| NENA 3D Location Requirements | 2022-06-10 | 고도→층 변환 지침, altitude/height/elevation 용어 통일, 3D GIS 구축. 정식 표준 아님(요구사항 문서) |

정리하면 IETF/NENA는 층을 숫자가 아니라 문자열 라벨(FLR "4", "B1" 등)로 다루고, 수직 좌표는 별도로 geodetic 3D 도형(WGS84 타원체 기준 높이 + 불확도)으로 표현한다. 라벨과 고도를 잇는 변환은 건물 3D 데이터(GIS)의 몫으로 남겨 두었다.

## 3. 유럽

| 항목 | 내용 |
|---|---|
| 근거 법 | 유럽전자통신규범 Directive (EU) 2018/1972, Art. 109(6): 회원국이 발신자 위치 정확도·신뢰도 기준 설정 |
| AML 의무 | EECC가 2020-12까지 회원국 AML 구현을 요구(EENA). AML 프로토콜은 ETSI TS 103 625(2019-12 최초) |
| 단말 요건 | Delegated Regulation (EU) 2019/320: 스마트폰이 Galileo 호환 GNSS와 Wi-Fi로 위치를 구해 전송. 2022-03-17부터 EU 판매 스마트폰 적용 |
| 위임규정 (EU) 2023/444 | 2022-12-16 채택. Art. 3(3)(a): 이동망 정확도는 m, 신뢰도는 성공률(%). "해당하는 경우 고도 또는 수직 정확도 기준도 m로 표현" |
| 보고 기한 | 회원국 기준 최초 보고 2024-03-05(Art. 8(1)) |
| EENA 권고 | 이동 통화 80%에 대해 50m. 수직 기준 포함을 권고하나 2024-03-05 보고에서 필수는 아님 |
| AML 수직 정보 | ETSI TS 103 625 개정판(v1.2.1)에 수직 위치 선택 필드 추가로 보도됨(확인 필요) |
| 층 정보 | 층 번호를 요구하는 EU 규정은 찾지 못했다. EENA는 PSAP 지도가 대부분 2D라 고층에서 한계가 있다고 지적 |

유럽은 수직 기준을 회원국 선택 사항으로 열어 둔 단계이며, 미국처럼 ±3m·기한 같은 수치를 정하지 않았다.

## 4. 한국

| 항목 | 내용 |
|---|---|
| 사업 | "긴급구조용 지능형 정밀측위 기술개발"(과기정통부·경찰청·소방청, 전문기관 IITP), 2019~2022, 총 201억원 |
| 목표(2019 발표) | 실내외 위치 오차 50m 이하, 2차원 위치를 3차원(높이)까지 고도화, 알뜰폰·자급제폰 연동 표준. 소방청은 건물 무선 인프라를 못 쓸 때 소방 전용 단말로 실내 측위 |
| 층 판별 목표치 | 공개 자료에서 수직 오차·층 판별 성공률 목표 수치는 찾지 못했다(확인 필요) |
| 현장 적용(2026-06) | 과기정통부·소방청이 기지국·Wi-Fi·블루투스·기압 결합 측위를 대전소방본부에 처음 적용. 수평 오차 약 30m → 15m, 건물 내 높이 정보로 층수 파악 가능하다고 발표. 층 정확도 수치는 미공개 |
| 후속 R&D | 2027년 말까지 5G 기지국 거리·방향 + 다중 GNSS로 오차 약 10m 목표 |
| 상세주소 | 도로명주소법 제2조: 공동주택 등의 건축물대장상 동번호·호수 또는 층수. 비공동주택도 신청 또는 직권으로 부여 가능 |
| 동·층·호 개념 | 행정 데이터 설명: 동은 지상 돌출 단위 건물, 층은 천장과 바닥으로 구획된 공간, 호는 한 층에서 물리 경계로 나뉜 공간 |
| 지하층 표기 | "지하1층"/"B1" 중 공식 표기 기준은 찾지 못했다(확인 필요). 지하상가는 시행사마다 층·호 표기가 달라 검색이 어렵다는 연구가 있다 |

한국은 "층을 알려 준다"는 목표와 기압 사용은 확인되지만 미국식 정량 기준(±3m·80%)은 공개 자료에서 확인되지 않는다.

## 5. 비교 표 + 층 표현 방식

### 5.1 제도 비교

| 구분 | 미국 | EU | 한국 |
|---|---|---|---|
| 수평 기준 | 50m, 6년차 80% | 회원국 설정(EENA 권고 50m/80%) | 50m 이하 목표(2019), 실증 15m |
| 수직 기준 | ±3m, 통화 80% | "해당 시" m 단위 기준(선택) | 정량 기준 미확인 |
| 층/주소 | dispatchable location(주소+층+호), MLTS는 의무 | 규정 없음 | 상세주소(동·층·호) 제도 |
| 고도 기준면 | HAE 의무, AGL 제안(2025) | 미규정 | 미확인 |
| 주 기술 | DBH(ELS/HELO), 기압(NextNav) | AML(GNSS+Wi-Fi) | 기지국+Wi-Fi+BT+기압 |
| 실내 인프라 방식 | 비콘/AP에 층 입력(NEAD, 실패) | - | 소방 전용 단말 실내 측위 |

### 5.2 층 표현 방식

| 방식 | 예 | 장점 | 단점 | 사례 |
|---|---|---|---|---|
| 정수 서수(ordinal) | 0=지상 출입층, -1=첫 지하층 | 정렬·비교·인접층 계산 쉬움 | 표시명과 다를 수 있음(1층이 0) | Apple IMDF / OGC 20-094 Level.ordinal |
| 정수 층 번호(국내 관례) | 1, 2, -1(B1), 0 없음 | 현장 표기와 일치 | 0 공백으로 층간 거리 계산 시 보정 필요 | 국내 건물 표기 관례 |
| 문자열 라벨 | "B1", "1F", "M", "R" | 현장 간판 그대로 | 정렬·계산 불가, 표기 불일치 | PIDF-LO FLR, CLDXF Floor, IMDF short_name |
| 고도(m) | HAE 52.3m, AGL 12.1m | 센서·측위와 직접 연결 | 층으로 바꾸려면 건물 층고 데이터 필요 | FCC z축(HAE), RFC 5491 3D 도형 |

- IMDF는 정수 ordinal과 라벨(name/short_name)을 분리하고, 같은 ordinal에 여러 Level을 둘 수 있게 해(겹치지 않는 조건) 중간층·별동을 처리한다. 모델링하지 않은 층은 ordinal을 건너뛸 수 있다.
- 중간층(M, 메자닌)을 직접 다루는 규정은 찾지 못했다. FCC 25-22는 층고를 일정하게(예: 층당 3m) 가정한 추정이 싸지만 부정확하다고 적었다.

## 6. 결론 (계획서와 맞춤)

1. 층 데이터 모델: 현재의 "층 정수"를 유지하되 의미를 정수 서수로 못 박는다. `FloorPlan`에 `floor`(정수, 정렬·판정용)와 `label`(문자열, "B1"/"1F"/"M" 표시용)을 함께 둔다. 이 구조는 IMDF(ordinal + short_name)와 같고, 외부 연동 시 PIDF-LO FLR에는 `label`을 넣으면 된다. 0 사용 여부(IMDF식 0=지상 vs 국내식 1층=1, B1=-1)는 팀이 하나로 정해 문서화한다. 1차 시연은 1개 층이라 어느 쪽이든 영향이 없다.
2. 고도 필드: 지금은 필수가 아니다. 방식 B는 고도를 쓰지 않는다. 다만 기압계 재도입과 외부 표준(FCC HAE/AGL, RFC 5491) 연동을 대비해 `Building`에 층별 기준 높이(선택값, m, 지면 기준 AGL)를 nullable로 두는 정도를 권한다.
3. 층 판정 방식 B의 근거: FCC 15-9가 층 정보 경로로 "고정 인프라에 층을 입력하는 방식"을 명시했고, dispatchable location(건물+층+호)이 z축 좌표보다 우선 목표다. 방식 B는 이 범주에 해당한다. 반대로 미국이 인프라 DB(NEAD)를 구축하지 못해 실패한 점은 "설치 태그를 층마다 배치·유지하는 비용"이 핵심 위험임을 보여 준다. 화재 현장에서는 출입구 설치 태그 수가 제한적이므로 층간 관통 시험 결과와 함께 층당 최소 태그 수를 정해야 한다.
4. 기압계 재도입 판단: 기압 방식은 미국에서 ±3m·80%(대략 1개 층 오차)를 충족한 수준이며, 단말별 센서 편향 보정이 필요하다. FCC도 2025년 시점에 층 추정값 의무화를 보류했다. 따라서 기압계를 주 판정 수단으로 쓰기보다는 (a) 방식 B가 "미상"일 때 보조, (b) 층간 UWB 오판 시 교차 검증 용도로 검토하는 것이 맞다. 같은 층의 설치 태그 기압과의 상대 차를 쓰면 날씨 변화 보정 부담이 줄어든다(구현 시 검증 필요). 재도입 여부는 팀 결정 사항으로 남긴다.
5. 대시보드 표시: 표시에는 `label`을, 정렬에는 `floor`를 쓴다. 층 선택기는 1개 층이면 숨기는 현 설계를 유지한다. 잔류자 층이 "미상"인 상태와 판정 근거(어느 설치 태그, 몇 초 전)를 함께 보여 주는 것이 FCC의 신뢰도·불확도 제공 요구(FCC 20-98)와도 맞다.

## 확인 필요

- [ ] FCC 15-9 채택일(2015-01-29로 알려짐, 원문 미확인)
- [ ] 전국 사업자의 2025-04-03 z축 전국 배치 충족 여부와 비전국 사업자 2026-04-03 결과
- [ ] FCC 25-22(Sixth FNPRM) 이후 최종 규칙 채택 여부(AGL·층 추정값)
- [ ] Kari's Law 시행일 2020-02-16 vs 02-17 표기 차이
- [ ] NENA i3 최신 문서 번호(NENA-STA-010.x)와 CLDXF Floor 요소 예시·지하층 표기 지침
- [ ] ETSI TS 103 625 v1.2.1의 수직 위치 필드 정의
- [ ] 한국 긴급구조 정밀측위 사업의 층 판별·수직 오차 목표치와 대전 실증 결과 수치
- [ ] 국내 상세주소·건축물대장의 지하층 공식 표기("지하1층"/"B1")
- [ ] 팀 결정: 층 정수에 0 사용 여부, 기압계 재도입 여부

## 참고

- eCFR 47 CFR 9.10 (Cornell LII): https://www.law.cornell.edu/cfr/text/47/9.10
- Federal Register, Fourth Report and Order (FCC 15-9), 2015-03-04: https://govinfo.gov/content/pkg/FR-2015-03-04/pdf/2015-04424.pdf
- FCC 20-98 Sixth Report and Order: https://docs.fcc.gov/public/attachments/FCC-20-98A1.pdf
- FCC Fact Sheet, Improving Wireless 911 Caller Location (2025-03-06, Sixth FNPRM 초안): https://docs.fcc.gov/public/attachments/DOC-410028A1.pdf
- TLP, FCC Adopts FNPRM Aimed at Improving 911 Location Accuracy (FCC 25-22): https://www.tlp.law/2025/04/03/fcc-adopts-fnprm-aimed-at-improving-911-location-accuracy/
- Herman & Whiteaker, FCC Adopts E911 Vertical Location Accuracy Metric: https://www.hermanwhiteaker.com/fcc-adopts-e911-vertical-location-accuracy-metric-z-axis/
- FCC 911 Dispatchable Location: https://www.fcc.gov/911-dispatchable-location
- Federal Register, Kari's Law/RAY BAUM'S Act (FCC 19-76), 2019-12-05: https://www.govinfo.gov/content/pkg/FR-2019-12-05/html/2019-20137.htm
- TLP, FCC Announces Compliance Dates for Kari's Law/Ray Baum's Act: https://www.tlp.law/2020/12/08/fcc-announces-compliance-dates-for-karis-law-ray-baums-act-911-dispatchable-location-information/
- NENA Statement on NEAD Decommissioning: https://www.nena.org/news/489735/NENA-Statement-on-NEAD-Decommissioning.htm
- RCR Wireless, Vertical location testing recap of Stage Z: https://www.rcrwireless.com/20211222/network-infrastructure/vertical-location-testing-a-recap-of-stage-z
- Google Android ELS HTTP spec: https://developers.google.com/android/els/reference/http-spec
- RFC 4776: https://www.rfc-editor.org/rfc/rfc4776.html
- RFC 5139: https://www.rfc-editor.org/rfc/rfc5139.html
- RFC 5491: https://www.rfc-editor.org/rfc/rfc5491.html
- RFC 6848: https://www.rfc-editor.org/rfc/rfc6848.html
- RFC 7459: https://www.rfc-editor.org/rfc/rfc7459.html
- NENA KB, CLDXF-US: https://kb.nena.org/wiki/CLDXF_(Civic_Location_Data_Exchange_Format)
- NENA 3D Location Requirements (2022): https://cdn.ymaws.com/www.nena.org/resource/resmgr/standards/nena-req-003.12022_3d_gis_w.pdf
- OGC 20-094 IMDF Level: https://docs.ogc.org/cs/20-094/Level/index.html
- EUR-Lex, Delegated Regulation (EU) 2023/444: https://eur-lex.europa.eu/eli/reg_del/2023/444
- EENA, Where Are We… With Advanced Mobile Location: https://eena.org/blog/where-are-we-with-advanced-mobile-location/
- EENA Recommendation on location criteria (CEPT NaN3): https://cept.org/documents/nan3/79818/nan3-2023-09-009_eena-recommendation-on-location-criteria-v1_0
- ETSI, AML now mandatory for European smartphones: https://www.etsi.org/committee?id=2040
- 외교부 게시 과기정통부 보도자료, 긴급구조용 지능형 정밀측위 기술개발(2019-01-21): https://gbr.mofa.go.kr/gb-ko/brd/m_8393/view.do?seq=1346241
- 헬로디디, 정밀위치측정 대전 첫 실증(2026-06-23): https://www.hellodd.com/news/articleView.html?idxno=112219
- 머니투데이, 과기정통부·소방청 정밀위치측정기술 현장 적용(2026-06-23): https://www.mt.co.kr/tech/2026/06/23/2026062309114193137
- 위키문헌, 도로명주소법: https://ko.wikisource.org/wiki/%EB%8F%84%EB%A1%9C%EB%AA%85%EC%A3%BC%EC%86%8C%EB%B2%95
- 공공데이터포털, 상세주소 부여 현황: https://www.data.go.kr/dcat/metadata/15134513
