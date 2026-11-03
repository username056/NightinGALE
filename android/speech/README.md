# android/speech

- 온디바이스 STT·화자 분리 Gradle 프로젝트. 간호사 구술·대화 녹음을 서버 `/api/captures` 의 발화 목록으로 바꾼다
- 원칙: 음성은 폰에서만 처리하고 처리 후 지운다. 네트워크 권한 없음 (S15P31C101-240)
- 모델 비교·선정은 PC 평가 [ai/stt-eval](../../ai/stt-eval/README.md) 에서, 기기 속도는 이 프로젝트의 벤치마크 앱에서

| 모듈 | 내용 | Jira |
|---|---|---|
| `speech-core` | 라이브러리. 녹음 파일 + 모드 → `CaptureResult`, 간호사 음성 등록 | S15P31C101-503 |
| `speech-benchmark` | Fold5 측정 앱. 후보 모델별 처리 시간·메모리·발열·배터리 | S15P31C101-502 |

- 앱 담당자용 연동 방법: [docs/안드로이드/음성처리_모듈_연동_가이드.md](../../docs/안드로이드/음성처리_모듈_연동_가이드.md)
- 버전은 `staff-app` 과 같음 (AGP 9.4.1, Kotlin 2.2.10, minSdk 31, targetSdk 37). sherpa-onnx 2.0.1

```bash
cd android/speech
./gradlew :speech-core:testDebugUnitTest       # PC 와 같은 규칙인지 (공용 테스트 벡터), 서버 DTO 필드 대조
./gradlew :speech-benchmark:assembleDebug       # 벤치마크 APK (arm64 전용, 약 61MB)
```

- sherpa-onnx Android AAR 은 Maven 에 없어 `settings.gradle.kts` 의 ivy 저장소로 GitHub 릴리스에서 받는다 (Gradle 캐시)
- 단위 테스트는 JVM 에서 돈다. sherpa-onnx 네이티브 라이브러리는 기기에서만 돌아 엔진 동작은 벤치마크 앱으로 확인

## 1. speech-core 구조

| 파일 | 내용 | PC 대응 (`ai/stt-eval`) |
|---|---|---|
| `Contract.kt` | `Speaker`, `Mode`, `Utterance`, `CaptureResult.toJson()` | `contract.py` |
| `RoleAssign.kt` | 화자 역할 배정 | `role_assign.py` |
| `ToCapture.kt` | 빈 발화 제거·병합·`sequence`·`startMs`/`endMs`·`speakerLabel`·낮은 신뢰 | `to_capture.py` |
| `Merge.kt` | STT 구간에 화자 클러스터 붙이기 | `merge.py` |
| `SherpaEngines.kt` | VAD·STT, 화자 분리, 화자 임베딩 | `engines/sherpa_*.py` |
| `SpeechProcessor.kt` | 처리 순서, 원본 삭제, `CaptureOutcome`, `ProcessingTrace` | `pipeline.py` |
| `AudioDecoder.kt` | WAV 직접 읽기, 그 외 MediaCodec. 16kHz 모노로 리샘플 | `audio.py` |
| `NurseVoiceStore.kt` | 간호사 등록 임베딩. 앱 내부 저장소(백업 제외) | - |

- 역할 배정·변환·병합 규칙을 바꾸면 PC 코드와 `ai/stt-eval/parity/*.json` 을 같이 고친다. 양쪽 테스트가 같은 파일을 읽는다

## 2. 벤치마크 (M5)

### 준비

1. Fold5 개발자 옵션·USB 디버깅 켜고 PC 에 연결
2. APK 설치: `./gradlew :speech-benchmark:installDebug` (앱을 한 번 설치해야 기기 저장 폴더가 생김)
3. PC 에서 모델 받기: `cd ai/stt-eval && uv run python download_models.py`
4. 모델·테스트 wav 넣기: `uv run python push_device.py` (기본: STT 후보 전부 + `eval_data/audio/*`)
   - 일부만: `uv run python push_device.py --stt sense-voice zipformer-ko`
   - 기기 위치: `/sdcard/Android/data/com.nightingale.speech.benchmark/files/{models,wavs}`

### 측정

- 앱에서 STT 모델·모드·화자 임베딩·wav·연속 횟수(1/3/10)·스레드 수를 고르고 실행
- 간호사 등록 음성을 쓰려면 등록용 wav 를 고르고 "이 wav 로 간호사 등록" 을 먼저 누른다
- 측정 조건: 충전기 분리, 화면 켜 둠, 다른 앱 종료. 발열 비교는 같은 실내 온도에서

| 항목 | 방법 |
|---|---|
| 처리 시간 | 녹음 파일 → `CaptureOutcome` 까지 (디코딩·STT·화자 분리·임베딩 단계별 포함) |
| 모델 로딩 | 엔진을 처음 만들 때 걸린 시간 (STT, 화자 분리, 임베딩 따로) |
| 최대 메모리 | 처리 중 200ms 마다 `Debug.getPss()` 의 최대값 |
| 연속 처리 성능 저하 | 같은 wav 를 10회 연속 처리하며 회차별 시간과 `PowerManager` 발열 상태·여유(headroom) |
| 배터리 | 시리즈 전후 잔량(%)과 `BATTERY_PROPERTY_CHARGE_COUNTER` 차이(µAh). 충전 중이면 의미 없음 |
| 모델 크기 | 실제로 불러온 모델 파일 합 |

### 결과 모으기

```bash
adb pull /sdcard/Android/data/com.nightingale.speech.benchmark/files/results ai/stt-eval/runs/device
cd ai/stt-eval
uv run python compare_device.py runs/device/*.json      # 같은 wav 를 PC 에서 돌려 텍스트 일치 확인
```

- 결과 JSON: 기기·SoC, 모델, 회차별 시간·PSS·발열, 첫 회 발화 목록(`capture`)
- PC 비교는 텍스트 CER(0 이면 완전 일치)과 화자 순서. 등록 음성·핫워드는 PC 에서 같게 재현하지 않아 끄고 비교한다

## 3. Fold5 측정 결과 (2026-11-02)

- 기기: Galaxy Z Fold5 (SM-F946N, Snapdragon 8 Gen 2), 스레드 4, USB 연결 상태(배터리 값은 의미 없음)
- 입력: 역할극 case01 한 건 (간호사–환자 대화 71초). **녹음 1건이라 경향만 본다**
- 정확도(CER)는 같은 녹음을 PC 에서 잰 값 (`ai/stt-eval runner.py stt`). 기기와 PC 텍스트 차이는 CER 0.02 수준

### STT 만 (구술 모드, 3회 평균)

| STT | 처리 시간 | RTF | 최대 메모리(PSS) | 모델 파일 | 로딩 | CER (PC) |
|---|---|---|---|---|---|---|
| SenseVoice | 2.0s | 0.03 | 491MB | 240MB | 0.9s | 0.170 |
| Zipformer 한국어 | 2.3s | 0.03 | 428MB | 76MB | 1.5s | 0.287 (핫워드 0.253) |
| Moonshine tiny ko | 2.3s | 0.03 | 330MB | 72MB | 0.5s | 0.283 |
| Dolphin small | 4.8s | 0.07 | 557MB | 250MB | 0.6s | 0.253 |
| Qwen3-ASR 0.6B | 26.2s | 0.37 | 1,862MB | 983MB | 3.0s | 0.162 |
| Whisper small | 27.1s | 0.38 | 1,019MB | 375MB | 1.2s | 0.192 |
| Whisper turbo | 75.7s | 1.07 | 1,702MB | 1,037MB | 2.0s | 0.143 |

- 연속 3회 처리에서 시간이 늘지 않음. 발열 상태는 무거운 모델에서 2(보통)까지

### 화자 분리 포함 (대화 모드, SenseVoice + ResNet34)

| 설정 | 화자 분리 | 전체 | 화자 수 |
|---|---|---|---|
| 스레드 1, 창 이동 0.1 (처음 설정) | 34.9s | 36.5s | 2 (정답 2) |
| 스레드 4, 창 이동 0.1 | 28.6s | 31.1s | 2 |
| **스레드 4, 창 이동 0.25 (현재 기본)** | **11.7s** | **13.8s** | 2 |

- 대화 모드 시간의 대부분은 화자 분리. STT 를 바꿔도 화자 분리 시간은 같다
- 창 이동 0.25 는 PC 에서 0.1 과 화자·역할 정확도가 같았고(15/18), 0.5 는 간호사·환자가 뒤바뀜
- 화자 임베딩은 ResNet34 를 기본으로 바꿨다. 이 녹음에서 CAM++ 는 2명을 4~6명으로 쪼갬
