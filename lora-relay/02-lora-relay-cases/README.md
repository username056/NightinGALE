# LoRa 중계 통신 사례 조사

Jira: S15P31C101-65

LoRa로 신호를 한 번 더 이어 보내는(중계) 방식과 실제 사례, 건물 실내에서의 수신률 측정 사례를 정리했다.

## 1. 조사 배경

- 간호스테이션 게이트웨이가 앵커 A를 직접 못 받으면(벽·층·거리), 가운데에 노드를 하나 더 두고 이어 보내야 한다.
- 어떤 중계 방식이 있고, 몇 번까지 이어도 되며, 실내에서 어느 정도 거리면 중계 없이 되는지가 판단 기준이다.

## 2. 중계 방식 4가지

| 방식 | 사례 | 중계 방법 | 특징 |
|---|---|---|---|
| 메시(관리형 플러딩) | Meshtastic | 받은 노드가 다시 뿌리되, 먼저 다른 노드가 중계하면 멈춤 | 설정만으로 됨. 홉 제한으로 무한 반복 막음 |
| 메시(자체 프로토콜) | ClusterDuck Protocol | 노드(Duck)끼리 전달, 일부가 꺼져도 우회 | 재난용으로 시작, 오픈소스 |
| 표준 중계 | LoRaWAN Relay(TS011) | 배터리 중계기가 단말 ↔ 게이트웨이 사이를 양방향 전달 | LoRaWAN 망 전제, 지하·실내 깊은 곳용 |
| 모듈 내장 중계 | Ebyte E22 Repeater 모드 | 모듈 펌웨어가 알아서 중계 | 제조사 독자 방식, 다른 기기와 호환 안 됨 |

## 3. Meshtastic 중계 동작

- **홉 제한**: 패킷마다 남은 홉 수가 있고, 중계할 때마다 1씩 줄어 0이면 더 안 뿌린다. 펌웨어 기준 최대 7(`HOP_MAX`), 기본 3(`HOP_RELIABLE`).
- **신호 세기에 따른 대기**: 받은 신호가 약한(SNR이 낮은) 노드일수록 짧게 기다렸다 먼저 중계한다. 멀리 있는 노드가 먼저 뿌려야 범위가 넓어지기 때문이다. 가까운 노드는 그 중계를 듣고 포기한다.
- **역할**: CLIENT는 위 규칙대로, ROUTER는 들은 패킷을 항상 중계한다. 산·옥상처럼 잘 보이는 곳에 고정 설치하는 노드용이다.
- **1:1 메시지는 다음 홉 지정**: 최근 펌웨어는 개인 메시지를 지정된 다음 노드만 중계하고, 그 노드가 안 들리면 마지막 재전송에서 플러딩으로 돌아간다.
- 홉마다 같은 채널에서 다시 송신하므로 **홉이 늘면 공중 점유 시간도 그만큼 늘어난다**.

## 4. 재난·현장 사례

| 사례 | 내용 | 시사점 |
|---|---|---|
| Project OWL / ClusterDuck Protocol | 2017년 허리케인 마리아로 푸에르토리코 통신이 끊긴 뒤 만든 LoRa 메시. 2018년 IBM Call for Code 우승. 태양광 DuckLink 약 30대 설치, 현장 시험에서 약 60대·5개 지역. 지금은 Linux Foundation 프로젝트 | 기반 시설 없이 노드끼리 이어 쓰는 구조가 실제로 운용됐다 |
| 허리케인 헬렌(2024, 미국 노스캐롤라이나) | 기지국 대부분이 멈춘 지역에서 자원봉사자들이 옥상에 Meshtastic 노드를 세웠다는 보고 | 블로그·커뮤니티 기록뿐이라 성능 근거로는 약함 |
| LoRaWAN Relay(TS011-1.0.0, 2022.9) | 금속함 안 계량기, 지하처럼 게이트웨이가 안 닿는 곳을 배터리 중계기로 연결 | 실내 깊은 곳 커버리지 문제를 표준이 따로 다룰 만큼 흔하다 |

## 5. 건물 실내 수신률 측정 사례

| 연구 | 환경 | 결과 |
|---|---|---|
| Duisburg 측정(2018\~2019, 2025 arXiv 비교표 재인용) | 지하층 | 수신률 SF7 62% → SF10·SF12 100%. 페이로드가 크면 낮아짐 |
| 다층 건물 측정(2019, arXiv 1909.03900) | 지하 포함 여러 다층 건물 | 층 차이가 커질수록 수신률 감소, 층간 감쇠·시간 변동 모델 제시 |
| 다동 건물(2021, 2025 arXiv 비교표 재인용) | 여러 동으로 된 건물 | 게이트웨이와 같은 동에서는 거의 100%, 40m 전후부터 손실 시작, 75m 넘으면 급감. 70m 이내 권장 |
| 16층 사무동(PMC) | 중앙 송신기, 같은 층·다른 층 | 페이로드·데이터율·출력에 따른 수신률·왕복 지연 측정 |

병원을 대상으로 한 LoRa 수신률 측정은 찾지 못했다.

## 6. 결론: 우리 설계에 반영할 것

1. **기본은 중계 없이 1홉**(앵커 A → 간호스테이션). 모사 병동은 복도 12m·입원실 4×5m 규모라 위 사례의 "같은 동 70m 이내"보다 훨씬 가깝다.
2. 측정 순서: SF7부터 올려 가며 지점당 100패킷 수신률·RSSI·SNR을 잰다(인기척 측정 절차 재사용). 90% 이상 나오는 가장 낮은 SF를 고른다.
3. 수신률이 부족하면 SF를 먼저 올리고, 그래도 안 되면 **중계 노드 1개를 ROUTER로** 둔다. Meshtastic 홉 제한은 2\~3이면 충분하고, 같은 XIAO ESP32S3 & Wio-SX1262 키트 1개를 더 써야 한다(약 35,750원).
4. 중계를 넣으면 공중 점유가 홉 수만큼 늘어나므로, 경보·상태값만 싣는다는 원칙(01 문서)이 더 중요해진다.
5. 서버는 같은 패킷이 여러 경로로 두 번 올 수 있으므로 순번 기반 중복 제거를 쓴다(device-data-collection/03 문서).

## 확인 필요

- [ ] 모사 공간에서 앵커 A 위치 ↔ 간호스테이션 위치의 SF별 수신률
- [ ] Meshtastic 수신 패킷의 `hops`(남은 홉)·`rxSnr` 값으로 중계 여부 판별이 되는지
- [ ] ROUTER 역할 노드를 넣었을 때 지연 증가량
- [ ] 같은 공간의 Wi-Fi(앵커 B) 경로와 지연·수신률 비교(계획서 7.5.1)

## 참고

- Meshtastic 메시 알고리즘: https://meshtastic.org/docs/overview/mesh-algo/
- Meshtastic 블로그, 관리형 플러딩을 쓰는 이유: https://meshtastic.org/blog/why-meshtastic-uses-managed-flood-routing/
- Meshtastic 블로그, ROUTER_LATE 설명: https://meshtastic.org/blog/demystifying-router-late/
- Meshtastic 펌웨어 홉 정의(MeshTypes.h): https://github.com/meshtastic/firmware/blob/master/src/mesh/MeshTypes.h
- ClusterDuck Protocol: https://github.com/ClusterDuck-Protocol
- IBM Developer, Project OWL: https://developer.ibm.com/callforcode/?p=6618
- Network World, Project OWL 현장 시험: https://www.networkworld.com/article/3564980/project-owl-iot-trying-to-hold-connectivity-together-in-disasters.html
- 헬렌 이후 메시 노드 설치 보고(블로그): https://adrelien.com/the-morning-after-the-hurricane-every-phone-still-worked-none-could-say-anything/
- LoRa Alliance Relay 규격 소개: https://www.iotm2mcouncil.org/iot-library/news/iot-newsdesk/relay-specification-extends-lorawan-coverage/
- 실내 LoRaWAN 경로 손실 비교(2025): https://arxiv.org/pdf/2510.04346
- 다층 건물 LoRa 측정(2019): https://arxiv.org/pdf/1909.03900
- 16층 건물 LoRa 측정: https://pmc.ncbi.nlm.nih.gov/articles/PMC7412434
