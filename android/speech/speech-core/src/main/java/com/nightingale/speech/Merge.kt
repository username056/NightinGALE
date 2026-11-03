package com.nightingale.speech

/**
 * STT 구간에 화자 분리 클러스터 붙이기. ai/stt-eval/merge.py 와 같은 규칙이다 (parity/merge_cases.json).
 *
 * 1. 토큰 시각이 있는 구간: 토큰마다 그 시각을 덮는 화자 구간의 클러스터(없으면 가장 가까운 구간)를 붙이고,
 *    클러스터가 바뀌는 곳에서 나눈다. [MIN_RUN_SEC] 보다 짧은 조각은 앞 조각(첫 조각이면 뒤 조각)에 합친다
 * 2. 토큰 시각이 없는 구간: 겹치는 시간이 가장 긴 클러스터. 겹침이 없으면 가장 가까운 화자 구간
 * 3. 화자 구간이 하나도 없으면 모두 클러스터 0
 * - 나눈 조각의 텍스트는 토큰을 이어 붙인 것. 나누지 않은 구간은 엔진 텍스트를 그대로 쓴다
 */
object Merge {
    const val MIN_RUN_SEC = 0.4

    private fun gap(t0: Double, t1: Double, d: Segment) = maxOf(0.0, d.start - t1, t0 - d.end)

    private fun overlap(s: Segment, d: Segment) = maxOf(0.0, minOf(s.end, d.end) - maxOf(s.start, d.start))

    /** 시각 t 의 클러스터. 여러 구간이 덮으면 먼저 시작한 쪽, 아무것도 없으면 가장 가까운 구간. */
    private fun clusterAt(t: Double, diar: List<Segment>): Int =
        diar.minWith(compareBy<Segment>({ gap(t, t, it) }, { it.start })).cluster!!

    fun join(pieces: List<String>): String =
        pieces.joinToString("").replace('▁', ' ').trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            .joinToString(" ")

    private class Run(val cluster: Int, var start: Double, val tokens: MutableList<Token>)

    fun attachClusters(stt: List<Segment>, diar: List<Segment>): List<Segment> {
        if (diar.isEmpty()) return stt.map { it.copy(cluster = 0) }
        val out = mutableListOf<Segment>()
        for (s in stt) {
            if (s.tokens.isEmpty()) {
                // 겹침 최대, 같으면 가까운 쪽, 그래도 같으면 먼저 시작한 쪽 (Python max 와 같은 순서로 첫 최대값)
                val best = diar.maxWith(
                    compareBy<Segment>({ overlap(s, it) }, { -gap(s.start, s.end, it) }, { -it.start }),
                )
                out += s.copy(cluster = best.cluster)
                continue
            }

            var runs = mutableListOf<Run>()
            for (tok in s.tokens) {
                val c = clusterAt(tok.start, diar)
                val last = runs.lastOrNull()
                if (last != null && last.cluster == c) last.tokens += tok else runs += Run(c, tok.start, mutableListOf(tok))
            }

            fun runLen(k: Int): Double = (if (k + 1 < runs.size) runs[k + 1].start else s.end) - runs[k].start

            var k = 0
            while (runs.size > 1 && k < runs.size) {
                if (runLen(k) < MIN_RUN_SEC) {
                    if (k == 0) {
                        runs[1].start = runs[0].start
                        runs[1].tokens.addAll(0, runs[0].tokens)
                    } else {
                        runs[k - 1].tokens += runs[k].tokens
                    }
                    runs.removeAt(k)
                    val merged = mutableListOf<Run>()
                    for (r in runs) {
                        val last = merged.lastOrNull()
                        if (last != null && last.cluster == r.cluster) last.tokens += r.tokens else merged += r
                    }
                    runs = merged
                    k = 0
                } else {
                    k++
                }
            }

            if (runs.size == 1) {
                out += s.copy(cluster = runs[0].cluster)
                continue
            }
            runs.forEachIndexed { i, r ->
                val end = if (i + 1 < runs.size) runs[i + 1].start else s.end
                out += Segment(if (i == 0) s.start else r.start, end, join(r.tokens.map { it.piece }), r.cluster, r.tokens.toList())
            }
        }
        return out
    }
}
