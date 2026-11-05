package com.ssafy.nightingale.fall.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 앵커가 잰 UWB 거리 묶음(시험용, {@code POST /api/internal/uwb-ranges}). 중계 앵커는 다른 앵커(Stella 앵커 C 등)가 BLE 로
 * 보낸 거리도 함께 싣는다. 저장하지 않고 {@code nightingale.fall.uwb-debug} 가 켜져 있을 때 로그·병동 WebSocket 으로만 내보낸다. 정식
 * 앵커 측정 입력은 S15P31C101-497 에서 정한다.
 *
 * @param gatewayId 보낸 게이트웨이(예: c33-anchor-b)
 * @param ranges 측거 결과. 한 번에 최대 {@value #MAX_RANGES} 개
 */
public record UwbRangeBatchRequest(
    @NotBlank String gatewayId,
    @NotEmpty @Size(max = MAX_RANGES) List<@NotNull @Valid AnchorRange> ranges) {

  public static final int MAX_RANGES = 200;

  /**
   * 측거 한 번.
   *
   * @param anchorId 거리를 잰 앵커(예: A, B, C)
   * @param tagId 태그 코드({@code device.code}, 예: patient-tag-01)
   * @param ms 앵커 시각(ms, 부팅 기준)
   * @param status 라이브러리 측거 상태. 0 이 성공
   * @param distanceCm 거리(cm). 실패면 65535
   */
  public record AnchorRange(
      @NotBlank String anchorId,
      @NotBlank String tagId,
      @NotNull Long ms,
      @NotNull Integer status,
      @NotNull Integer distanceCm) {}
}
