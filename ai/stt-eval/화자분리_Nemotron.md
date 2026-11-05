# Nemotron 3 Diarization 화자 분리 PC 검증 (S15P31C101-542)

- 작성일: 2026-11-03
- 작성자: 유현석
- 목적: 지금 선정안([모델_선정.md](모델_선정.md) 4절, pyannote + ResNet34 군집)의 화자 분리를 [nvidia/Nemotron-3-Diarization](https://huggingface.co/nvidia/Nemotron-3-Diarization) 으로 바꾸거나, VAD 자리까지 맡겼을 때 나아지는지 본다
- 데이터: case01 한 건 (간호사–환자 71초, 조용한 방, 30cm). **녹음 1건이라 경향만 본다**
- 환경: 1~5절은 PC CPU. Fold5 실행 결과는 6절 (S15P31C101-543·544)

## 1. 모델과 실행 경로

| 항목 | 내용 |
|---|---|
| 모델 | Nemotron-3-Diarization (약 1억 파라미터 Transformer, 2026-09-23 공개, OpenMDW 1.1). 화자 최대 8명, 처음 말한 순서로 번호 |
| 파일 | `Nemotron-3-Diarization.q8_0.gguf` 107MB (HF 리비전 `f667ed7`) |
| 런타임 | [NeMo-Speech.cpp](https://github.com/NVIDIA/NeMo-Speech.cpp) v0.3.0 (Apache-2.0, ggml 기반). PC 는 공식 CPU 빌드, Android 는 직접 크로스 컴파일 (-543) |
| 부르는 방식 | C API `diar.h` 를 ctypes 로 (`engines/nemotron_diarization.py`). Android 도 같은 함수를 JNI 로 부른다 |
| 설정 | 스트리밍 + `v3-offline` preset (30.4초 버퍼). 프레임 확률을 받아 0.5 로 구간화 (`speaker_turns.py`) |

- 한국어는 학습·평가 목록에 없다. 이 녹음에서는 문제없었다
- sherpa-onnx 는 지원하지 않고 공식 ONNX 도 없다

## 2. 비교한 방식

| 이름 | STT 구간 | STT | 화자 분리 |
|---|---|---|---|
| 지금 방식 | Silero VAD | SenseVoice | pyannote + ResNet34 군집 0.5 → 병합 |
| swap | Silero VAD | SenseVoice | **Nemotron** → 병합 |
| diar-vad | **Nemotron 화자 구간** (`merge_turns`) | 구간마다 SenseVoice | Nemotron |

- 역할 배정은 모두 휴리스틱 (등록 음성 없음)

```bash
uv run python download_models.py nemotron-diar nemo-speech
uv run python runner.py stt --engines sense-voice,sense-voice@nemotron --cases case01 --offline
uv run python runner.py dialogue --stt sense-voice --embeddings resnet34 --cluster-thresholds 0.5 --cases case01
uv run python runner.py dialogue --stt sense-voice,sense-voice@nemotron --diarizer nemotron --embeddings resnet34 --cases case01
```

## 3. 결과 (C API, q8_0 GGUF)

| 방식 | 화자 수 | 발화 클러스터 정확도 | 역할 정확도 | 환자 오배정 | CER | 화자 분리 (PC, 71초) |
|---|---|---|---|---|---|---|
| 지금 방식 | 2/2 | 15/18 | 15/18 | 2/9 (+간호사→환자 1) | 0.170 | 3.3s |
| swap | 2/2 | **18/18** | **18/18** | **0/9** | 0.170 | **2.3s** |
| diar-vad | 2/2 | **18/18** | **18/18** | **0/9** | 0.174 | 2.3s (STT 단계에 포함) |

- 지금 방식이 틀린 3건: #1·#3 환자 대답이 간호사로, #6 간호사 발화가 환자로. Nemotron 은 틀린 발화가 없다
- CER 은 지금 방식과 같은 수준이다. 숫자 10/11, 식별 정보 2/3, 용어 2/6 모두 그대로 ("303호", 체온·혈압·콜벨·혈압약 놓침)
- 화자 분리 시간은 모델 로딩 포함. NeMo-Speech.cpp CPU 스레드는 4 (런타임 고정값)

## 4. 앞서 확인한 것 (2026-11-03, test/nemotron-asr 브랜치)

### transformers(PyTorch F32)

- transformers 5.22.1 + torch CPU 로 같은 비교를 먼저 했다. 역할은 오프라인·스트리밍(1.04초 버퍼) 모두 18/18
- 화자 분리 1.2초(오프라인), 22.9초(스트리밍). 스트리밍은 청크마다 forward 를 따로 돌려 느리다. 녹음 후 처리하는 지금 흐름에는 오프라인이면 된다
- diar-vad CER 이 0.147 로 나왔지만 **개선으로 보지 않는다**: 거의 같은 구간(아래 GGUF, 프레임 99.3% 일치)으로 다시 돌리면 0.166~0.174. 구간 경계가 조금만 달라도 CER 이 0.02~0.05 움직인다

### NeMo-Speech.cpp CLI 와 q8_0 양자화

| 설정 | 구간 | PyTorch 와 프레임 일치 | 역할 | diar-vad CER | 실행 시간 (로딩 포함) | 최대 메모리 |
|---|---|---|---|---|---|---|
| v3-offline, CLI 기본 후처리 | 20 | 86.8% | 18/18 | 0.192 | 2.1~2.3s | 152MB |
| v3-streaming, CLI 기본 후처리 | 20 | 86.8% | 18/18 | 0.185 | 23s | 203MB |
| **v3-offline, 후처리 끔** | 24 | **99.3%** | **18/18** | 0.174 | 2.1~2.3s | 152MB |

- **q8_0 양자화로 결과가 바뀌지 않는다**: 후처리를 끄면 PyTorch F32 와 구간 수가 같고 프레임 99.3% 가 같다
- **기본 후처리는 쓰지 않는다**: 구간 앞뒤를 늘리고 짧은 쉼을 메워 두 발화를 한 구간으로 합친다. 그러면 SenseVoice 가 "어어요", "주세요세요"처럼 음절을 되풀이해 CER 이 0.192 로 나빠졌다
  - C API 의 `nemo_speech_diar_segmentation_config` 는 0·음수를 "기본값 유지"로 받아 후처리를 끌 수 없다. 그래서 프레임 확률(`nemo_speech_diar_frame_probs`)을 받아 직접 구간화한다

## 5. 판단

- 정확도는 분명히 낫다. 지금 선정안의 약점인 "환자 짧은 대답이 간호사로 묶임"이 이 녹음에서는 사라졌다. PyTorch·GGUF, 오프라인·스트리밍, swap·diar-vad 모두 같은 결과
- **앱에는 swap 을 쓴다 (2026-11-05)**: 처음에는 diar-vad 를 1순위로 봤지만, 직접 녹음에서 끝 음절 잘림·겹친 구간 중복 인식이 나왔다 ([android/speech README 5절](../../android/speech/README.md)). 간호사 등록 대조에는 ResNet34(27MB)가 계속 필요하다 (Nemotron 화자 번호는 녹음 안에서만 유효)
- Fold5 에서 PC 와 같은 결과를 내고 화자 분리가 11.7초 → 약 4초로 줄었다 (6절)

| 항목 | 상태 |
|---|---|
| 폰 실행 | 직접 크로스 컴파일로 해결 (-543, `android/speech/native`). 업스트림이 바뀌면 다시 빌드해야 한다 |
| 앱 연동 | 완료 ([android/speech README 6절](../../android/speech/README.md)). 모델 107MB 배포는 시연 때 adb |
| 모델 크기 | q8_0 107MB. 지금 pyannote 6MB 보다 101MB 늘어난다 |
| 3인 대화·소음·먼 거리 | case02~04 녹음 없음 |
| 말 겹침 | case01 은 겹침 0초. 겹치면 구간도 겹쳐 diar-vad 에서 같은 소리가 두 번 인식될 수 있다 |

## 6. Fold5 실행 (S15P31C101-544)

- 기기: Galaxy Z Fold5 (SM-F946N, Snapdragon 8 Gen 2), adb 셸에서 실행. 앱이 아니라 명령행이다
- 빌드: `android/speech/native/build_nemo_speech.sh` 결과 (v0.3.0, CPU, `armv8.2-a+dotprod+fp16`, 스레드 4)
- 확인 도구: `diar_probe` (같은 폴더 `diar_probe.c`). PC `NemotronDiarizer.frame_probs` 와 같은 C API 호출 순서로 프레임 확률을 파일로 저장
- 입력: case01 을 PC `audio.load` 로 읽은 같은 float32 샘플

| 항목 | Fold5 | PC (같은 C API) |
|---|---|---|
| 화자 분리 (71초) | **3.6~4.4s** (5회, 뒤로 갈수록 느려짐) | 3.3s |
| 모델 로딩 | 5~17ms (mmap) | 6ms |
| 최대 메모리 (RSS) | 150MB | - |
| 같은 입력 반복 | 5회 결과 바이트 단위로 같음 | |

- **PC 와 같은 결과**: 프레임 확률 차이 최대 0.014, 평균 0.00003. 0.5 로 자르면 7,112 프레임 × 8 화자 모두 같고, 화자 구간 24개와 diar-vad 구간 24개가 PC 와 똑같다. 그래서 역할 18/18 도 그대로다 (STT 가 같으므로)
- CLI(`nemo-speech diarize`, 기본 후처리)도 PC 와 구간 20개가 같다. 경계 차이는 최대 1프레임(10ms)
- **지금 방식보다 빠르다**: 지금 Fold5 화자 분리(pyannote + ResNet34 군집) 11.7s → 약 4s. 대화 모드 전체 13.8s 중 화자 분리가 대부분이었다
  - diar-vad 로 가면 Silero VAD 도 빠진다. 간호사 등록 대조용 ResNet34 임베딩은 남는다
- `+i8mm` 으로 빌드해도 3.6~4.3s 로 차이가 없어 기본값은 그대로 둔다 (지원하는 폰이 더 많다)
- 메모리 150MB 는 명령행 프로세스 전체 RSS 다. 앱 벤치마크의 PSS 와 재는 방법이 달라 바로 비교하지 않는다
- 연속 처리 시 발열·배터리는 앱 연동 뒤 벤치마크 앱으로 잰다

```bash
cd android/speech/native && ./build_nemo_speech.sh
D=/data/local/tmp/nemo   # Git Bash 는 MSYS_NO_PATHCONV=1 필요
adb shell mkdir -p $D/lib && adb push out/arm64-v8a/lib/. $D/lib/ && adb push out/arm64-v8a/bin/diar_probe $D/
adb push ../../../ai/stt-eval/models/Nemotron-3-Diarization.q8_0.gguf $D/
# case01.f32: PC 에서 audio.load(case01.wav) 를 float32 로 저장 (numpy .tofile)
adb push case01.f32 $D/
adb shell "cd $D && LD_LIBRARY_PATH=$D/lib ./diar_probe Nemotron-3-Diarization.q8_0.gguf case01.f32 probs.f32"
```
