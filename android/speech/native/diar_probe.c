// diar.h C API 를 기기에서 직접 불러 프레임 확률을 파일로 저장한다 (S15P31C101-544).
// PC 기준 구현(ai/stt-eval/engines/nemotron_diarization.py NemotronDiarizer.frame_probs)과 같은 호출 순서.
//
//   diar_probe MODEL.gguf AUDIO.f32 OUT.f32 [PRESET]
//   AUDIO.f32: 16kHz 모노 float32 (리틀 엔디언) 원시 샘플
//   OUT.f32  : (프레임 수 x 화자 수) float32. 프레임 수·화자 수·프레임 길이·시간은 stdout 에 JSON 한 줄
#include <stdio.h>
#include <stdlib.h>
#include <time.h>

#include "nemo_speech/diar.h"

static double now_sec(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return ts.tv_sec + ts.tv_nsec / 1e9;
}

static int check(nemo_speech_asr_status st, const char* what) {
    if (st == 0) return 0;
    const char* err = nemo_speech_asr_last_error();
    fprintf(stderr, "%s 실패 (status %d): %s\n", what, (int)st, err ? err : "");
    return 1;
}

int main(int argc, char** argv) {
    if (argc < 4) {
        fprintf(stderr, "usage: %s MODEL.gguf AUDIO.f32 OUT.f32 [PRESET]\n", argv[0]);
        return 2;
    }
    FILE* f = fopen(argv[2], "rb");
    if (!f) { perror(argv[2]); return 1; }
    fseek(f, 0, SEEK_END);
    size_t n_samples = (size_t)ftell(f) / sizeof(float);
    fseek(f, 0, SEEK_SET);
    float* audio = malloc(n_samples * sizeof(float));
    if (fread(audio, sizeof(float), n_samples, f) != n_samples) { fprintf(stderr, "read failed\n"); return 1; }
    fclose(f);

    // 0·-1 은 preset 값 유지 (PC 와 같은 설정)
    nemo_speech_diar_model_config cfg = {
        .size = sizeof(cfg), .model_path = argv[1], .gpu = -1,
        .preset = argc > 4 ? argv[4] : "v3-offline",
        .chunk_frames = 0, .right_context_frames = 0, .left_context_frames = -1,
        .fifo_frames = 0, .spkcache_frames = 0, .update_period_frames = 0,
    };
    nemo_speech_diar_model* model = NULL;
    double t0 = now_sec();
    if (check(nemo_speech_diar_create(&cfg, &model), "nemo_speech_diar_create")) return 1;
    double t1 = now_sec();

    nemo_speech_diar_stream* stream = NULL;
    if (check(nemo_speech_diar_stream_open(model, &stream), "stream_open")) return 1;
    if (check(nemo_speech_diar_stream_push_f32(stream, audio, n_samples, 16000), "stream_push_f32")) return 1;
    if (check(nemo_speech_diar_stream_finish(stream), "stream_finish")) return 1;
    double t2 = now_sec();

    int32_t n_spk = nemo_speech_diar_num_speakers(model);
    int64_t start = nemo_speech_diar_frame_probs_start(stream);
    int64_t n = nemo_speech_diar_frame_count(stream) - start;
    size_t cap = (size_t)n * (size_t)n_spk;
    float* probs = malloc(cap * sizeof(float));
    if (check(nemo_speech_diar_frame_probs(stream, probs, cap), "frame_probs")) return 1;

    FILE* o = fopen(argv[3], "wb");
    if (!o) { perror(argv[3]); return 1; }
    fwrite(probs, sizeof(float), cap, o);
    fclose(o);

    printf("{\"frames\": %lld, \"speakers\": %d, \"framesStart\": %lld, \"frameSec\": %g, "
           "\"loadSec\": %.3f, \"diarizeSec\": %.3f, \"audioSec\": %.3f}\n",
           (long long)n, n_spk, (long long)start, nemo_speech_diar_seconds_per_frame(model),
           t1 - t0, t2 - t1, n_samples / 16000.0);

    nemo_speech_diar_stream_close(stream);
    nemo_speech_diar_destroy(model);
    free(probs);
    free(audio);
    return 0;
}
