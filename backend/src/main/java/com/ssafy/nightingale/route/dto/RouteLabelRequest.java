package com.ssafy.nightingale.route.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 경로 판정에 대한 간호사 평가.
 *
 * @param label correct(판정이 맞음) / wrong(판정이 틀림) / usual(원래 그렇게 다니는 환자)
 * @param note 덧붙이는 말(예: "오후 휴게실 산책은 평소 일과"). 비워도 된다. 같은 환자의 다음 판정에 참고로 들어간다
 */
public record RouteLabelRequest(
    @Schema(description = "correct / wrong / usual", example = "usual")
        @NotNull(message = "label 을 입력하세요.")
        @Pattern(regexp = "correct|wrong|usual", message = "label 은 correct, wrong, usual 중 하나입니다.")
        String label,
    @Schema(nullable = true) @Size(max = 200, message = "note 는 200자 이내입니다.") String note) {}
