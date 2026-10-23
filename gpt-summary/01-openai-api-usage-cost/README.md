# OpenAI API 사용법·요금 조사

Jira: S15P31C101-98

서버가 GPT를 부르는 두 곳(음성 차팅 항목 추출 `POST /api/records/draft`, 인계 초안 `POST /api/handovers/generate`)에 필요한 API 사용법과 비용을 정리한다. 우리 키는 OpenAI 직접 키가 아니라 SSAFY GMS 키이므로, GMS 경유 시 달라지는 점을 먼저 적고 OpenAI 공식 문서 기준 내용을 뒤에 둔다. 조사일은 2026-10 기준이며, 공식 문서로 확인하지 못한 항목은 "(확인 필요)"로 표시한다.

## 1. 조사 배경

| 항목 | 계획서 내용 | 이 문서에서 볼 것 |
|---|---|---|
| 차팅 (5.5, 6.8) | STT 텍스트 → 항목 추출 초안(활력징후·섭취·배설·체위·투약·특이사항) → 간호사 확인·수정 → 저장 | JSON을 스키마대로 받는 법, 응답 시간, 실패 시 대체 |
| 인계 (5.6, 7.9.3) | 규칙 기반 집계(1단계) 위에 LLM 인계 초안(2단계). 기록에 없는 내용은 생성 금지 | 입력 크기, 호출당 비용 |
| 예산 (8) | GPT API 토큰(GMS) $29.7 | 몇 번 부를 수 있는지 |
| 서버 (9) | 백엔드 미정(Spring Boot / NestJS / FastAPI) | 언어별 SDK |
| 데이터 (7.6) | Patient는 익명 ID | 외부 전송 범위, 보관 정책 |

## 2. SSAFY GMS

GMS는 SSAFY가 교육생에게 주는 GPT 이용 창구다. 공개된 공식 문서는 찾지 못했다(가이드 페이지 `https://gms.ssafy.io/web/public/guide/quickstart`는 SPA라 본문을 읽지 못했다). 아래는 SSAFY 교육생들이 공개 저장소에 남긴 설정에서 확인한 내용이다.

| 항목 | 확인한 내용 | 상태 |
|---|---|---|
| 성격 | OpenAI 호환 프록시. 공식 SDK의 base URL만 바꿔서 쓴다 | 여러 저장소에서 일치 |
| Base URL | `https://gms.ssafy.io/gmsapi/api.openai.com/v1` | 여러 저장소에서 일치 |
| 인증 | GMS에서 받은 키를 `Authorization: Bearer <키>`로 보낸다 | 저장소 1곳 설명 (확인 필요) |
| Chat Completions | `/chat/completions` 동작. 쓰인 모델: `gpt-4.1`, `gpt-4.1-mini`, `gpt-4o-mini`, `gpt-5.4-mini` | 저장소 기준 |
| Responses | `/responses` 호출 사례가 있으나, 한 저장소는 "LIVE 미사용"으로 둠 | 확인 필요 |
| Embeddings | `text-embedding-3-small`, `-large` | 우리는 안 씀 |
| 요금·차감 | 계획서 예산은 $29.7. GMS가 OpenAI 단가 그대로 차감하는지, 별도 크레딧 단위인지 모름 | 확인 필요 |
| 속도 제한 | GMS 조직 기준으로 걸린다. 우리 팀 몫이 얼마인지 모름 | 확인 필요 |
| 데이터 보관 | GMS 서버에 요청·응답 로그가 남는지 모름 | 확인 필요 |

정리하면 코드에서는 "OpenAI 공식 SDK + base URL을 GMS로"가 기본형이다. 공식 OpenAI로 바꿔야 할 때도 URL·키만 바꾸면 된다.

```
# .env (커밋 금지, EC2에는 환경변수로)
OPENAI_BASE_URL=https://gms.ssafy.io/gmsapi/api.openai.com/v1
OPENAI_API_KEY=<GMS 키>
LLM_MODEL=gpt-4.1-mini
```

- 키는 서버에만 둔다. Android 앱이나 웹 대시보드 번들에 넣지 않는다. 앱은 우리 서버 API(`/api/records/draft`)만 부른다.
- 키를 GitLab에 올리지 않는다. `.env`는 `.gitignore`에 넣고, 실수로 올렸으면 GMS에서 키를 재발급한다(재발급 절차 확인 필요).
- 팀원별 키인지 팀 공용 키인지, 키별 한도가 있는지 확인한다(확인 필요).

## 3. Responses API와 Chat Completions

| 항목 | Chat Completions | Responses |
|---|---|---|
| 상태 | 계속 지원 | 새 프로젝트 권장 |
| 입력 | `messages` 배열, 지시는 system 메시지 | `input`(문자열 또는 항목 목록), 지시는 최상위 `instructions` |
| 구조화 출력 | `response_format: {type: "json_schema", ...}` | `text.format: {type: "json_schema", ...}` |
| 저장 | 신규 계정만 기본 저장 | 기본 저장(`store: true`, 30일). 끄려면 `store: false` |
| 대화 이어가기 | 이전 메시지를 직접 다시 보냄 | `previous_response_id`로 연결(이전 입력 토큰은 다시 과금) |
| 함수 호출 `strict` | 기본 non-strict | 생략하면 strict 시도 |
| GMS 경유 | 동작 사례 많음 | 사례 적음 (확인 필요) |

우리 호출은 둘 다 한 번에 끝나는 단발 요청이라 대화 상태가 필요 없다. **GMS에서 확실히 되는 Chat Completions + `response_format`(json_schema, strict)으로 시작**하고, GMS에서 Responses가 되는 것을 확인하면 옮겨도 된다. Responses를 쓰면 `store: false`를 명시한다.

## 4. 구조화 출력 (Structured Outputs)

### 4.1 개념

| 방식 | 보장 | 비고 |
|---|---|---|
| 프롬프트로 "JSON으로 답해" | 없음 | 파싱 실패 가능 |
| JSON mode (`json_object`) | 올바른 JSON만 보장 | 필드 누락·이름 틀림 가능 |
| Structured Outputs (`json_schema`, `strict: true`) | 스키마 준수 보장 | GPT-4o 이후 모델. 권장 |
| Function calling (`tools`, `strict: true`) | 인자가 스키마 준수 | 모델이 "도구를 부를지" 고르는 구조. 우리는 도구를 고를 일이 없다 |

항목 추출은 "항상 이 모양으로 답하라"이므로 함수 호출보다 `json_schema`가 맞다. 함수 호출은 나중에 "LLM이 서버 조회(예: 환자 할 일 목록)를 요청"하는 구조가 필요할 때 쓴다.

### 4.2 strict 스키마 규칙 (공식 문서 예시 기준)

- 모든 객체에 `additionalProperties: false`.
- 모든 속성을 `required`에 넣는다. "없을 수도 있음"은 `["number", "null"]`처럼 null 합집합으로 표현한다.
- 지원 키워드·최대 속성 수·중첩 깊이 제한은 문서의 Supported schemas 절에 있다. 우리 스키마는 작아서 걸리지 않을 것으로 보인다(확인 필요).
- 응답에 `refusal`이 오거나 `max_tokens`로 잘리면(Responses는 `status: incomplete`) 스키마를 안 지킬 수 있다. 파싱 전에 확인한다.

### 4.3 간호 항목 추출 요청 예시 (Chat Completions)

STT 예문은 계획서 5.5의 문장이다. 값이 말에 없으면 null로 두도록 시킨다. 이것이 "새 사실 만들지 않기"의 1차 장치다.

```json
POST {OPENAI_BASE_URL}/chat/completions
{
  "model": "gpt-4.1-mini",
  "temperature": 0,
  "max_tokens": 600,
  "messages": [
    {"role": "system", "content": "너는 요양병원 간호기록 입력 보조다. 간호사가 말한 STT 텍스트에서 항목을 추출한다. 텍스트에 없는 값은 반드시 null로 둔다. 추측·진단·의료 지시를 만들지 않는다. 각 값에는 근거가 된 원문 구절을 evidence에 그대로 옮긴다."},
    {"role": "user", "content": "patient=P-0003\nstt=혈압 130에 80, 체온 36.8, 식사 반 드셨고 왼쪽으로 체위 바꿨습니다."}
  ],
  "response_format": {
    "type": "json_schema",
    "json_schema": {
      "name": "nursing_record_draft",
      "strict": true,
      "schema": {
        "type": "object",
        "additionalProperties": false,
        "required": ["vitals", "intake", "output", "position", "medications", "notes", "unparsed"],
        "properties": {
          "vitals": {
            "type": "object", "additionalProperties": false,
            "required": ["sbp", "dbp", "hr", "rr", "temp", "spo2", "evidence"],
            "properties": {
              "sbp": {"type": ["integer", "null"]}, "dbp": {"type": ["integer", "null"]},
              "hr": {"type": ["integer", "null"]}, "rr": {"type": ["integer", "null"]},
              "temp": {"type": ["number", "null"]}, "spo2": {"type": ["integer", "null"]},
              "evidence": {"type": ["string", "null"]}
            }
          },
          "intake": {
            "type": "object", "additionalProperties": false,
            "required": ["meal", "fluid_ml", "evidence"],
            "properties": {
              "meal": {"type": ["string", "null"], "enum": ["ALL", "HALF", "LITTLE", "NONE", null]},
              "fluid_ml": {"type": ["integer", "null"]},
              "evidence": {"type": ["string", "null"]}
            }
          },
          "output": {
            "type": "object", "additionalProperties": false,
            "required": ["urine", "stool", "evidence"],
            "properties": {
              "urine": {"type": ["string", "null"]}, "stool": {"type": ["string", "null"]},
              "evidence": {"type": ["string", "null"]}
            }
          },
          "position": {
            "type": "object", "additionalProperties": false,
            "required": ["changed_to", "evidence"],
            "properties": {
              "changed_to": {"type": ["string", "null"], "enum": ["LEFT", "RIGHT", "SUPINE", "SITTING", null]},
              "evidence": {"type": ["string", "null"]}
            }
          },
          "medications": {
            "type": "array",
            "items": {
              "type": "object", "additionalProperties": false,
              "required": ["name", "dose", "route", "evidence"],
              "properties": {
                "name": {"type": "string"}, "dose": {"type": ["string", "null"]},
                "route": {"type": ["string", "null"]}, "evidence": {"type": "string"}
              }
            }
          },
          "notes": {"type": "array", "items": {"type": "string"}},
          "unparsed": {"type": "array", "items": {"type": "string"}}
        }
      }
    }
  }
}
```

기대 응답(요약): `vitals.sbp=130, dbp=80, temp=36.8`, `intake.meal="HALF"`, `position.changed_to="LEFT"`, 나머지 null 또는 빈 배열.

- `enum` 안에 `null`을 넣는 방식이 strict에서 허용되는지 실호출로 확인한다(확인 필요). 안 되면 enum을 빼고 서버에서 검증한다.
- `unparsed`에는 항목에 못 넣은 문장을 그대로 담게 해서, 간호사가 확인 화면에서 놓치지 않게 한다.
- 서버는 응답을 그대로 저장하지 않는다. 숫자 범위 검사(예: 체온 30–45, 수축기 50–260)를 하고, 범위 밖이면 화면에서 강조한다. 확정은 간호사가 `POST /api/records`로 한다.
- 약물명은 STT 오인식 위험이 크다. 투약 항목은 병동 약물 목록과 대조해 일치하지 않으면 "확인 필요"로 표시한다.

## 5. 모델·요금 (OpenAI 공식 가격표, 2026-10-23 조회)

Standard 등급, 100만 토큰당 USD. 우리 용도 후보만 추렸다.

| 모델 | 입력 | 캐시 입력 | 출력 | 메모 |
|---|---|---|---|---|
| gpt-4.1-mini | 0.40 | 0.10 | 1.60 | 비추론 모델. GMS 사용 사례 있음 |
| gpt-4o-mini | 0.15 | 0.075 | 0.60 | 가장 쌈. GMS 사용 사례 있음 |
| gpt-4.1 | 2.00 | 0.50 | 8.00 | 품질 비교용 |
| gpt-5.4-mini | 0.75 | 0.075 | 4.50 | GMS 사용 사례 있음. 추론 토큰 주의 |
| gpt-5.4-nano | 0.20 | 0.02 | 1.25 | GMS 제공 여부 확인 필요 |
| gpt-5-mini | 0.25 | 0.025 | 2.00 | 구세대. GMS 제공 여부 확인 필요 |
| gpt-6-luna | 0.10 | 0.01 | 0.50 | 최신 저가형. GMS 제공 여부 확인 필요 |

- Batch·Flex는 대략 절반 가격이지만 비동기라 차팅 초안에는 못 쓴다.
- GPT-5 계열 등 추론 모델은 화면에 안 보이는 **추론 토큰도 출력 단가로 과금**된다. 짧은 추출 작업에서는 출력보다 추론 토큰이 많아질 수 있다. 추론 모델을 쓰면 reasoning effort를 가장 낮게 두고 `usage`의 추론 토큰 수를 기록한다(모델별 최저 effort 값은 확인 필요).
- GMS가 어떤 모델을 열어 두었는지, 단가를 OpenAI와 같게 차감하는지는 확인 필요다.

## 6. 토큰 추정과 $29.7로 가능한 호출 수

### 6.1 가정

- 한국어는 영어보다 글자당 토큰이 많다. 아래는 보수적으로 "한글 1자 ≈ 1토큰"으로 잡았다. 실제 값은 첫 호출의 `usage.prompt_tokens`로 바로 확인한다(확인 필요).
- 구조화 출력 스키마도 입력 토큰에 포함되는 것으로 가정했다(확인 필요).

| 호출 | 입력 구성 | 입력 토큰 | 출력 토큰 |
|---|---|---|---|
| 차팅 초안 1건 | 지시문 300 + 스키마 600 + STT 100–300 | 약 1,200 | 약 300 (JSON) |
| 인계 초안 1명분 | 지시문 500 + 스키마 300 + 근무조 이벤트 30건 × 40 | 약 2,000 | 약 600 |

### 6.2 호출당 비용

계산식: 비용 = 입력 토큰 × 입력 단가 / 10^6 + 출력 토큰 × 출력 단가 / 10^6

| 모델 | 차팅 1건 | 인계 1명 |
|---|---|---|
| gpt-4o-mini | 1,200×0.15 + 300×0.60 = 360 → **$0.00036** | 2,000×0.15 + 600×0.60 = 660 → **$0.00066** |
| gpt-4.1-mini | 1,200×0.40 + 300×1.60 = 960 → **$0.00096** | 2,000×0.40 + 600×1.60 = 1,760 → **$0.00176** |
| gpt-5.4-mini (추론 토큰 0 가정) | 1,200×0.75 + 300×4.50 = 2,250 → **$0.00225** | 2,000×0.75 + 600×4.50 = 4,200 → **$0.0042** |
| gpt-5.4-mini (추론 토큰 +1,000 가정) | 2,250 + 1,000×4.50 = 6,750 → **$0.00675** | 4,200 + 4,500 = 8,700 → **$0.0087** |
| gpt-4.1 | 1,200×2 + 300×8 = 4,800 → **$0.0048** | 2,000×2 + 600×8 = 8,800 → **$0.0088** |

(가운데 숫자는 백만분의 1달러 단위 합계)

### 6.3 예산 소진 시나리오

$29.7만 하나에 몰아 쓸 경우:

| 모델 | 차팅만 | 인계만 |
|---|---|---|
| gpt-4o-mini | 약 82,500건 | 약 45,000건 |
| gpt-4.1-mini | 약 30,900건 | 약 16,800건 |
| gpt-5.4-mini (추론 0) | 약 13,200건 | 약 7,000건 |
| gpt-5.4-mini (추론 +1,000) | 약 4,400건 | 약 3,400건 |
| gpt-4.1 | 약 6,100건 | 약 3,300건 |

개발 사용량을 크게 잡아도(차팅 2,000건 + 인계 1,000건 + 프롬프트 평가 반복 1,000건) gpt-4.1-mini면 약 $1.9 + $1.8 + $1.0 ≈ $4.7, gpt-5.4-mini(추론 +1,000)면 약 $13.5 + $8.7 + $6.8 ≈ $29로 예산을 거의 다 쓴다. **기본은 비추론 mini 모델(gpt-4.1-mini)**, 품질 비교만 상위 모델로 소량 돌린다. 서버에 호출별 토큰·비용 로그를 남기고 하루 한도를 둔다.

## 7. 속도 제한·타임아웃·재시도

### 7.1 속도 제한 (OpenAI 공식)

- RPM, RPD, TPM, TPD 중 먼저 닿는 것에 걸린다. 조직·프로젝트·모델 단위다.
- 응답 헤더 `x-ratelimit-remaining-requests`, `x-ratelimit-remaining-tokens`, `Retry-After`로 상태를 안다.
- GMS를 거치면 SSAFY 조직 기준 한도를 나눠 쓰는 구조로 보인다. 우리 몫과 GMS 자체 한도는 확인 필요다. 데모 규모(분당 수 건)에서는 문제될 가능성이 낮다.

### 7.2 오류 코드 (OpenAI 공식)

| 코드 | 원인 | 재시도 |
|---|---|---|
| 400 | 요청 형식·스키마 오류 | 안 함 (코드 수정) |
| 401 | 키 오류·폐기 | 안 함 |
| 403 | 지원 안 되는 지역 등 | 안 함 |
| 429 rate limit / `slow_down` | 너무 빠름 | 함. `Retry-After` 이상 대기 |
| 429 `credit_balance_exhausted`, spend/usage limit | 잔액·한도 소진 | 안 함 (GMS 예산 소진에 해당할 가능성, 확인 필요) |
| 500 | 서버 오류 | 함 |
| 503 `server_is_overloaded` | 모델 과부하 | 함 |

### 7.3 SDK 기본값과 우리 설정

| SDK | 기본 재시도 | 기본 타임아웃 | 주의 |
|---|---|---|---|
| openai-python | 2회 (연결 오류, 408, 409, 429, 5xx) | 10분 | |
| openai-node | 2회 | 10분 | |
| openai-java | 2회 (연결 오류, 408, 409, 429, 5xx) | 10분 | |
| Spring AI | `spring.ai.retry.max-attempts` 10, 초기 2초 × 5배, 최대 3분 | 하위 SDK 따름 | 기본값 그대로면 한 요청이 수 분 걸릴 수 있다 |

10분 타임아웃은 간호사가 화면 앞에서 기다리는 차팅에는 맞지 않는다. 우리 값을 따로 정한다.

| API | 타임아웃 | 재시도 | 실패 시 |
|---|---|---|---|
| `/api/records/draft` | 10–15초 | 1회 (지수 백오프 + 지터, `Retry-After` 존중) | 초안 없이 템플릿 입력 화면으로 전환. STT 원문은 보존 |
| `/api/handovers/generate` | 30–60초 | 2회 | 1단계 규칙 기반 인계 표만 보여주고 "AI 초안 실패" 표시 |

- SDK 재시도와 우리 재시도를 겹치지 않게 한쪽만 쓴다(공식 문서도 같은 권고).
- 429 잔액 소진과 401은 재시도하지 않고 바로 대체 경로로 간다.

## 8. 데이터·개인정보

| 항목 | OpenAI 공식 내용 | 우리 적용 |
|---|---|---|
| 학습 사용 | API 데이터는 기본적으로 학습에 쓰지 않는다(옵트인 시에만) | GMS 경유 시에도 같은지 확인 필요 |
| 남용 모니터링 로그 | 기본 최대 30일 보관 | 실명·주민번호를 절대 보내지 않는다 |
| Responses 저장 | 기본 30일 저장(`store`) | `store: false` 명시 |
| Chat Completions 저장 | 일반적으로 없음(프롬프트 캐시 최대 24시간 등 예외) | |
| ZDR | 사전 승인 필요 | 학생 프로젝트에서는 불가로 본다 |
| 한국 데이터 레지던시 | `kr.api.openai.com`은 저장만 국내, 추론 처리는 국내 아님 | 데모 범위 밖 |

- 보내는 값: 익명 환자 ID(`P-0003`), STT 텍스트, 이벤트 종류·시각·구역. 이름·생년월일·병록번호·보호자 정보는 보내지 않는다.
- STT 원문에 간호사가 환자 이름을 말할 수 있다. 서버에서 그 병동 환자 이름 목록으로 치환(`김OO` → `P-0003`)한 뒤 보낸다.
- 데모와 개발은 가상 환자 데이터만 쓴다. 실제 의료기관 데이터를 외부 API로 보내려면 의료법상 전자의무기록 외부 전송 규정과 개인정보보호법 검토가 필요하다(확인 필요).
- 요청·응답 원문 로그는 서버에 두되 보관 기간을 정하고(예: 개발 중 7일), 비용 로그는 토큰 수만 남긴다.

## 9. 언어별 SDK

| 백엔드 후보 | SDK | 설정 | 구조화 출력 |
|---|---|---|---|
| Spring Boot | Spring AI 2.0.x `spring-ai-starter-model-openai` (2.0.0-M5부터 내부적으로 openai-java 사용) | `spring.ai.openai.base-url`, `spring.ai.openai.api-key`, `spring.ai.openai.chat.model` | `spring.ai.openai.chat.response-format.type=JSON_SCHEMA`, `.strict=true` |
| Spring Boot (직접) | `com.openai:openai-java` 4.x | `OpenAIOkHttpClient.builder().baseUrl(..).apiKey(..)` 또는 `OPENAI_BASE_URL`·`OPENAI_API_KEY` + `fromEnv()` | `responseFormat(MyDraft.class)` (클래스에서 스키마 생성) |
| NestJS | `openai` (npm) | `new OpenAI({ baseURL, apiKey })` | `response_format` json_schema |
| FastAPI | `openai` (pip) | `OpenAI(base_url=..., api_key=...)` 또는 환경변수 | `response_format` json_schema, Pydantic 모델로 검증 |

Spring Boot 설정 예:

```properties
spring.ai.openai.base-url=https://gms.ssafy.io/gmsapi/api.openai.com
spring.ai.openai.api-key=${GMS_API_KEY}
spring.ai.openai.chat.model=gpt-4.1-mini
spring.ai.openai.chat.temperature=0
spring.ai.retry.max-attempts=2
spring.ai.retry.backoff.max-interval=5s
```

- Spring AI의 base-url 기본값은 `api.openai.com`(경로 없음)으로 문서에 적혀 있다. GMS 경로를 넣을 때 `/v1`을 붙일지 말지는 실호출로 확인한다(확인 필요).
- 계획서 9의 ai 영역이 Python이므로, 백엔드가 Spring이어도 LLM 호출을 Python(FastAPI) 쪽에 둘 수 있다. 다만 호출 두 개뿐이라 백엔드 언어 SDK로 직접 부르는 편이 단순하다.

FastAPI 호출 예:

```python
from openai import OpenAI
client = OpenAI(timeout=15, max_retries=1)  # OPENAI_BASE_URL, OPENAI_API_KEY 환경변수 사용
res = client.chat.completions.create(
    model="gpt-4.1-mini", temperature=0, max_tokens=600,
    messages=[{"role": "system", "content": SYSTEM}, {"role": "user", "content": f"patient={pid}\nstt={text}"}],
    response_format={"type": "json_schema", "json_schema": {"name": "nursing_record_draft", "strict": True, "schema": SCHEMA}},
)
msg = res.choices[0].message
if msg.refusal or res.choices[0].finish_reason == "length":
    raise DraftUnavailable()
draft = NursingDraft.model_validate_json(msg.content)
log_usage(res.usage)  # prompt_tokens, completion_tokens
```

## 10. 결론 (계획서 반영)

| 대상 | 반영 내용 |
|---|---|
| 7.6 API `/api/records/draft` | 서버가 GMS(OpenAI 호환)에 Chat Completions + `json_schema`(strict)로 요청. 응답은 초안이며 저장하지 않는다. 타임아웃 15초, 재시도 1회, 실패 시 템플릿 입력으로 전환 |
| 7.6 API `/api/handovers/generate` | 1단계 규칙 집계 결과를 입력으로 넣는다. 타임아웃 60초, 실패 시 규칙 표만 제공 |
| 7.6 데이터 모델 | `NursingRecord`에 `draftJson`, `model`, `promptVersion` 추가 검토. 별도 `LlmCallLog(api, model, promptTokens, completionTokens, latencyMs, status, at)` |
| 8 예산 | 기본 모델 gpt-4.1-mini 기준 호출당 $0.001–0.002. $29.7로 개발·시연 충분. 추론 모델은 추론 토큰 때문에 3–7배까지 오를 수 있다 |
| 9 backend | 어느 후보든 OpenAI 공식 SDK + base URL 교체로 된다. Spring이면 Spring AI 또는 openai-java, 재시도 기본값을 낮춘다 |
| 18(개인정보) 또는 7.9.4 | 익명 ID·이름 치환 후 전송, Responses는 `store: false`, 가상 데이터만 사용, 키는 서버 환경변수 |

## 11. 확인 필요

- [ ] GMS 공식 가이드: 인증 방식, 키 발급·재발급, 팀/개인 키 구분
- [ ] GMS에서 쓸 수 있는 모델 목록(gpt-4.1-mini, gpt-5.4-mini, gpt-6-luna 등)과 차감 단가
- [ ] GMS에서 `/responses`와 `json_schema` strict가 동작하는지 실호출
- [ ] GMS 속도 제한, 예산 소진 시 오류 코드
- [ ] GMS가 요청·응답을 저장하는지, 보관 기간
- [ ] 한국어 STT 문장의 실제 토큰 수(`usage.prompt_tokens`)와 스키마 토큰 포함 여부
- [ ] strict 스키마에서 `enum`에 `null` 포함 허용 여부
- [ ] 추론 모델의 최저 reasoning effort 값과 추론 토큰 실측
- [ ] Spring AI base-url에 GMS 경로 넣는 형식(`/v1` 포함 여부)
- [ ] 실제 의료기관 데이터 외부 API 전송 시 의료법·개인정보보호법 요건

## 12. 참고

- OpenAI, Pricing: https://developers.openai.com/api/docs/pricing
- OpenAI, Structured Outputs: https://developers.openai.com/api/docs/guides/structured-outputs
- OpenAI, Migrate to the Responses API: https://developers.openai.com/api/docs/guides/migrate-to-responses
- OpenAI, Rate limits: https://developers.openai.com/api/docs/guides/rate-limits
- OpenAI, Error codes: https://developers.openai.com/api/docs/guides/error-codes
- OpenAI, Data controls in the OpenAI platform: https://developers.openai.com/api/docs/guides/your-data
- openai-java: https://github.com/openai/openai-java
- openai-python: https://github.com/openai/openai-python
- openai-node: https://github.com/openai/openai-node
- Spring AI, OpenAI Chat: https://docs.spring.io/spring-ai/reference/api/chat/openai-chat.html
- GMS 사용 사례 (SSAFY 교육생 저장소, 비공식):
  - https://github.com/mynolee/SSAFY_AI_Core_Project
  - https://github.com/ssafy-16th-algorithm/algo-study-dashboard
  - https://github.com/SSA-FARI/MAIRRY/issues/80
- GMS 퀵스타트(본문 미확인): https://gms.ssafy.io/web/public/guide/quickstart
