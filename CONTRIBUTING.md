# 협업 규칙

7인 팀이 Jira와 GitLab을 같은 방식으로 쓰기 위한 규칙입니다. Jira는 작업 관리 기준이고, GitLab은 소스 코드와 MR을 관리합니다.

| 항목 | 값 |
|---|---|
| Jira 프로젝트 키 | S15P31C101 |
| Jira 보드 | https://ssafy.atlassian.net/jira/software/c/projects/S15P31C101/boards/16647 |
| GitLab 저장소 | https://lab.ssafy.com/s15-final/S15P31C101 |
| 프로젝트 계획서 | docs/15기_2학기_자율프로젝트_계획서_광주_1반_C101.docx |

## 1. 기본 원칙

- master와 dev에는 직접 push하지 않고 MR로 반영합니다.
- 작업은 Jira 이슈 단위로 브랜치를 만듭니다. 작은 수정은 한 브랜치에서 여러 이슈를 처리해도 됩니다.
- MR은 다른 팀원 1명이 확인한 뒤 병합합니다. 급하면 병합 후 알려도 됩니다.
- GitLab Issues는 사용하지 않습니다.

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
backend    관제 서버
frontend   관제 대시보드
ai         AI 모델 (세부 내용 미정)
data       측정 데이터 수집·라벨링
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
feat(embedded): add two-way ranging with stella tag [S15P31C101-12]
feat(android): respond to uwb session in background [S15P31C101-23]
fix(embedded): retry lora relay on crc error [S15P31C101-27]
docs(docs): define ble packet fields [S15P31C101-8]
```

API 키, GMS 키, 서버 비밀번호는 commit하지 않습니다.

## 6. Merge Request

- 제목: `[JIRA-KEY] 작업 요약`
- 설명에 변경 이유와 확인 방법을 적습니다. 동작 확인 자료(시리얼 로그, 화면 녹화, 캡처)가 있으면 첨부합니다.
- 대상: feature/fix/docs → dev, hotfix → master와 dev
- 병합 시 Squash와 Delete source branch를 선택합니다.

## 7. 저장소 구조 (dev)

```
├── docs/          명세, 인터페이스 규격(BLE 패킷·LoRa 프레임·API), 회의록, 보고서
├── embedded/      아두이노 코드 (UWB, mmWave, LoRa, BLE 센서)
├── hardware/      핀맵, 배선도, 부품 목록, 케이스 설계 파일
├── android/       스마트폰 앱
├── backend/       관제 서버
├── frontend/      관제 대시보드
├── ai/            AI 모델 (세부 내용 미정)
├── data/          10MB 이하 샘플 측정 데이터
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
