package com.nightingale.speech

import kotlin.math.sqrt

/**
 * 화자 역할 배정 (기획서 5장). ai/stt-eval/role_assign.py 와 같은 규칙이다 (parity/capture_cases.json).
 *
 * DIALOGUE
 * 1. 간호사 등록 임베딩과 가장 비슷한 클러스터가 임계값 이상이면 NURSE
 * 2. 아니면 휴리스틱: 질문형 문장 비율이 가장 높은 클러스터, 없거나 동률이면 첫 발화자를 NURSE. 이때 낮은 신뢰
 * 3. 나머지 중 발화 시간이 가장 긴 클러스터 → PATIENT
 * 4. 그 외 → OTHER (의사·보호자 등 제3자)
 * - 불확실하다고 OTHER 로 보내지 않는다. 환자 발화가 OTHER 가 되면 서버의 환자 호소·식별에서 빠진다
 * - 배정 결과에 없는 클러스터는 UNKNOWN. 휴리스틱으로 정한 역할은 그대로 두고 lowConfidence 로만 표시한다
 *
 * DICTATION: 모든 발화 NURSE
 */
object RoleAssign {
    /** 등록 음성 유사도 임계값. 임베딩 모델에 따라 달라 PC 평가(M3)에서 정한다. */
    const val DEFAULT_THRESHOLD = 0.5

    // 문장 끝 질문형 어미 또는 의문사. 문장부호가 없는 엔진도 있어 '?' 만 보지 않는다. '주세요'는 요청이라 뺀다
    private val QUESTION_END = Regex("""(\?|까요?|나요|가요|(?<!주)세요|셨어요|습니까|는지요)[\s.!?]*$""")
    private val QUESTION_WORD = Regex("(어디|언제|어떻게|어떠|얼마나|몇|무슨|뭐|왜|괜찮으)")

    enum class Method { DICTATION, ENROLLED, HEURISTIC }

    data class Assignment(
        val roles: Map<Int, Speaker>,
        val method: Method,
        val nurseSimilarity: Map<Int, Double> = emptyMap(),
    ) {
        val lowConfidence: Boolean get() = method == Method.HEURISTIC

        fun roleOf(cluster: Int?): Speaker =
            if (method == Method.DICTATION) Speaker.NURSE
            else roles[cluster] ?: Speaker.UNKNOWN
    }

    fun isQuestion(text: String): Boolean {
        val t = text.trim()
        return QUESTION_END.containsMatchIn(t) || QUESTION_WORD.containsMatchIn(t)
    }

    fun cosine(a: FloatArray, b: FloatArray): Double {
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            dot += a[i].toDouble() * b[i]
            na += a[i].toDouble() * a[i]
            nb += b[i].toDouble() * b[i]
        }
        return dot / (sqrt(na) * sqrt(nb) + 1e-12)
    }

    fun assign(
        segments: List<Segment>,
        mode: Mode,
        clusterEmbeddings: Map<Int, FloatArray> = emptyMap(),
        nurseEmbedding: FloatArray? = null,
        threshold: Double = DEFAULT_THRESHOLD,
    ): Assignment {
        if (mode == Mode.DICTATION) return Assignment(emptyMap(), Method.DICTATION)
        require(segments.all { it.cluster != null }) { "DIALOGUE 구간은 모두 클러스터가 있어야 한다" }

        val ordered = segments.sortedBy { it.start }
        val clusters = ordered.map { it.cluster!! }.distinct() // 첫 발화 순
        if (clusters.isEmpty()) return Assignment(emptyMap(), Method.HEURISTIC)

        val sims = linkedMapOf<Int, Double>()
        if (nurseEmbedding != null) {
            for (c in clusters) clusterEmbeddings[c]?.let { sims[c] = cosine(it, nurseEmbedding) }
        }

        val nurse: Int
        val method: Method
        val best = sims.entries.maxByOrNull { it.value } // 동률이면 첫 번째
        if (best != null && best.value >= threshold) {
            nurse = best.key
            method = Method.ENROLLED
        } else {
            val ratio = clusters.associateWith { c ->
                val texts = ordered.filter { it.cluster == c && it.text.isNotBlank() }.map { it.text }
                if (texts.isEmpty()) 0.0 else texts.count(::isQuestion).toDouble() / texts.size
            }
            val top = ratio.values.max()
            val leaders = clusters.filter { ratio[it] == top }
            nurse = if (top > 0 && leaders.size == 1) leaders[0] else clusters[0]
            method = Method.HEURISTIC
        }

        val roles = linkedMapOf(nurse to Speaker.NURSE)
        val rest = clusters.filter { it != nurse }
        if (rest.isNotEmpty()) {
            // 발화 시간, 같으면 글자 수. 동률이면 먼저 말한 쪽 (maxWith 는 첫 최대값)
            val amount = rest.associateWith { c ->
                val segs = ordered.filter { it.cluster == c }
                segs.sumOf { it.end - it.start } to segs.sumOf { it.text.trim().length }
            }
            val patient = rest.maxWith(compareBy({ amount[it]!!.first }, { amount[it]!!.second }))
            for (c in rest) roles[c] = if (c == patient) Speaker.PATIENT else Speaker.OTHER
        }
        return Assignment(roles, method, sims)
    }
}
