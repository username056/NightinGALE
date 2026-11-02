package com.ssafy.nightingale.fall.detect;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 가속도 샘플 하나. 낙상 AI 요청(FD-02)에도 이 형식 그대로 들어간다.
 *
 * @param seq 부팅 안 순번
 * @param tMs 태그 단조 시각(ms)
 * @param ax x축 가속도(g)
 */
public record Sample(long seq, @JsonProperty("tMs") long tMs, double ax, double ay, double az) {}
