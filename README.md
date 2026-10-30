# study 브랜치

기술 조사·학습 자료를 모아 두는 브랜치입니다. 코드는 두지 않고 README(마크다운)로 정리합니다.

> dev·master와 이력이 연결되지 않은 독립 브랜치(orphan)입니다. dev로 MR을 만들거나 병합하지 않습니다.

## 1. 목록

| 폴더 | 주제 | Jira | 작성자 |
|---|---|---|---|
| [device-data-collection](device-data-collection/README.md) | 장치 데이터 수집 방식 (LoRa 게이트웨이 연결, 프로토콜, 중복·누락 처리, 위치·시계열 저장) | S15P31C101-80 | 오명헌 |
| [uwb-ranging](uwb-ranging/README.md) | UWB 거리 측정 (동작 원리, 모듈 공식 문서, 스마트폰 연동, 장애물 환경 정확도) | S15P31C101-51 | 권영호 |
| [gpt-summary](gpt-summary/README.md) | GPT 상황 요약 연동 (GMS·OpenAI API 사용법·요금, LLM 요약·우선순위 판단 사례와 설계 규칙) | S15P31C101-83 | 오명헌 |
| [mmwave-breathing](mmwave-breathing/README.md) | mmWave 호흡 감지 (감지 원리, 센서 데이터시트, 재난 환경 활용 사례) | S15P31C101-52 | 권영호 |
| [lora-relay](lora-relay/README.md) | LoRa 중계 통신 (동작 원리·국내 920MHz 규칙, 모듈 비교·선정, 중계 방식·실내 측정 사례, SX1262 라이브러리) | S15P31C101-53 | 권영호 |
| [deploy-monitoring](deploy-monitoring/README.md) | 배포·모니터링 환경 (GitLab CI·Jenkins 비교, 단일 EC2 Docker Compose·Nginx 배포, Prometheus·Grafana 서버·장치 상태 모니터링) | S15P31C101-84 | 오명헌 |

새 조사를 올리면 이 표에 한 줄 추가합니다.

### 이전 주제 (인기척)

주제가 스마트 요양병원 시스템으로 바뀌면서 현재 계획과 관련 없는 조사는 [previous-topic](previous-topic/README.md)으로 옮겼습니다.

| 폴더 | 주제 | Jira | 작성자 |
|---|---|---|---|
| [previous-topic/disaster-control-system](previous-topic/disaster-control-system/README.md) | 재난 관제 체계 (119 신고·긴급구조 위치정보, 소방 현장 지휘·관제 사례, 실내 층 정보 제도·표준) | S15P31C101-81 | 오명헌 |
| [previous-topic/fire-alert-fcm](previous-topic/fire-alert-fcm/README.md) | 화재 알림(FCM) (고우선순위 메시지·전송 제약, 건물 내 사용자 대상 발송 방식) | S15P31C101-82 | 오명헌 |

## 2. 구조

```
study
├── README.md                     이 파일 (관리 규칙 + 목록)
├── previous-topic/               이전 주제(인기척) 조사 중 현재 계획과 관련 없는 것
└── <주제-폴더>/
    ├── README.md                 요약·결론, 하위 문서 목차
    └── <번호>-<세부-주제>/
        └── README.md             세부 조사 내용
```

- 주제 폴더 하나 = Jira 스토리 하나를 기본으로 합니다. 세부 폴더는 하위 작업 단위로 나눕니다.
- 세부 주제가 하나뿐이면 주제 폴더의 README.md 하나로 끝내도 됩니다.
- 폴더 이름은 영문 소문자와 하이픈(-)을 씁니다. 세부 폴더는 `01-`, `02-`처럼 번호를 붙여 읽는 순서를 맞춥니다.
- 이미지는 해당 폴더 안 `images/`에 두고 상대 경로로 링크합니다. 10MB가 넘는 파일, 원시 측정 로그, PDF 원문은 올리지 않고 링크만 남깁니다.

## 3. 문서 작성 규칙

각 주제 README.md 맨 위에 Jira 키를 적습니다.

```
# <주제>

Jira: S15P31C101-<번호>
```

본문은 아래 순서를 권장합니다.

1. 조사 배경: 우리 프로젝트에서 왜 필요한지
2. 선택지·개념 정리
3. 비교 표
4. 결론: 우리 설계(dev `docs/계획서/프로젝트_계획서_스마트요양병원시스템_초안.md`)에 어떻게 반영할지
5. 확인 필요: 실기·실험으로 확인해야 할 항목(체크박스)
6. 참고: 출처 링크

- 확인하지 못한 내용은 "확인 필요"로 표시합니다.
- 결론이 설계 변경으로 이어지면 dev의 docs/ 문서는 별도 `docs/*` 브랜치에서 MR로 수정합니다. study 문서는 근거 자료로 링크합니다.

## 4. 작업 방법

study는 공용 브랜치라 직접 push합니다. 각자 자기 주제 폴더만 수정하고, 루트 README.md 목록 표만 같이 고칩니다.

처음 받을 때:

```
git fetch origin
git switch study            # origin/study를 추적하는 로컬 브랜치가 생깁니다
```

올릴 때:

```
git switch study
git pull --rebase origin study
# 주제 폴더 작성, 루트 README.md 목록에 한 줄 추가
git add <주제-폴더> README.md
git commit -m "docs(docs): <요약> [S15P31C101-<번호>]"
git push origin study
```

- 커밋 메시지는 CONTRIBUTING.md 형식(`<type>(<area>): <summary> [JIRA-KEY]`)을 따르고 type은 `docs`를 씁니다.
- push가 거절되면 `git pull --rebase origin study` 후 다시 push합니다. 강제 push(`--force`)는 하지 않습니다.
- dev에서 작업하던 파일이 섞이지 않도록, 브랜치를 바꾸기 전에 작업 중인 변경을 커밋하거나 `git stash` 합니다. study에는 dev의 폴더(docs/, backend/ 등)가 없으므로 브랜치를 바꾸면 작업 폴더 내용이 통째로 바뀌는 것이 정상입니다.
- dev와 study를 자주 오가면 `git worktree add ../S15P31C101-study study`로 폴더를 따로 두는 편이 편합니다.

## 5. Jira 연동

- 조사 하위 작업은 문서를 push한 뒤 완료로 바꿉니다.
- 하위 작업이나 스토리 댓글에 해당 폴더 링크(`https://lab.ssafy.com/s15-final/S15P31C101/-/tree/study/<주제-폴더>`)를 남깁니다.
