package com.ssafy.nightingale.ward.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/**
 * 관리자 조정값. 바꾸면 배치 버전(configVersion)이 새로 생긴다.
 *
 * <p>요청에서 비운 값은 현재 활성 버전의 값을 그대로 쓴다(활성 버전이 없으면 {@link #DEFAULTS}).
 *
 * @param bedRadiusM 침상 반경(m). 환자가 이 안에 있으면 침상에 있다고 본다
 * @param approachRadiusM 출입문 접근 반경(m). 환자가 이 안에 들어오면 이탈 접근으로 본다
 * @param nightStart 야간 시작 "HH:mm"(병원 시간). 야간 패턴 판정에 쓴다
 * @param nightEnd 야간 끝 "HH:mm". 시작보다 이르면 다음 날로 넘어간다
 */
public record LayoutSettings(
    @Schema(description = "침상 반경(m)", example = "1.5", nullable = true)
        @Positive(message = "bedRadiusM 은 0보다 커야 합니다.")
        @DecimalMax(value = "10", message = "bedRadiusM 은 10 이하입니다.")
        Double bedRadiusM,
    @Schema(description = "출입문 접근 반경(m)", example = "3.0", nullable = true)
        @Positive(message = "approachRadiusM 은 0보다 커야 합니다.")
        @DecimalMax(value = "20", message = "approachRadiusM 은 20 이하입니다.")
        Double approachRadiusM,
    @Schema(description = "야간 시작 HH:mm", example = "22:00", nullable = true)
        @Pattern(regexp = TIME, message = "nightStart 는 HH:mm 형식입니다.")
        String nightStart,
    @Schema(description = "야간 끝 HH:mm", example = "06:00", nullable = true)
        @Pattern(regexp = TIME, message = "nightEnd 는 HH:mm 형식입니다.")
        String nightEnd) {

  private static final String TIME = "([01]\\d|2[0-3]):[0-5]\\d";

  /** 처음 배치를 등록할 때 비운 값에 쓰는 기본값 */
  public static final LayoutSettings DEFAULTS = new LayoutSettings(1.5, 3.0, "22:00", "06:00");

  /** 이 값에서 비운 항목을 {@code base} 로 채운다. {@code base} 는 모든 값이 있어야 한다 */
  public LayoutSettings orElse(LayoutSettings base) {
    return new LayoutSettings(
        bedRadiusM != null ? bedRadiusM : base.bedRadiusM,
        approachRadiusM != null ? approachRadiusM : base.approachRadiusM,
        nightStart != null ? nightStart : base.nightStart,
        nightEnd != null ? nightEnd : base.nightEnd);
  }
}
