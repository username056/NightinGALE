package com.nightingale.speech

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Nemotron 3 Diarization 프레임 확률 → 화자 구간 → STT 입력 구간. ai/stt-eval/speaker_turns.py 와 같은 규칙
 * (parity/turn_cases.json).
 *
 * - [probsToSegments]: 화자 채널마다 확률이 threshold 를 넘는 프레임이 이어지는 곳을 한 구간으로. 채널 번호가 곧 클러스터
 * - [mergeTurns] (diar-vad): 같은 화자가 maxGap 이내로 이어 말하면 합치고, minLen 보다 짧으면 버리고, maxLen 보다 길면 자른다
 * - [turnClips]: STT 에 넣을 샘플 범위. 앞뒤로 pad 씩 늘리고 녹음 범위로 자른다
 */
object SpeakerTurns {
    const val THRESHOLD = 0.5
    const val MAX_GAP_SEC = 0.3
    const val MIN_LEN_SEC = 0.2
    const val MAX_LEN_SEC = 20.0
    const val CLIP_PAD_SEC = 0.1
    private const val EPS = 1e-6 // 경계값 비교의 부동소수 오차 (1.3 - 1.0 = 0.30000000000000004)

    /** Python round(x, 3) 과 같은 값 (이진수 값 그대로 반올림, 동점은 짝수). */
    private fun round3(x: Double): Double = BigDecimal(x).setScale(3, RoundingMode.HALF_EVEN).toDouble()

    /** probs: 프레임 순서(frame-major) [프레임 수 * 화자 수]. 시작 시각 순, 같으면 채널 순. */
    fun probsToSegments(probs: FloatArray, numSpeakers: Int, frameSec: Double, threshold: Double = THRESHOLD): List<Segment> {
        val frames = probs.size / numSpeakers
        val out = mutableListOf<Segment>()
        for (spk in 0 until numSpeakers) {
            var start = -1
            for (f in 0..frames) {
                val on = f < frames && probs[f * numSpeakers + spk] > threshold
                if (on && start < 0) start = f
                if (!on && start >= 0) {
                    out += Segment(round3(start * frameSec), round3(f * frameSec), "", spk)
                    start = -1
                }
            }
        }
        return out.sortedWith(compareBy({ it.start }, { it.cluster }))
    }

    fun mergeTurns(
        diar: List<Segment>,
        maxGap: Double = MAX_GAP_SEC,
        minLen: Double = MIN_LEN_SEC,
        maxLen: Double = MAX_LEN_SEC,
    ): List<Segment> {
        val merged = mutableListOf<Segment>()
        for (d in diar.sortedWith(compareBy({ it.start }, { it.cluster }))) {
            val last = merged.lastOrNull()
            if (last != null && last.cluster == d.cluster && d.start - last.end <= maxGap + EPS) {
                merged[merged.size - 1] = Segment(last.start, max(last.end, d.end), "", last.cluster)
            } else {
                merged += Segment(d.start, d.end, "", d.cluster)
            }
        }
        val out = mutableListOf<Segment>()
        for (m in merged) {
            if (m.end - m.start < minLen - EPS) continue
            var t = m.start
            while (t < m.end - EPS) {
                out += Segment(round3(t), round3(min(m.end, t + maxLen)), "", m.cluster)
                t += maxLen
            }
        }
        return out
    }

    /** [(시작 샘플, 끝 샘플)]. 가장 가까운 샘플로 반올림 (floor(x + 0.5), Python 과 같게). */
    fun turnClips(turns: List<Segment>, nSamples: Int, sampleRate: Int, pad: Double = CLIP_PAD_SEC): List<Pair<Int, Int>> {
        fun at(sec: Double) = floor(sec * sampleRate + 0.5).toInt()
        return turns.map { max(0, at(it.start - pad)) to min(nSamples, at(it.end + pad)) }
    }
}
