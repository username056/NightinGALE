// diar.h C API 를 Kotlin 에서 부르는 JNI 래퍼 (S15P31C101-568). Kotlin 쪽은 speech-nemotron-demo 의 NemotronNative.
// 호출 순서는 PC 기준 구현(ai/stt-eval/engines/nemotron_diarization.py)과 같다. 실패하면 RuntimeException.
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>

#include "nemo_speech/diar.h"

static void throw_last(JNIEnv* env, const char* what, nemo_speech_asr_status st) {
    const char* err = nemo_speech_asr_last_error();
    char msg[512];
    snprintf(msg, sizeof(msg), "%s 실패 (status %d): %s", what, (int)st, err ? err : "");
    (*env)->ThrowNew(env, (*env)->FindClass(env, "java/lang/RuntimeException"), msg);
}

JNIEXPORT jlong JNICALL
Java_com_nightingale_speech_nemotron_NemotronNative_create(JNIEnv* env, jclass cls, jstring jmodel, jstring jpreset) {
    const char* model_path = (*env)->GetStringUTFChars(env, jmodel, NULL);
    const char* preset = (*env)->GetStringUTFChars(env, jpreset, NULL);
    // 0·-1 은 preset 값 유지
    nemo_speech_diar_model_config cfg = {
        .size = sizeof(cfg), .model_path = model_path, .gpu = -1, .preset = preset,
        .chunk_frames = 0, .right_context_frames = 0, .left_context_frames = -1,
        .fifo_frames = 0, .spkcache_frames = 0, .update_period_frames = 0,
    };
    nemo_speech_diar_model* model = NULL;
    nemo_speech_asr_status st = nemo_speech_diar_create(&cfg, &model);
    (*env)->ReleaseStringUTFChars(env, jmodel, model_path);
    (*env)->ReleaseStringUTFChars(env, jpreset, preset);
    if (st != 0) {
        throw_last(env, "nemo_speech_diar_create", st);
        return 0;
    }
    return (jlong)(intptr_t)model;
}

JNIEXPORT void JNICALL
Java_com_nightingale_speech_nemotron_NemotronNative_destroy(JNIEnv* env, jclass cls, jlong handle) {
    if (handle) nemo_speech_diar_destroy((nemo_speech_diar_model*)(intptr_t)handle);
}

JNIEXPORT jint JNICALL
Java_com_nightingale_speech_nemotron_NemotronNative_numSpeakers(JNIEnv* env, jclass cls, jlong handle) {
    return nemo_speech_diar_num_speakers((nemo_speech_diar_model*)(intptr_t)handle);
}

JNIEXPORT jdouble JNICALL
Java_com_nightingale_speech_nemotron_NemotronNative_secondsPerFrame(JNIEnv* env, jclass cls, jlong handle) {
    return nemo_speech_diar_seconds_per_frame((nemo_speech_diar_model*)(intptr_t)handle);
}

// 16kHz 모노 샘플 → 프레임 순서 확률 [프레임 수 * 화자 수]
JNIEXPORT jfloatArray JNICALL
Java_com_nightingale_speech_nemotron_NemotronNative_frameProbs(JNIEnv* env, jclass cls, jlong handle, jfloatArray jaudio) {
    nemo_speech_diar_model* model = (nemo_speech_diar_model*)(intptr_t)handle;
    nemo_speech_diar_stream* stream = NULL;
    nemo_speech_asr_status st = nemo_speech_diar_stream_open(model, &stream);
    if (st != 0) {
        throw_last(env, "stream_open", st);
        return NULL;
    }
    jsize n_samples = (*env)->GetArrayLength(env, jaudio);
    jfloat* audio = (*env)->GetFloatArrayElements(env, jaudio, NULL);
    st = nemo_speech_diar_stream_push_f32(stream, audio, (size_t)n_samples, 16000);
    (*env)->ReleaseFloatArrayElements(env, jaudio, audio, JNI_ABORT);
    if (st == 0) st = nemo_speech_diar_stream_finish(stream);
    if (st != 0) {
        nemo_speech_diar_stream_close(stream);
        throw_last(env, "stream_push/finish", st);
        return NULL;
    }
    int64_t start = nemo_speech_diar_frame_probs_start(stream);
    if (start != 0) { // 약 20분 넘는 녹음. 앞부분 확률이 버려져 프레임 시각이 어긋난다
        nemo_speech_diar_stream_close(stream);
        (*env)->ThrowNew(env, (*env)->FindClass(env, "java/lang/IllegalStateException"), "녹음이 너무 길다 (frame_probs_start != 0)");
        return NULL;
    }
    size_t cap = (size_t)nemo_speech_diar_frame_count(stream) * (size_t)nemo_speech_diar_num_speakers(model);
    float* probs = malloc(cap * sizeof(float));
    st = nemo_speech_diar_frame_probs(stream, probs, cap);
    nemo_speech_diar_stream_close(stream);
    if (st != 0) {
        free(probs);
        throw_last(env, "frame_probs", st);
        return NULL;
    }
    jfloatArray out = (*env)->NewFloatArray(env, (jsize)cap);
    (*env)->SetFloatArrayRegion(env, out, 0, (jsize)cap, probs);
    free(probs);
    return out;
}
