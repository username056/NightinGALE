package com.ssafy.nightingale.fall.detect;

import java.time.Instant;
import java.util.List;

/**
 * 판정 창 하나(기본 과거 5초, {@code nightingale.fall.window}).
 *
 * @param samples 창 안 샘플, 순번 오름차순
 * @param endSeq 마지막 샘플 순번. 경보 eventId 에 쓴다
 * @param endAt 마지막 샘플의 공통 시각. 경보 발생 시각·묶기 기준
 * @param clockBasis {@code endAt} 을 무엇으로 계산했는지
 * @param continuous 직전 창과 끊김 없이 이어졌는지. 재부팅·긴 공백 뒤 첫 창이면 false 라 연속 판정을 새로 센다
 */
public record AccelWindow(
    List<Sample> samples, long endSeq, Instant endAt, ClockBasis clockBasis, boolean continuous) {}
