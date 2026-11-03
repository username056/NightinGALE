package com.nightingale.speech

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** 서버 charting/Speaker.java 와 같은 값. UNKNOWN 은 화자 분리 라벨은 있지만 역할을 정하지 못한 경우. */
enum class Speaker { NURSE, PATIENT, UNKNOWN, OTHER }

/** 앱이 정해서 넘기는 입력 모드. 서버 계약에는 없다. 모듈이 추정하지 않는다. */
enum class Mode {
    /** 간호사–환자 대화. STT + 화자 분리 + 역할 배정 */
    DIALOGUE,

    /** 간호사 혼자 구술. 모든 발화 NURSE */
    DICTATION,
}

/** 토큰 하나의 시작 시각(녹음 시작 기준 초)과 조각. */
data class Token(val start: Double, val piece: String)

/** 엔진이 낸 구간. cluster 는 화자 분리의 익명 라벨(DICTATION 은 null). */
data class Segment(
    val start: Double,
    val end: Double,
    val text: String,
    val cluster: Int? = null,
    val tokens: List<Token> = emptyList(),
)

/** 서버 UtteranceDto 와 같은 필드. 시각은 녹음 시작 기준 ms. confidence 는 엔진이 주지 않으면 null. */
data class Utterance(
    val sequence: Int,
    val speakerLabel: String,
    val speaker: Speaker,
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val confidence: Double? = null,
)

/**
 * 앱에 넘기는 결과. 서버로는 [toJson] 의 capturedAt·utterances 만 간다.
 *
 * @property lowConfidenceSpeakerIndexes 화자 역할을 휴리스틱으로 정한 발화 위치. 앱 검토 화면 경고용
 * @property audioDiscarded 원본 음성 파일을 지웠는지. 앱의 폐기 상태 표시용
 */
data class CaptureResult(
    val capturedAt: Instant,
    val utterances: List<Utterance>,
    val lowConfidenceSpeakerIndexes: List<Int>,
    val audioDiscarded: Boolean,
) {
    /** /api/captures 요청 본문 중 모듈이 채우는 부분. clientCaptureId·templateType·candidateTagIds·alertId·audio 는 앱이 붙인다. */
    fun toJson(): JSONObject = JSONObject()
        .put("capturedAt", capturedAt.toString())
        .put("utterances", JSONArray(utterances.map {
            JSONObject().put("sequence", it.sequence).put("speakerLabel", it.speakerLabel).put("speaker", it.speaker.name)
                .put("text", it.text).put("startMs", it.startMs).put("endMs", it.endMs)
                .put("confidence", it.confidence ?: JSONObject.NULL)
        }))
}

/** 빈 발화를 지우고 나니 남은 발화가 없음. 앱은 서버로 보내지 않는다. */
class NoSpeechDetectedException : Exception("말소리가 없다")
