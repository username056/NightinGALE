package com.nightingale.speech

import java.time.Instant
import kotlin.math.floor

/**
 * 엔진 구간 → /api/captures 발화 목록 (기획서 5장). ai/stt-eval/to_capture.py 와 같은 규칙이다.
 *
 * - 빈 발화(공백만) 제거. 남은 발화가 없으면 [NoSpeechDetectedException]
 * - 시작 시각 순 정렬. 같은 화자(역할·클러스터 모두 같음)의 연속 구간은 간격이 [MERGE_GAP_SEC] 이하이면 합친다
 * - sequence 는 병합 후 배열 순서대로 1부터. startMs·endMs 는 병합한 구간의 시작·끝을 가장 가까운 ms 로 (floor(x + 0.5))
 * - speakerLabel 은 화자 분리 클러스터 + 1 (SPEAKER_1 부터). DICTATION 은 클러스터가 없어 SPEAKER_1
 * - confidence 는 쓰는 sherpa 모델이 주지 않아 null
 * - 역할을 휴리스틱으로 정했으면 모든 발화를 lowConfidenceSpeakerIndexes 에 넣는다 (NURSE 가 틀리면 나머지도 틀림)
 */
object ToCapture {
    const val MERGE_GAP_SEC = 1.0
    private val SPACES = Regex("\\s+")

    fun speakerLabel(cluster: Int?): String = "SPEAKER_${(cluster ?: 0) + 1}"

    private fun ms(sec: Double): Long = floor(sec * 1000 + 0.5).toLong().coerceAtLeast(0)

    private class Run(val role: Speaker, val cluster: Int?, val start: Double, var end: Double, val text: StringBuilder)

    fun convert(
        segments: List<Segment>,
        assignment: RoleAssign.Assignment,
        capturedAt: Instant,
        audioDiscarded: Boolean,
        mergeGap: Double = MERGE_GAP_SEC,
    ): CaptureResult {
        val merged = mutableListOf<Run>()
        for (s in segments.sortedBy { it.start }) {
            val text = s.text.replace(SPACES, " ").trim()
            if (text.isEmpty()) continue
            val role = assignment.roleOf(s.cluster)
            val last = merged.lastOrNull()
            if (last != null && last.role == role && last.cluster == s.cluster && s.start - last.end <= mergeGap) {
                last.end = maxOf(last.end, s.end)
                last.text.append(' ').append(text)
            } else {
                merged += Run(role, s.cluster, s.start, s.end, StringBuilder(text))
            }
        }
        if (merged.isEmpty()) throw NoSpeechDetectedException()

        val utterances = merged.mapIndexed { i, r ->
            Utterance(i + 1, speakerLabel(r.cluster), r.role, r.text.toString(), ms(r.start), ms(r.end))
        }
        val low = if (assignment.lowConfidence) utterances.indices.toList() else emptyList()
        return CaptureResult(capturedAt, utterances, low, audioDiscarded)
    }
}
