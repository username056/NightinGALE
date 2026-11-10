package com.ssafy.nightingale.pattern.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;

/**
 * 이상행동 판정 한 건. WebSocket {@code pattern.detected} 의 payload 이자 스냅샷(API-04) {@code patterns} 의 항목이다.
 * 형식은 노션 API 명세서 'WebSocket 메시지' 절의 pattern.detected.
 *
 * @param emrPatientId EMR 환자 ID
 * @param findingId 판정 ID. 같은 판정을 다시 보내도 같은 값
 * @param item 판정 항목
 * @param level 판정 단계. change 만 경보가 따로 생긴다
 * @param baseline 평소 값(직전 14일 평균). 기준선 없이 나온 판정이면 null
 * @param current 판정 날의 값
 * @param unit 값의 단위(m/s, m)
 * @param startedOn 변화가 시작된 날짜(Asia/Seoul)
 * @param days 지속 일수. 카드의 "n일째"
 * @param quality 판정에 쓴 데이터의 품질
 * @param judgedFor 판정 대상 날짜(Asia/Seoul). 새벽 판정이면 전날
 * @param summary 카드·경보 배너에 그대로 보이는 문구 한 줄. 웹은 숫자로 문장을 만들지 않는다
 * @param replay 개발용 입구로 넣은 판정이면 true
 */
public record PatternFinding(
    @Schema(example = "P-0003") String emrPatientId,
    @Schema(example = "9b2e4c1a-0d4f-4a8e-9a51-3c2f1e6b7d10") String findingId,
    PatternItem item,
    PatternLevel level,
    @Schema(example = "0.92", nullable = true) Double baseline,
    @Schema(example = "0.71") double current,
    @Schema(example = "m/s") String unit,
    @Schema(example = "2026-11-10") LocalDate startedOn,
    @Schema(example = "3") int days,
    PatternQuality quality,
    @Schema(example = "2026-11-12") LocalDate judgedFor,
    @Schema(example = "보행 속도 0.92 → 0.71 m/s, 3일째") String summary,
    boolean replay) {}
