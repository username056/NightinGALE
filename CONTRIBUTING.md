# 협업 규칙

7인 팀이 Jira와 GitLab을 같은 방식으로 쓰기 위한 규칙입니다. Jira는 작업 관리 기준이고, GitLab은 소스 코드와 MR을 관리합니다.

| 항목 | 값 |
|---|---|
| Jira 프로젝트 키 | S15P31C101 |
| Jira 보드 | https://ssafy.atlassian.net/jira/software/c/projects/S15P31C101/boards/16647 |
| GitLab 저장소 | https://lab.ssafy.com/s15-final/S15P31C101 |
| 프로젝트 계획서 | docs/제출서류/15기_2학기_자율프로젝트_계획서_광주_1반_C101.docx |

## 1. 기본 원칙

- master와 dev에는 직접 push하지 않고 MR로 반영합니다.
- 작업은 Jira 이슈 단위로 브랜치를 만듭니다. 작은 수정은 한 브랜치에서 여러 이슈를 처리해도 됩니다.
- MR은 다른 팀원 1명이 확인한 뒤 병합합니다. 급하면 병합 후 알려도 됩니다.
- GitLab Issues는 사용하지 않습니다.
- Jira 이슈는 4-1절 규칙에 맞춰 만듭니다.

## 2. 브랜치

| 브랜치 | 역할 |
|---|---|
| master | 시연·배포 가능한 안정 버전. 시연 전 dev에서 병합하고 태그를 남깁니다(v0.1.0, v0.2.0, v1.0.0). |
| dev | 모든 작업을 통합하는 기본 브랜치. |
| feature/* | 기능 구현. dev에서 만들고 dev로 병합합니다. |
| fix/* | 문제 수정. dev에서 만들고 dev로 병합합니다. |
| docs/* | 문서 작성. dev에서 만들고 dev로 병합합니다. |
| hotfix/* | master에서 발견한 긴급 문제. master에서 만들고 master와 dev에 모두 병합합니다. |

병합된 임시 브랜치는 삭제합니다.

## 3. 브랜치 이름

```
<type>/<JIRA-KEY>-<area>-<short-description>
```

- 영문 소문자와 하이픈(-)을 사용합니다. Jira 키는 대문자를 유지합니다.
- area는 아래 중 하나를 씁니다.

```
embedded   아두이노 (UWB, mmWave, LoRa, BLE 센서)
hw         배선, 전원, 조립, 케이스
android    스마트폰 앱
backend    서버
frontend   관제 대시보드
ai         AI 모델 (세부 내용 미정)
data       측정 데이터
infra      배포, 서버 설정
docs       문서
```

예시:

```
feature/S15P31C101-12-embedded-uwb-ranging
feature/S15P31C101-18-embedded-mmwave-breath-parser
feature/S15P31C101-23-android-uwb-responder
feature/S15P31C101-25-frontend-floor-map
fix/S15P31C101-27-embedded-lora-relay-loss
docs/S15P31C101-8-docs-ble-packet-spec
```

## 4. 작업 흐름

```
git switch dev
git pull origin dev
git switch -c feature/S15P31C101-12-embedded-uwb-ranging
# 작업 후
git push -u origin feature/S15P31C101-12-embedded-uwb-ranging
```

작업을 시작하면 Jira 이슈를 진행 중으로, MR이 병합되면 완료로 바꿉니다.

## 4-1. Jira 이슈 작성

### 계층

| 단계 | 기준 | 담당자 | 스토리 포인트 |
|---|---|---|---|
| 에픽 | 도메인(서비스나 페이지) 하나. 예: 병동 대시보드, 간호사 앱, 간호 차팅, Mock EMR, 위치 추정, 낙상 감지 | 도메인 대표 1명 | 넣지 않음 |
| 스토리 | 에픽 안에서 시연·사용자에게 보이는 기능 묶음. 영역은 하나만 담고, 설명에 완료 기준을 적습니다 | 대표 1명 | 넣지 않음 |
| 하위 작업 | 스토리를 이루는 실제 개발 단위 | **필수** | **필수** |
| 작업(Task) | 스토리로 묶기 어려운 단독 작업(조사, 문서, 설정) | **필수** | **필수** |

- 에픽은 도메인당 하나입니다. FE·BE·Android 등 여러 영역이 함께 만드는 도메인도 에픽을 나누지 않고, 영역은 스토리·작업에서 나눕니다.
- 에픽 담당자는 도메인 대표 1명입니다. 실제 작업자와 시간은 하위 작업·작업의 담당자와 포인트로 봅니다.
- 기획·설계·개발처럼 단계로 에픽을 만들지 않습니다. 설계·조사도 해당 도메인 에픽의 작업으로 넣습니다.
- 개발 내용은 `에픽 → 스토리 → 하위 작업` 또는 `에픽 → 작업` 중 하나로 넣습니다. 에픽 없는 작업은 만들지 않습니다.

### 스토리 포인트

- 1포인트 = 작업 1시간입니다. 개인 용량은 주 40포인트(5일 × 8시간)입니다.
- 하위 작업과 작업에만 넣습니다. 스토리·에픽에 넣으면 같은 시간이 두 번 합산됩니다.
- 스프린트에 넣는 하위 작업·작업의 포인트 합이 개인별 40을 넘지 않게 합니다.

### 제목

| 단계 | 형식 | 예 |
|---|---|---|
| 에픽 | `도메인 이름` | 병동 대시보드 |
| 스토리·작업 | `[영역] 결과 중심 요약` | [FE] 초안 패널·미처리 목록 |
| 하위 작업 | `<스토리 약어>-<번호> 요약` (태그 없음) | EMR-01 Mock EMR 시드·환자 명단 API |

영역 태그는 브랜치 area와 같은 목록을 씁니다.

| 태그 | 브랜치 area |
|---|---|
| [HW] | hw |
| [Embedded] | embedded |
| [Android] | android |
| [BE] | backend |
| [FE] | frontend |
| [AI] | ai |
| [Data] | data |
| [Infra] | infra |
| [Docs] | docs |

하위 작업 약어는 스토리마다 정하고 스토리 설명 첫 줄에 적습니다. 같은 에픽 안에서 겹치지 않게 합니다.

### 라벨

- 여러 도메인에 걸친 기능은 라벨로 묶습니다: `차팅`, `낙상`, `위치`, `이탈`
- 이전 주제(인기척) 이슈는 `인기척` 라벨을 붙이고 현재 에픽에서 뺍니다.

### 상태

- 작업을 시작하면 진행 중, MR이 병합되면 완료로 바꿉니다(4절).
- 다른 팀원 작업을 기다리는 이슈는 이슈 링크 "is blocked by"로 표시합니다.

## 5. 커밋 메시지

```
<type>(<area>): <summary> [JIRA-KEY]
```

| type | 용도 |
|---|---|
| feat | 기능 추가 |
| fix | 문제 수정 |
| docs | 문서 |
| refactor | 기능 변경 없는 구조 개선 |
| chore | 환경·설정 변경 |

예시:

```
feat(embedded): Stella 태그 양방향 거리 측정 추가 [S15P31C101-12]
feat(android): 백그라운드에서 UWB 세션 응답 [S15P31C101-23]
fix(embedded): CRC 오류 시 LoRa 중계 재시도 [S15P31C101-27]
docs(docs): BLE 패킷 필드 정의 [S15P31C101-8]
```

API 키, GMS 키, 서버 비밀번호는 commit하지 않습니다.

## 6. Merge Request

- 제목: `[JIRA-KEY] 작업 요약`
- 설명에 변경 이유와 확인 방법을 적습니다. 동작 확인 자료(시리얼 로그, 화면 녹화, 캡처)가 있으면 첨부합니다.
- 대상: feature/fix/docs → dev, hotfix → master와 dev
- MR을 올리면 CI가 바뀐 폴더를 검사합니다(backend `./gradlew build`, frontend lint·format·test·build). 실패하면 MR 화면의 파이프라인에서 job 로그를 보고 고친 뒤 병합합니다.
- dev에 병합되면 공용 서버에 자동으로 배포됩니다(`infra/README.md` 3단계). 배포가 실패하면 MM 배포 알림 채널에서 병합한 사람을 @멘션합니다. 멘션을 받으면 파이프라인 링크에서 실패한 job 로그를 확인합니다.
- 병합 시 Squash와 Delete source branch를 선택합니다.

## 7. 저장소 구조 (dev)

```
├── docs/          문서. 제출서류/ 계획서/ 부품/ 이전주제_인기척/ (docs/README.md 참고)
├── embedded/      아두이노 코드 (UWB, mmWave, LoRa, BLE 센서)
├── hardware/      핀맵, 배선도, 부품 목록, 케이스 설계 파일
├── android/       스마트폰 앱
├── backend/       서버
├── frontend/      관제 대시보드
├── ai/            AI 모델 (세부 내용 미정)
├── data/          측정 데이터 (10MB 이하 샘플)
├── infra/         서버 설정·배포 (서버 세팅 스크립트, Nginx, 운영 compose. infra/README.md 참고)
├── README.md
├── CONTRIBUTING.md
└── .gitignore
```

새 폴더가 필요하면 팀 채널에 알리고 추가합니다.

## 8. 대용량 파일

- 센서 측정 원시 로그, 녹화 영상, 학습 데이터셋, 모델 가중치는 저장소에 넣지 않고 공유 스토리지에 둡니다. 경로와 수집 조건만 docs/에 적습니다.
- 10MB 이하 샘플 데이터는 data/에 넣어도 됩니다.
- Android의 build/와 .gradle/, node_modules/, __pycache__/, 가상환경, 임베디드 빌드 폴더는 .gitignore에 포함합니다.

## 9. Jira 연동 설정 (선택)

연동하면 커밋·MR에 적은 Jira 키가 이슈에 자동으로 댓글·링크로 남고, GitLab에서 Jira 키를 클릭해 이슈로 이동할 수 있습니다. 필수는 아니며, 한 명이 한 번만 설정하면 됩니다.

SSAFY GitLab(lab.ssafy.com)은 자체 서버라 gitlab.com용 "GitLab for Jira Cloud" 앱은 쓸 수 없습니다. 대신 GitLab 프로젝트 쪽 통합 설정을 씁니다.

1. Jira 계정으로 https://id.atlassian.com/manage-profile/security/api-tokens 에서 API 토큰을 만들어 복사합니다.
2. GitLab 저장소 → 설정(Settings) → 통합(Integrations) → **Jira issues**를 엽니다.
3. 다음을 입력하고 저장합니다.
   - Web URL: `https://ssafy.atlassian.net`
   - 이메일: Jira 로그인 이메일
   - API 토큰: 1번에서 만든 토큰
   - 트리거: Commit, Merge request 체크
   - Jira issue 보기를 켜려면 프로젝트 키 S15P31C101 입력
4. 테스트 설정(Test settings)으로 연결을 확인합니다.
5. 이후 커밋 메시지나 MR 제목에 S15P31C101-12 같은 키가 있으면 해당 이슈에 링크가 남습니다.

참고: 커밋이나 MR 설명에 `Closes S15P31C101-12`, `Fixes ...` 같은 문구를 쓰면 설정에 따라 이슈가 자동으로 완료로 바뀔 수 있습니다. 상태는 직접 바꾸는 편이 안전합니다.
