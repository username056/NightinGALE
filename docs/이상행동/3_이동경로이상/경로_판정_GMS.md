# 경로 판정: 평소 다니던 경로와 다른 이동을 GMS 로 판정

2026-11-13. 권영호. Jira S15P31C101-474. 코드 `backend/src/main/java/com/ssafy/nightingale/route/`.

## 0. 한 장 요약

- 환자 태그의 **이동 한 번**(멈춤 → 이동 → 멈춤)이 끝나면, 그 환자의 **평소 14일 이동**과 비교해 "평소 다니던 경로와 다른가"를 판정한다.
- **숫자 계산은 코드**가 한다(평소 목적지, 처음 지나는 칸 수, 되돌아선 횟수 등). **GMS(LLM)는 "이 차이가 의미 있는가"만** 판단한다.
- GMS 에는 계산한 사실, 지나간 칸 순서, 비슷한 과거 이동, 구역 설명, 간호사 평가, **지도 그림**을 준다.
- 결과는 `route_judgment` 에 남고 조회 API 로 본다. **경보를 만들지 않는다.** 진단명을 붙이지 않는다.
- "평소와 다름"은 **문헌 기준이 있는 판정이 아니라 AI 추정**이다. 하루 지표의 문헌 규칙 판정(`behavior`)과 따로 저장·표시한다(5절).
- 기존 코드는 바꾸지 않았다. 새 패키지·새 마이그레이션(V18)·테스트·문서만 추가했다(8절).

## 1. 흐름

```
position_log (behavior.PositionLogWriter 가 쌓는다. 읽기만 한다)
   └─ RouteScanner (전용 스레드, 10초마다)
        ├─ 새 위치가 있는 태그의 위치를 읽어 이동으로 자른다 → route_trip
        └─ 끝난 지 24시간 안이고 판정이 없는 이동을 한 바퀴에 3개까지 판정 → route_judgment
             1) 사실 계산 (RouteFactsCalculator)
             2) 평소 기록이 3일 미만 → learning (끝)
             3) 평소 경로와 같음 → routine (끝, GMS 를 부르지 않음)
             4) 지도 그림 생성 (RouteMapRenderer)
             5) GMS 에 3번 묻고 과반으로 결정 (GmsRouteJudge) → same / different
```

| 단계 | 하는 일 | 누가 |
|---|---|---|
| 이동 자르기 | 위치 사이 간격이 5초를 넘으면 끊는다. 위치 이력은 움직일 때 1초, 멈추면 10초 간격으로 남기 때문 | 코드 |
| 칸으로 바꾸기 | 좌표를 1 m 격자 칸 `"x,y"` 로 바꾼다. 지금 칸에서 0.2 m 넘게 벗어나야 다음 칸(경계 흔들림 방지) | 코드 |
| 사실 계산 | 2절 | 코드 |
| 걸러 보내기 | 처음 지나는 칸·되돌아섬·다시 들어온 칸이 없고, 같은 시간대에 같은 출발·도착 이동이 평소에 있으면 routine | 코드 |
| 판정 | "다른가, 어떤 종류인가, 어디서부터인가" | GMS |
| 검증 | GMS 가 댄 근거가 계산한 사실 이름인지 확인. 형식이 틀린 응답은 세지 않음. 과반 결정 | 코드 |

## 2. 코드가 계산하는 사실

| 이름 | 뜻 |
|---|---|
| `usualDestinations` | 같은 출발 지점(2칸 이내)에서 평소 간 도착 구역과 이동 수·날 수 |
| `sameOdTrips`, `sameOdDays` | 출발·도착 지점이 이번과 같은 평소 이동 수·날 수 |
| `sameOdDaysInSlot` | 그중 같은 시간대(주간/야간)인 날 수 |
| `usualLengthM` | 출발·도착이 같은 평소 이동 길이의 중앙값 |
| `newCells`, `newCellList` | 평소 어떤 이동도 지나지 않은 칸(이웃 칸까지 지난 것으로 침) |
| `reversals` | 되돌아선 횟수(1 m 이상 간 뒤 150도 넘게 방향을 바꿈) |
| `revisits` | 지나간 칸을 떠났다가 다시 들어온 횟수 |
| `daysObserved` | 평소 기록에 이동이 있는 날 수 |

- 평소 기록은 그 태그의 직전 14일 이동이다(하루 지표의 기준선 창과 같은 길이).
- **"다름"으로 판정된 이동은 평소 기록에서 뺀다.** 한 번 다르게 간 길이 평소에 섞이지 않게 하기 위해서다. 간호사가 그 판정을 `wrong`·`usual` 로 평가하면 다시 넣는다.
- 주간/야간은 병동 배치 설정의 야간 시간(기본 22:00~06:00)으로 나눈다.

## 3. GMS 에 주는 것과 받는 것

**주는 것** (환자 이름·ID 는 보내지 않는다)

```json
{"trip":{"start":"03:12","slot":"night","durationS":40,"lengthM":27.6,
         "zoneSeq":["room-101","corridor","lounge","stairs"],"cells":["9,3","10,3","..."]},
 "facts":{"usualDestinations":[{"zone":"toilet","trips":53,"days":14}],
          "sameOdDays":0,"sameOdDaysInSlot":0,"newCells":4,"reversals":0,"revisits":0,"daysObserved":14},
 "patient":{"homeZone":"room-101"},
 "zones":[{"id":"stairs","name":"비상계단","kind":"exit","restricted":true,"xCells":[-5,-1],"yCells":[0,5]}],
 "similarPastTrips":[{"day":"11-12","start":"02:31","toZone":"toilet","lengthM":17.8,"cells":["..."]}],
 "nurseNotes":[{"label":"usual","note":"오후 휴게실 산책은 평소 일과","trip":"14:05 day room-101 → lounge, different/new_destination"}],
 "hasImage":true}
```

- 지도 그림(PNG): 병동 지도에 평소 이동은 회색, 이번 이동은 빨간색, 출발은 초록 원(S), 도착은 빨간 네모(E). 구역 이름은 영문 ID 로 적는다(서버 이미지에 한글 글꼴이 없어 점 글꼴로 직접 찍는다).
- 위험 구역(`restricted`)은 이탈 접근 경보(`approach`)와 같은 설정을 쓴다.

**받는 것**

```json
{"different":true,"type":"NEW_DESTINATION","where":"복도 서쪽 끝에서 비상계단 쪽으로",
 "evidence":["newCells","usualDestinations","slot"],"note":"밤에 평소 가지 않던 비상계단 쪽으로 이동함"}
```

| type | 뜻 |
|---|---|
| NEW_DESTINATION | 평소 가지 않던 곳에 도착 |
| DETOUR | 평소 가던 곳에 갔지만 뚜렷이 다른 길로 돌아감 |
| BACK_AND_FORTH | 가다가 되돌아오기를 반복 |
| UNUSUAL_TIME | 길은 같지만 평소 그 시간대에 하지 않던 이동 |
| DIRECTION_CHANGE | 가던 방향에서 중간에 틀어짐 |

## 4. LLM 기술을 쓴 곳

| 기술 | 어디 |
|---|---|
| 단계적 호출 | 평소 경로와 같은 이동은 코드가 걸러 GMS 를 부르지 않는다 |
| 계산과 판단의 분리 | 숫자는 코드가 세고 GMS 는 판단만 한다. LLM 이 숫자를 직접 다루면 정확도가 낮다는 보고(PHIA, Nature Communications 2026: 직접 계산 22 %, 코드로 계산 84 %)를 따랐다 |
| 검색(RAG 의 검색 부분) | 같은 출발 지점의 비슷한 과거 이동 5개를 골라 준다(벡터 DB 없이 코드로 고른다) |
| 이미지 입력 | 지도 그림을 같이 보낸다. GMS 가 거절하면(4xx) 그 뒤로는 글만 보낸다 |
| 구조화 출력 | 프롬프트에 JSON 형식을 적고 코드로 파싱·검증한다(차팅과 같은 방식. GMS 의 response_format 지원이 확인되지 않음) |
| 다수결 | 한 이동에 3번 묻고 과반으로 정한다. GMS 추론형 모델은 temperature 를 바꿀 수 없다 |
| 가드레일 | 근거 이름 대조, 종류는 다섯 가지만, 문구에 진단명이 섞이면 버리고 기본 문구 |
| 환자별 예시(메모리) | 간호사 평가(`correct`/`wrong`/`usual`)와 메모를 같은 환자의 다음 판정에 넣는다 |

도구 호출(에이전트 루프)은 넣지 않았다. GMS 가 도구 호출을 지원하는지 확인되지 않았고, 필요한 자료를 처음부터 다 주는 쪽이 호출 수가 적다.

## 5. 근거와 한계

- **이 판정에는 문헌 기준값이 없다.** "평소 경로에서 얼마나 벗어나면 이상인가"를 정한 임상 연구를 찾지 못했다. 그래서 결과를 `different`(AI 추정)로만 남기고, 주의/변화 같은 수준을 매기지 않는다. 하루 지표의 문헌 규칙 판정(`behavior_finding`)과 테이블을 따로 둔다.
- LLM 이 이동 경로를 판정하는 연구는 초기 단계다.
  - Zhang 외 2023(arXiv, 심사 전): LLM 에 개인의 과거 이동 이력을 주고 이상 점수를 받음. 결과 수치는 확인하지 못함.
  - Zhou·Yu 2025(ICLR, 합성 자료): LLM 은 단순한 이상은 알아보지만 미묘한 실제 이상을 알아본다는 증거는 없음. 숫자열보다 그림으로 줄 때 나음.
  - 경로 그림을 LLM 에 주어 판정한 연구는 찾지 못함.
- 그래서 **이 기능의 실제 근거는 우리 시험 결과**여야 한다(7절). 지금은 시연 데이터로 흐름만 확인했다.
- 이동이 끝난 뒤에 판정한다(끝나고 15초 + 스캔 10초 + GMS 응답). 이동 중 위험은 위험 구역 경보가 맡는다.
- 평소와 다른 길이 전부 문제는 아니다(면회, 산책). 간호사 평가로 줄여 간다.
- 좌표가 정확한 범위에서만 의미가 있다. 지금 앵커 배치로는 221호 영역 밖의 좌표가 부정확하다.

## 6. 테이블·API·설정

- `route_trip`: 이동 한 번(태그, 환자, 시각, 주간/야간, 출발·도착 구역, 칸 순서, 점). 유니크 `(device_id, started_at)`.
- `route_judgment`: 이동당 1건. `status` = learning / routine / same / different / skipped / failed. 계산한 사실(`facts`), 종류, 문구, 표 수, 간호사 평가.

| API | 내용 |
|---|---|
| `GET /api/patients/{id}/routes?days=1&onlyDifferent=false` | 이동과 판정, 최근 순 |
| `GET /api/patients/{id}/routes/{tripId}/map` | 지도 그림(PNG) |
| `POST /api/patients/{id}/routes/{tripId}/label` | 간호사 평가 `{"label":"correct|wrong|usual","note":"..."}` |

설정은 `RouteProperties`(`nightingale.route.*`)의 기본값이고 application.yaml 은 건드리지 않았다. 바꿀 때는 환경 변수.

| 값 | 기본 | 뜻 |
|---|---|---|
| `enabled` | true | 끄면 이동을 만들지도 판정하지도 않음 |
| `llm-enabled` | true | 끄면 GMS 를 부르지 않음(평소와 다른 이동은 skipped) |
| `votes` | 3 | 한 이동에 묻는 횟수 |
| `judge-lookback` | 24h | 이보다 오래전에 끝난 이동은 판정하지 않고 평소 기록으로만 씀 |
| `max-judgments-per-scan` | 3 | 한 바퀴에 판정하는 이동 수 |
| `max-llm-trips-per-day` | 20 | 태그 하나에 하루 동안 GMS 로 판정하는 이동 수 |
| `include-replay` | true | 재생·시연 위치도 이동으로 만듦 |

이동을 자르는 값(간격 5초, 최소 길이 3 m, 칸 1 m 등)은 측정 처리 설정이다. 판정 기준이 아니다.

## 7. 확인한 것과 남은 것

| 항목 | 상태 |
|---|---|
| 이동 자르기·사실 계산·응답 파싱·과반 결정·그림 생성 | 단위 테스트 통과(로컬) |
| 시연 데이터로 흐름 확인(평소대로 → routine, 옆 병실·왔다 갔다·비상계단 → GMS 로 감) | 단위 테스트 통과(로컬) |
| DB 저장·스캐너·조회 API | 통합 테스트 작성. Docker 가 필요해 CI 에서 돈다 |
| 실제 GMS 호출 | 미확인. 로컬에 GMS 키가 없다. `GmsRouteSmokeTest`(GMS_SMOKE=true) 또는 서버에서 시연 데이터로 확인 |
| GMS 이미지 입력 지원 | 미확인. 거절되면 자동으로 글만 보낸다 |
| 서버 이미지에서 그림 생성 | 미확인. 실패하면 자동으로 글만 보낸다 |
| 정확도 | 미확인. 정상 이동과 벗어난 이동을 여러 개 만들어 맞힌 비율·잘못 짚은 비율을 재야 한다. 단순 규칙("처음 지나는 칸이 있으면 다름")과도 비교한다 |

시연 데이터 넣는 법은 `backend/tools/route_demo/README.md`.

## 8. 기존 코드와의 관계

- 수정한 기존 파일: 없음.
- 읽기만 하는 것: `position_log`(SQL), `ward.LayoutService`, `device.DeviceService`, `ward.WardService`, `patient.PatientLinkService`, `emr.EmrPatientService`, `approach.ApproachProperties`.
- 공용 `@Scheduled` 스레드를 쓰지 않는다. 위치 이력 저장·위험 구역 감시(1초 주기)가 GMS 응답 대기로 밀리지 않게 전용 스레드를 둔다.
- 새 테이블은 장치가 지워지면 같이 지워진다(다른 테이블의 정리를 막지 않는다).
- 오류 코드를 새로 만들지 않았다(공통 오류 목록이 기존 파일). 없는 이동은 400 `COMMON_INVALID_REQUEST` 와 설명으로 알린다.
