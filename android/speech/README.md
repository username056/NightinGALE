# android/speech

- 온디바이스 STT·화자 분리 Gradle 프로젝트. 간호사 구술·대화 녹음을 서버 `/api/captures` 의 발화 목록으로 바꾼다
- 원칙: STT·화자 분리는 폰에서 처리한다 (S15P31C101-240). 이 모듈은 네트워크를 쓰지 않는다. 원본 음성 업로드는 앱이 한다 (차팅 v3)
- 모델 비교·선정은 PC 평가 [ai/stt-eval](../../ai/stt-eval/README.md) 에서, 기기 속도는 이 프로젝트의 벤치마크 앱에서

| 모듈 | 내용 | Jira |
|---|---|---|
| `speech-core` | 라이브러리. 녹음 파일 + 모드 → `CaptureResult`, 간호사 음성 등록 | S15P31C101-503 |
| `speech-benchmark` | Fold5 측정 앱. 후보 모델별 처리 시간·메모리·발열·배터리 | S15P31C101-502 |
| `native/` | Nemotron 3 Diarization 런타임(NeMo-Speech.cpp) arm64 빌드 스크립트와 JNI 래퍼. 결과 `.so` 는 `speech-core/src/main/jniLibs` 에 커밋한다 | S15P31C101-543 |
| `speech-nemotron-demo` | 녹음 → Nemotron 화자 분리 + SenseVoice 테스트 앱. swap·diar-vad 를 같은 녹음으로 비교 | S15P31C101-568 |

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
| `SherpaEngines.kt` | VAD·STT, pyannote 화자 분리, 화자 임베딩 | `engines/sherpa_*.py` |
| `nemotron/NemotronNative.kt` | Nemotron 화자 분리 (JNI). 기본 엔진 | `engines/nemotron_diarization.py` |
| `SpeakerTurns.kt` | Nemotron 프레임 확률 → 화자 구간 | `speaker_turns.py` |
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
| **스레드 4, 창 이동 0.25 (pyannote 기본값)** | **11.7s** | **13.8s** | 2 |

- 대화 모드 시간의 대부분은 화자 분리. STT 를 바꿔도 화자 분리 시간은 같다
- 창 이동 0.25 는 PC 에서 0.1 과 화자·역할 정확도가 같았고(15/18), 0.5 는 간호사·환자가 뒤바뀜
- 화자 임베딩은 ResNet34 를 기본으로 바꿨다. 이 녹음에서 CAM++ 는 2명을 4~6명으로 쪼갬

## 4. NeMo-Speech.cpp arm64 빌드 (S15P31C101-543)

Nemotron 3 Diarization(PC 검증: [화자분리_Nemotron.md](../../ai/stt-eval/화자분리_Nemotron.md))을 폰에서 돌리는 런타임. 공식 Android 빌드가 없어 NDK 로 직접 빌드한다.

```bash
cd android/speech/native
./build_nemo_speech.sh            # Docker 필요. 처음 한 번은 NDK(약 700MB)와 소스를 받는다
```

- Linux 컨테이너(`native/Dockerfile`, NDK r28c)에서 빌드해 Windows·macOS 어디서나 같은 결과
- 소스·중간 산출물은 `native/.cache/`, 결과는 `native/out/arm64-v8a/` (둘 다 gitignore)
- 설정: v0.3.0 (`20999cc`), android-31, CPU 만, `-march=armv8.2-a+dotprod+fp16`, 화자 분리만 (ASR·TTS·마이크 끔)
  - `GGML_PATCHED=OFF ./build_nemo_speech.sh` 로 업스트림 패치 없이 다시 빌드할 수 있다

| 결과 (`out/arm64-v8a/`) | 크기 | 용도 |
|---|---|---|
| `lib/libnemo_speech_asr_c.so` | 75KB | C API (`include/nemo_speech/diar.h`). JNI 가 부를 라이브러리 |
| `lib/libnemo_speech_asr.so` | 1.6MB | 모델 런타임 (SentencePiece 정적 포함) |
| `lib/libggml*.so` 3개 | 1.8MB | ggml CPU |
| `lib/libc++_shared.so` | 1.2MB | NDK C++ 런타임. sherpa-onnx AAR 에는 없어 겹치지 않는다 |
| `bin/nemo-speech` | 0.5MB | adb 확인용 CLI (`diarize`, `bench diarize`). APK 에는 안 넣음 |
| `bin/diar_probe` | 10KB | C API 로 프레임 확률을 파일로 저장 (`diar_probe.c`). PC 결과와 대조용 |

- `ABI=x86_64 ./build_nemo_speech.sh` 는 x86 에뮬레이터용(AVX2 필요)으로 빌드한다. case01 71초를 설치 직후 첫 처리 20.8초, 앱을 새로 시작하면 6.9초, 모델 로딩 뒤 4.6초에 처리 (이 PC 의 `Pixel_8`, 측정 횟수 적음). staff-app debug 빌드에만 들어간다
- 호스트에서 스크립트를 돌리면 `.so` 를 `speech-core/src/main/jniLibs/<ABI>` 로 복사한다. 앱을 빌드할 때는 Docker 가 필요 없다
- APK 에 넣을 `.so` 합계 약 4.7MB. 모델 `Nemotron-3-Diarization.q8_0.gguf` 107MB 는 따로
- 모든 `.so` 가 16KB 페이지 정렬(LOAD align `0x4000`, targetSdk 35+ 필수). 빌드 끝에 `out/arm64-v8a/BUILD_INFO.txt` 로 확인
- 빌드에서 고친 것
  - NDK 툴체인은 sysroot 밖을 찾지 않아 SentencePiece 경로를 직접 준다
  - SentencePiece 안의 protobuf-lite 가 Android 로그를 써서 `liblog` 를 링크
- Fold5 실행 (S15P31C101-544): case01 71초 화자 분리 3.6~4.4s (지금 pyannote 11.7s), 최대 RSS 150MB, 프레임 확률·화자 구간이 PC 와 같음. 자세한 내용은 [화자분리_Nemotron.md](../../ai/stt-eval/화자분리_Nemotron.md) 6절

## 5. Nemotron 녹음 테스트 앱 (S15P31C101-568)

폰에서 바로 녹음하고, 멈추면 그 녹음으로 화자 분리 + STT 를 돌려 화면에 보여 준다. 같은 녹음을 두 방식으로 처리해 위아래로 비교한다.

| 방식 | STT 구간 | 화자 |
|---|---|---|
| **swap** | Silero VAD 구간을 SenseVoice 로 (지금 speech-core 와 같음) | Nemotron 화자 구간을 시간으로 맞춰 붙임 (`Merge.attachClusters`) |
| diar-vad | Nemotron 화자 구간(`SpeakerTurns.mergeTurns`)을 SenseVoice 로 | 구간이 곧 화자 |

```bash
cd android/speech && ./gradlew :speech-nemotron-demo:installDebug
cd ../../ai/stt-eval && uv run python push_device.py --pkg com.nightingale.speech.nemotron --stt sense-voice --nemotron
```

- 녹음은 16kHz 모노 WAV 로 `files/recordings/` 에 남는다 (`adb pull` 로 가져올 수 있다). `files/wavs/` 의 파일(case01 등)도 다시 처리할 수 있다
- Nemotron 은 한 번만 돌리고 두 방식이 같은 화자 구간을 쓴다. 화면에 화자 분리·방식별 STT·모델 로딩 시간을 보인다
- 앱에 합칠 방식은 swap 으로 정했다 (6절). 이 앱은 방식 비교용으로 둔다
- Kotlin 은 `NemotronNative`(JNI) → `native/nemo_diar_jni.c` → `diar.h`. 호출 순서는 PC `NemotronDiarizer.frame_probs` 와 같다
- `SpeakerTurns.kt` 는 `ai/stt-eval/speaker_turns.py` 와 같은 규칙 (ParityTest 가 `parity/turn_cases.json` 으로 대조)

Fold5 결과 (2026-11-03)

| 녹음 | Nemotron 화자 분리 | swap STT | diar-vad STT |
|---|---|---|---|
| case01 (71초, 2명) | 3.7s | 1.7s (23구간) | 1.5s (24구간) |
| 직접 녹음 (26초, 3명 대화) | 1.2s | 0.9s | 0.6s |

- swap 은 지금 방식(대화 모드 전체 13.8s) 보다 빠르다: 화자 분리 + STT 약 5.4s
- 직접 녹음에서 diar-vad 는 끝 음절이 잘리고("아 맞아" → "아 어"), 겹친 화자 구간을 두 번 인식하고, 짧은 구간에서 SenseVoice 가 띄어쓰기를 깨거나 음절을 되풀이했다. swap 은 이런 문제가 없다
- 남은 문제는 SenseVoice 자체의 단어 오류다 (예: "폐공장 / 탐색" → "해공장 / 담색"). 같은 녹음에서 Whisper turbo 가 더 정확했지만 Fold5 에서 71초 녹음에 75.7s 걸린다 (3절)

## 6. staff-app 연동 결과 (2026-11-05)

- `speech-core` 기본값: Silero VAD + SenseVoice 2024-07-17 + Nemotron 3 Diarization (swap). `SpeechConfig.diarizer` 로 pyannote 를 고를 수 있다
- 벤치마크 앱도 이 기본값을 따른다. 대화 모드를 재려면 모델을 넣을 때 `--nemotron` 을 붙인다
- `staff-app` 은 방문 녹음이 끝나면 `CaptureQueue` 가 한 건씩 처리해 기록 탭에 발화 목록을 보여 주고, 원본 음성 업로드 뒤 `/api/captures` 로 접수한다

```bash
cd android/staff-app && ./gradlew :app:installDebug
cd ../../ai/stt-eval && uv run python push_device.py --pkg com.nightingale.staff --stt sense-voice --nemotron
```

| 입력 (앱에서 Fold5) | 디코딩 | STT | 화자 분리 | 전체 | PSS (처리 후) |
|---|---|---|---|---|---|
| case01 71초, m4a | 1.2s | 1.7s | 4.0s (Nemotron) | 6.9s | 711MB |
| case01 71초, WAV | 0.05s | 2.4s | 3.7s (Nemotron) | - | - |
| case01 반복 22.5분, m4a | 17.2s | 37.5s | 282s (pyannote) | 337s | 938MB |

- Nemotron 은 약 20분이 넘는 녹음을 처리하지 못해 pyannote 로 넘어간다. 22.5분 녹음에서 확인했다
- 모델 파일 합계 약 381MB (SenseVoice 240MB, Nemotron 107MB, ResNet34 27MB, pyannote 6MB, VAD 0.6MB). ResNet34 는 간호사 등록 대조와 pyannote 에만 쓴다
- 방문 녹음 원본은 접수 뒤 지운다. 전송에 실패하면 남겨 두고 기록 탭에서 다시 보낸다 (앱을 끄면 사라진다). debug 빌드 설정 탭의 "방문 녹음 원본 보관 (개발용)"을 켜면 `adb pull /sdcard/Android/data/com.nightingale.staff/files/recordings` 로 꺼낼 수 있다. 실제 환자에게 쓰지 않는다
- 로컬 서버로 시험 (S15P31C101-523). `cd backend && ./gradlew bootRun` 뒤 `adb reverse tcp:8080 tcp:8080`, `adb reverse tcp:9000 tcp:9000`. 앱 설정에서 가짜 서버를 끄고 주소를 `http://localhost:8080` 으로 두고 Mock EMR 시드 계정으로 로그인한다
- 시험 도구는 debug 빌드 설정 탭 "개발용"에 있다: 방문 녹음 시작·종료, `files/wavs` 파일 처리. wav 는 서버 허용 형식이 아니라 처리만 한다
- 2026-11-05 Fold5 → 로컬 서버: m4a 71초 접수 (발화 19개), 저장소를 멈춘 뒤 "다시 보내기"로 같은 ID 재접수 확인, 같은 `clientCaptureId` 재전송은 202 와 처음 접수 ID
- 태그 ID: 앱은 UWB 주소(`33:33`)를 보내고 서버 시드는 `patient-tag-01` 이라 환자가 자동 매칭되지 않는다. 방문 저장도 서버에서 아직 예시 응답이다
- 간호사가 말한 실제 대화와 UWB 근접 방문으로는 아직 확인하지 않았다
