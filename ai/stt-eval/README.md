# 온디바이스 STT·화자 분리 평가 (ai/stt-eval)

- 간호 차팅 구술을 폰에서 처리할 STT·화자 분리 모델을 **같은 테스트셋, 같은 지표**로 비교해 고르는 코드
- 원칙: STT·화자 분리는 앱에서 온디바이스로 처리 (S15P31C101-240). 지금은 검토 근거로 원본 음성도 서버에 올린다 (차팅 v3). 실제 제품에서의 처리와 보존 기간은 미정
- 출력은 서버 `POST /api/captures` 의 `utterances` 와 같은 형식 (차팅 v3 `UtteranceDto`: `sequence`, `speakerLabel`, `speaker`, `text`, `startMs`, `endMs`, `confidence`)
- 역할 배정·변환 규칙은 Android `speech-core` 와 같게 구현하고 [parity/capture_cases.json](parity/capture_cases.json) 으로 대조

| 상태 | 내용 |
|---|---|
| 완료 (M1) | 평가 데이터 형식, 정규화, 지표, 역할 배정, `/captures` 변환, 단위 테스트 |
| 코드 완료 (M2) | 후보 STT 7종 엔진(-510), whisper-1 기준점(-511), 평가 실행·리포트(-512). 모델 동작은 6절 |
| 코드 완료 (M3) | 화자 분리·화자 임베딩(-513), STT 구간과 화자 구간 병합, 등록 방식 vs 휴리스틱 평가. 동작은 7절 |
| 완료 (M6) | case01 녹음으로 PC 평가와 Fold5 측정 후 **SenseVoice + ResNet34** 선정: [모델_선정.md](모델_선정.md) |
| 완료 | whisper-1 기준점 case01: CER 0.087, 용어 프롬프트를 주면 0.113 (SenseVoice 0.170). GMS 는 `timestamp_granularities[]` 를 빼야 받는다 |
| 코드 완료 | Nemotron 3 Diarization 화자 분리(-542, Android 와 같은 C API). case01 역할 15/18 → 18/18: [화자분리_Nemotron.md](화자분리_Nemotron.md) |
| 대기 | case02~04 녹음, 간호사 등록 샘플로 등록 임계값 정하기 |

```bash
cd ai/stt-eval
uv sync
uv run pytest
```

## 1. 폴더 구성

| 경로 | 내용 | git |
|---|---|---|
| `contract.py` | 서버 계약(`Speaker`, 발화), `Mode`, `CaptureResult`, JSON 직렬화 | O |
| `normalize.py` | 비교용 정규화 (숫자를 한글 읽기로) | O |
| `metrics.py` | CER, 용어 재현율, 숫자 정확도, 식별 정보, 화자 분리·역할 배정 정확도 | O |
| `role_assign.py`, `to_capture.py` | 기획서 5장 규칙. Android 와 같게 유지 | O |
| `dataset.py` | `eval_data/` 읽기 | O |
| `engines/base.py` | `Transcriber`, `Diarizer`, `SpeakerEmbedder` 인터페이스 | O |
| `engines/sherpa_stt.py` | sherpa-onnx 후보 STT (VAD → 구간별 인식) | O |
| `engines/whisper_api.py` | whisper-1 기준점 (GMS 프록시, 응답 캐시) | O |
| `engines/sherpa_diarization.py` | 화자 분리(pyannote + 임베딩 + 군집), 화자 임베딩 | O |
| `engines/nemotron_diarization.py` | Nemotron 3 Diarization 화자 분리 (NeMo-Speech.cpp C API 를 ctypes 로) | O |
| `engines/diar_vad.py` | diar-vad: VAD 대신 화자 분리 구간으로 STT (`sense-voice@nemotron`) | O |
| `speaker_turns.py` | 프레임 확률 → 화자 구간 → STT 입력 구간. Android 와 같게 유지 | O |
| `merge.py` | STT 구간에 화자 클러스터 붙이기. Android 와 같게 유지 | O |
| `pipeline.py` | 녹음 한 건 → `CaptureResult` (Android 처리 순서와 같음) | O |
| `audio.py` | 아무 형식 → 16kHz 모노 (soundfile, 안 되면 ffmpeg) | O |
| `download_models.py` | 후보 모델 내려받기 (sherpa-onnx GitHub 릴리스, Nemotron GGUF·NeMo-Speech.cpp 런타임) | O |
| `runner.py`, `report.py` | 평가 실행, 마크다운 리포트 | O |
| `.env` | `OPENAI_BASE_URL`, `OPENAI_API_KEY` ([.env.example](.env.example)) | **X** |
| `parity/` | PC·Android 공용 테스트 벡터 | O |
| `eval_data/references/`, `cases.yaml`, `terms.yaml` | 대본, 케이스 메타데이터, 용어 | O |
| `eval_data/audio/`, `eval_data/speakers/` | 녹음, 간호사 음성 등록 샘플 | **X** |
| `models/`, `cache/`, `runs/` | ONNX 모델, whisper-1 응답 캐시, 실행 결과 | **X** |

## 2. 평가 데이터 형식

- 실제 환자 녹음은 쓰지 않음. **대본 기반 역할극 녹음만** 사용
- 대본은 차팅 초안 평가셋(S15P31C101-325)과 같이 쓴다. 형식은 -505 에서 확정
- 대략적인 성능 확인용 대본 4건(대화 2인 2, 3인 1, 구술 1)과 녹음 방법: [eval_data/녹음_안내.md](eval_data/녹음_안내.md). `tests/test_eval_data.py` 가 대본 형식·식별 정보·길이를 검사

```
eval_data/
  audio/case01.wav        # 16kHz 모노 권장. 다른 형식은 평가 때 변환
  references/case01.txt   # 정답 대본
  speakers/nurse_a.wav    # 간호사 음성 등록 샘플
  cases.yaml
  terms.yaml
```

### references/caseNN.txt

```
# 주석
NURSE: 302호 김영희 님, 생년월일 말씀해 주시겠어요?
PATIENT: 1945년 3월 2일이요.
OTHER/doctor: 타이레놀 500mg 드리고 혈압 다시 재 주세요.
```

- 한 줄에 발화 하나: `역할: 텍스트`. 역할은 `NURSE` / `PATIENT` / `OTHER`
- 같은 역할의 다른 사람(의사와 보호자 등)은 `OTHER/doctor`, `OTHER/guardian` 처럼 `/` 뒤에 화자 ID. 화자 분리 정답에 쓴다
- 시각은 적지 않는다. 화자 지표는 글자 정렬로 계산 (3절)

### 대본 작성 기준

| 항목 | 기준 | 이유 |
|---|---|---|
| 측정값·날짜·번호 | 아라비아 숫자: `37.8℃`, `120/80`, `302호`, `1945년 3월 2일` | 숫자 정확도의 정답. 비교 때 한글 읽기로 바꿈 |
| 고유어로 읽는 수 | 한글: `세 개`, `두 시`, `한 번` | 숫자 → 한자어 읽기만 지원 |
| 기호 | `terms.yaml` 의 `normalize.replace` 에 있는 것만 (`/`, `℃`, `%`, `mg` …) | 새 기호는 읽는 방법을 먼저 추가 |
| 포함 요소 | 활력징후 숫자, 의료 용어·약품명, 환자 이름·생년월일·병실 번호, 짧은 대답, 말 겹침 | 기획서 8장 |

### cases.yaml

```yaml
cases:
  - id: case01                 # references/case01.txt, audio/case01.wav
    mode: DIALOGUE             # DIALOGUE | DICTATION
    speakers: 3
    nurse: nurse_a             # speakers/nurse_a.wav. DICTATION 은 생략 가능
    condition: {noise: quiet, distance: near, device: fold5}
    identifiers:               # 환자 식별 정보 정확도의 대상 (-313 대비)
      - {type: name, text: 김영희}
      - {type: birth, text: 1945년 3월 2일, alt: [45년 3월 2일]}   # alt: 같이 인정할 표기
      - {type: room, text: 302호}
```

## 3. 지표 계산 방법

| 지표 | 계산 |
|---|---|
| CER | 정규화 후 편집 거리 / 정답 글자 수. 합산은 케이스별 분자·분모를 더함 |
| 핵심 용어 재현율 | `terms.yaml` 용어(별칭 포함)가 정답에 나온 횟수 중 결과에도 나온 횟수 |
| 숫자 정확도 | 정답의 아라비아 숫자 중 결과에서 찾은 비율. 결과가 숫자면 그대로, 한글이면 읽는 형태로 찾음 |
| 환자 식별 정보 | `identifiers` 중 결과에 나온 비율 (`alt` 포함) |
| 역할 배정 정확도 | 정답 발화마다 정렬된 결과 글자의 다수 역할이 정답과 같은 비율 |
| 환자 오배정률 | 정답 PATIENT 발화 중 OTHER·NURSE 로 간 비율 (각각 개수도 기록) |
| 화자 분리 정확도 | 익명 클러스터를 정답 화자 ID에 1:1 최적 대응시킨 뒤 같은 방식으로 계산 |

- **정규화**: 숫자를 한자어로 읽은 한글로 바꾸고(`37.8` → `삼십칠점팔`), 공백·문장부호 제거, 영문 소문자
  - 엔진마다 숫자를 숫자로 쓰기도, 한글로 쓰기도 해서 한쪽으로 맞춘다
  - 반대 방향(한글 → 숫자)은 `사이`, `이번`, `백혈구` 처럼 애매해서 쓰지 않음
- **숫자 정확도 한계**: 결과가 한글일 때 경계를 글자로 판단 → `120이에요` 를 `백이십이에요` 로 받으면 122로 보여 놓친다. 리포트에 놓친 숫자를 같이 남겨 사람이 확인
- **화자 지표**: 정답·결과 텍스트를 글자 단위로 정렬해 정답 발화별로 결과 라벨을 센다. 결과에서 빠진 정답 발화는 오답

## 4. 역할 배정·변환 규칙 (기획서 5장)

| 단계 | 규칙 |
|---|---|
| DICTATION | 모든 발화 `NURSE` |
| DIALOGUE NURSE | 등록 음성 임베딩과 코사인 유사도가 가장 높은 클러스터, 임계값(기본 0.5, M3 에서 조정) 이상일 때 |
| └ 등록 없음·임계값 미만 | 질문형 문장 비율이 가장 높은 클러스터. 없거나 동률이면 첫 발화자. **모든 발화를 `lowConfidenceSpeakerIndexes` 에** |
| PATIENT | 나머지 중 발화 시간이 가장 긴 클러스터 (같으면 글자 수, 그래도 같으면 먼저 말한 쪽) |
| OTHER | 그 외. 불확실하다는 이유로는 쓰지 않음 |
| UNKNOWN | 배정 결과에 없는 클러스터만 |
| 정리 | 공백만 남은 발화 제거 → 시작 시각 순 → 같은 화자 연속 구간은 간격 1.0초 이하면 병합 → `sequence` 1부터, `startMs`·`endMs` 는 가장 가까운 ms, `speakerLabel` 은 `SPEAKER_{클러스터+1}` (구술 `SPEAKER_1`), `confidence` 는 null |
| 발화 0개 | `NoSpeechDetected`. 앱은 서버로 보내지 않음 |

- 휴리스틱일 때 모든 발화를 낮은 신뢰로 표시하는 이유: NURSE 가 틀리면 PATIENT·OTHER 도 같이 틀림
- 질문형 판단: 문장 끝 `?`·`까`·`나요`·`세요`·`셨어요` 등 또는 의문사(`어디`, `언제`, `몇` …). 문장부호를 안 내는 엔진이 있어 `?` 만 보지 않음
- `capturedAt` 은 UTC `Instant` 문자열. 초 아래가 0이면 생략 (`2026-11-03T05:12:30Z`)

## 5. 실행

```bash
cd ai/stt-eval
uv sync
uv run python download_models.py          # 기본 후보 약 3.5GB. --list 로 목록
uv run python runner.py stt --engines sense-voice,zipformer-ko,zipformer-ko+hotwords,moonshine-tiny-ko,whisper-small
uv run python runner.py stt --engines whisper-1,whisper-1+prompt   # 호출 수·예상 비용을 보여 주고 확인받음
```

```bash
uv run python runner.py dialogue --stt sense-voice,zipformer-ko --embeddings campplus,resnet34   --cluster-thresholds 0.4,0.5,0.6 --enroll-thresholds 0.3,0.4,0.5,0.6
uv run python runner.py dialogue --stt sense-voice,sense-voice@nemotron --diarizer nemotron --embeddings resnet34
```

- 결과는 `runs/<시각>-stt/report.md` (엔진별 합산, 녹음 조건별·케이스별 CER, 놓친 용어·숫자·식별 정보)
- `dialogue` 는 DIALOGUE 케이스만. 결과는 `runs/<시각>-dialogue/report.md` (화자 분리 정확도·화자 수 일치, 역할 배정 정확도·환자 오배정률을 2인/3인+ 로 나눠서, 등록 음성 유사도 분포)
- `--diarizer nemotron`: Nemotron 3 Diarization. 군집 임계값은 쓰지 않고, `--embeddings` 는 간호사 등록 대조에만 쓴다
- `@nemotron`: STT 구간을 Silero VAD 대신 Nemotron 화자 구간으로 나눈다 (diar-vad). `stt` 에도 쓸 수 있다
- `+hotwords`: `terms.yaml` 용어로 문맥 편향. sherpa-onnx 에서 지원하는 후보는 Zipformer(transducer)뿐
- `whisper-1+prompt`: 같은 용어를 Whisper `prompt` 로 전달 (핫워드 대응)
- whisper-1
  - SSAFY GMS(OpenAI 호환). `.env` 에 backend 와 같은 `OPENAI_BASE_URL`(/v1 없이), `OPENAI_API_KEY`
  - 응답은 `cache/whisper-1/` 에 오디오 해시 + 요청 파라미터로 저장. 같은 요청은 다시 보내지 않음
  - `--offline`: 캐시만 사용. 자동 테스트는 가짜 전송만 사용
  - 미확인: GMS 가 `/v1/audio/transcriptions`·`verbose_json` 을 지원하는지. `verbose_json` 이 안 되면 `json` 으로 받아 구간 하나로 처리

## 6. 후보 STT 동작 확인 (2026-11-02)

- 정확도 평가가 아니라 **동작 확인**. 모델에 들어 있는 한국어 낭독 샘플 5문장(16초)을 이어 붙여 PC(CPU 4스레드)에서 실행
- 샘플이 학습 데이터에 들어 있었을 수 있어 정확도 비교에는 쓰지 않는다. 비교는 역할극 녹음으로

| 엔진 | 모델 (int8) | 파일 크기 | 처리 시간 | 로딩 | 샘플 결과 | 토큰 시각 |
|---|---|---|---|---|---|---|
| `sense-voice` | SenseVoice 2024-07-17 | 240MB | 0.44s | 1.4s | 글자 몇 개 틀림 ("척려고", "자기아를") | O |
| `zipformer-ko` | Zipformer 한국어 2024-06-24 | 76MB | 0.21s | 1.3s | 1곳 틀림 ("다른지 마이와") → 핫워드로 교정 확인 | O |
| `moonshine-tiny-ko` | Moonshine tiny ko 2026-02-27 | 72MB | 0.43s | 0.5s | 5문장 정확 | X (바이트 토큰) |
| `whisper-small` | Whisper small | 376MB | 5.0s | 1.6s | 5문장 정확 | X |
| `whisper-turbo` | Whisper large-v3-turbo | 1,037MB | 7.4s | 2.4s | 끝에 단어 반복 환각 1건 | X |
| `dolphin-small` | Dolphin small CTC 2025-04-02 | 250MB | 0.50s | 0.7s | 2곳 틀림, 띄어쓰기·문장부호 없음 | O |
| `qwen3-asr` | Qwen3-ASR 0.6B 2026-03-25 | 983MB | 4.4s | 4.3s | 5문장 정확 | X |

- 제외: SenseVoice 2025-09-09 (`sense-voice-2509`). 같은 한국어 샘플을 언어 `yue` 로 인식하고 중국어 글자를 섞어 냄. `language="ko"` 를 줘도 같음
- 토큰 시각이 없는 모델은 화자 분리 결과로 구간을 나누지 못하고 구간 단위로만 화자를 붙인다 (말이 빨리 오가면 불리)
- Whisper 계열은 한 구간 30초 제한이 있어 VAD 최대 구간을 20초로 둔다

## 7. 화자 분리·역할 배정

### 처리 순서 (Android 와 같음)

| 단계 | 내용 |
|---|---|
| 화자 분리 | pyannote segmentation-3.0 + 화자 임베딩 + 임계값 군집. 화자 수를 모르므로 `num_clusters=-1`. 임계값이 클수록 클러스터가 적어짐 |
| 병합 (`merge.py`) | 토큰 시각이 있으면 토큰마다 클러스터를 붙여 화자가 바뀌는 곳에서 STT 구간을 나눔. 0.4초보다 짧은 조각은 이웃에 합침. 토큰 시각이 없으면 겹침이 가장 긴 클러스터 |
| 클러스터 대표 임베딩 | 클러스터 구간 오디오를 긴 것부터 최대 30초 이어 붙여 임베딩 하나 |
| 역할 배정 | 4절. 등록 임베딩과 같은 모델로 만든 대표 임베딩끼리 코사인 유사도 |

- 병합 규칙도 Android 와 같은 테스트 벡터로 대조: [parity/merge_cases.json](parity/merge_cases.json)
- 역할 배정 평가는 같은 녹음에 휴리스틱과 등록 임계값 여러 개(`enrolled@0.5` 등)를 모두 돌려 비교. 임계값 미만이면 휴리스틱으로 내려가고 낮은 신뢰로 표시

### 동작 확인 (2026-11-02)

- 모델 동봉 한국어 샘플 6개(다른 녹음 3종)로 임베딩 유사도와 화자 분리가 도는지만 확인. 임계값은 역할극 녹음으로 정한다

| 임베딩 | 차원 | 같은 녹음 묶음끼리 유사도 | 다른 화자와 유사도 | 31초 화자 분리 (PC) |
|---|---|---|---|---|
| `campplus` (3D-Speaker CAM++ zh-en) | 192 | 0.74 ~ 0.87 | 0.02 ~ 0.15 | 4.3s |
| `resnet34` (WeSpeaker VoxCeleb) | 256 | 0.68 ~ 0.88 | 0.46 ~ 0.56 | 10.3s |

- CAM++ 가 다른 화자를 더 확실히 떼어 놓고 더 빠름. 군집 임계값 0.5·0.7 모두 화자 2명으로 나눔. ResNet34 는 0.7 에서 한 명으로 합쳐짐
- 둘 다 한국어로 학습한 모델이 아님. 한국어 전용 화자 임베딩은 sherpa-onnx 릴리스에 없음 (2026-11-02)

### Nemotron 3 Diarization (S15P31C101-542)

| 단계 | 내용 |
|---|---|
| 화자 분리 | NeMo-Speech.cpp C API(`diar.h`), 스트리밍 + `v3-offline` preset. 프레임(10ms)마다 화자 8채널 확률 |
| 구간 (`probs_to_segments`) | 확률 0.5 초과가 이어지는 곳. 채널 번호 = 클러스터 (처음 말한 순서). C API 의 구간 함수는 후처리를 끌 수 없어 쓰지 않음 |
| diar-vad (`merge_turns`, `turn_clips`) | 같은 화자 0.3초 이내는 합치고 0.2초 미만은 버리고 20초에서 자름. 앞뒤 0.1초 여유를 두고 STT |
| 병합·역할 배정 | 위와 같음 (`merge.py`, 4절) |

- 규칙은 Android 와 같은 테스트 벡터로 대조: [parity/turn_cases.json](parity/turn_cases.json)
- 결과와 판단: [화자분리_Nemotron.md](화자분리_Nemotron.md)
