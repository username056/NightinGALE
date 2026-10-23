# GPT 상황 요약 연동 조사

Jira: [S15P31C101-83] [BE] GPT 상황 요약 연동 조사 (에픽 S15P31C101-78 관제 서버)

서버가 GPT(SSAFY GMS 경유)를 불러 기록·인계 초안을 만드는 방식과, 그 출력을 믿을 수 있게 만드는 설계 규칙을 조사했다. API 사용법·요금·개인정보(01)와, LLM 요약·우선순위 판단의 국내외 사례·연구·규제(02)로 나눴다. 기준 설계는 dev 브랜치 `docs/계획서/프로젝트_계획서_스마트요양병원시스템_초안.md`(4.1, 4.2, 5.5, 5.6, 6.8, 7.6, 7.9.3, 7.9.4, 8, 9, 10)이고, 각 문서 끝에 그 설계와 맞춘 결론을 적었다. 조사일 기준 2026-10.

> 스토리 원문은 이전 주제(재난 관제)의 "관제 서버 데이터를 GPT로 정제·상태 판정·지휘관용 상황 요약"이다. 주제가 스마트 요양병원으로 바뀌어, 이 조사에서는 GPT 용도를 (a) 음성 차팅 STT 텍스트 → 간호 항목 추출 초안(`POST /api/records/draft`), (b) 교대 인계 초안 요약 + 미처리·누락 점검(`POST /api/handovers/generate`)으로 재해석했다. "상태 판정"은 LLM에 맡기지 않는다는 결론(02)으로 대신한다. 백엔드 기술은 미정(Spring Boot / NestJS / FastAPI)이라 세 후보를 모두 다뤘다.

| 폴더 | 하위 작업 | 한 줄 결론 |
|---|---|---|
| [01-openai-api-usage-cost](01-openai-api-usage-cost/README.md) | S15P31C101-98 OpenAI API 사용법·요금 조사 | GMS는 OpenAI 호환 프록시라 공식 SDK에 base URL만 바꿔 쓴다. Chat Completions + `json_schema`(strict)로 항목을 받고, 기본 모델 gpt-4.1-mini면 호출당 $0.001–0.002로 $29.7이 충분하다. 추론 모델은 추론 토큰 때문에 비용이 몇 배 뛴다 |
| [02-llm-summary-priority-cases](02-llm-summary-priority-cases/README.md) | S15P31C101-99 LLM 기반 상황 요약·우선순위 판단 사례 조사 | 연구에서 LLM 요약의 주된 위험은 환각보다 누락이고, 트리아지 판단은 모델·버전마다 크게 흔들린다. 규칙 집계 → LLM은 문장만 → 문장별 근거 ID·미처리 포함 서버 검증 → 사람 확정으로 간다. 위험도는 LLM이 정하지 않는다 |

## 계획서에 반영할 것 (요약)

| 대상 | 내용 | 근거 |
|---|---|---|
| 7.6 API `/api/records/draft` | GMS Chat Completions + `json_schema` strict. 말하지 않은 값은 null, 항목별 `evidence`, 못 넣은 문장은 `unparsed`. 타임아웃 15초·재시도 1회, 실패 시 템플릿 입력으로 전환 | 01 |
| 7.6 API `/api/handovers/generate` | 입력은 규칙 집계 결과(JSON)만. 출력은 `{text, sourceIds, kind}` 문장 배열. 서버가 sourceIds 존재, 미처리 건 전부 언급, 숫자·시각 일치를 검사. 실패해도 규칙 표는 항상 제공 | 01, 02 |
| 7.6 데이터 모델 | Handover `aiDraft`를 문장 배열로, `promptVersion`·`model`·`validation` 추가. `LlmCallLog`(토큰·지연·상태) 신설 | 01, 02 |
| 7.9.3 | 4단계(규칙 집계 → LLM 서술 → 서버 검증 → 사람 확정) 명시. Illness severity·우선순위는 규칙으로 표시 | 02 |
| 6.8 / 7.9.4 | 확인 화면에 항목별 근거 구절 표시, 투약은 병동 약물 목록 대조 | 01, 02 |
| 8 예산 | 기본 gpt-4.1-mini 기준 차팅 1건 약 $0.001, 인계 1명 약 $0.002. 품질 비교만 상위 모델 소량. 하루 호출 한도·비용 로그 | 01 |
| 9 backend | 어느 후보든 OpenAI 공식 SDK(Spring AI / openai-java, `openai` npm, `openai` pip) + base URL 교체. Spring AI 재시도 기본값(최대 10회·3분)은 낮춘다 | 01 |
| 10 리스크 | "LLM 누락·환각", "GMS 한도·모델 미제공" 행 추가. 대응은 규칙 우선 구조와 테스트 세트(차팅 50문장, 인계 20근무조) | 01, 02 |
| 개인정보 | 익명 환자 ID만 전송, STT 속 이름은 서버에서 치환, Responses는 `store: false`, 가상 데이터만 사용, 키는 서버 환경변수 | 01 |
| 발표 표현 | "LLM이 위험도 판정" 표현 금지. 기록 요약·조회 보조는 식약처 생성형 AI 가이드라인의 비해당 예시와 가깝다(원문 대조 필요) | 02 |

## 결정 필요

| 항목 | 선택지 | 제안 |
|---|---|---|
| 기본 모델 | gpt-4.1-mini / gpt-4o-mini / gpt-5.4-mini / 최신 저가형 | GMS 제공 목록 확인 후 gpt-4.1-mini로 시작, 테스트 세트로 비교 |
| API 형식 | Chat Completions / Responses | GMS에서 확실히 되는 Chat Completions |
| LLM 호출 위치 | 백엔드 언어 SDK 직접 / Python AI 서버 경유 | 호출 2개뿐이라 백엔드에서 직접 |
| 인계 초안 단위 | 환자별 1호출 / 근무조 전체 1호출 | 환자별(누락 검사 단순, 실패 범위 작음) |
| 평가 목표값 | 02 문서 8.2 팀 기준안 | 팀 합의 필요 |
