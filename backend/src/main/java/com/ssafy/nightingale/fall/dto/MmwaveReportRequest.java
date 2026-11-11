package com.ssafy.nightingale.fall.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * mmWave(C4001) 상태 보고({@code POST /api/internal/mmwave}). 게이트웨이(앵커 A)가 센서의 사람 있음/없음이 바뀌면 바로, 바뀌지
 * 않아도 몇 초마다 보낸다. 저장하지 않고 낙상 확인용으로 메모리에만 둔다.
 *
 * @param gatewayId 보낸 게이트웨이(예: c33-02)
 * @param sensorId 센서(예: a-c4001)
 * @param present 지금 상태. 사람(움직임) 있음이면 true
 * @param changes 지난 보고 뒤 바뀐 순간들, 오래된 것부터. 한 번에 최대 {@value #MAX_CHANGES} 개
 */
public record MmwaveReportRequest(
    @NotBlank String gatewayId,
    @NotBlank String sensorId,
    @NotNull Boolean present,
    @NotNull @Size(max = MAX_CHANGES) List<@NotNull @Valid Change> changes) {

  public static final int MAX_CHANGES = 50;

  /**
   * 바뀐 순간 하나.
   *
   * @param ageMs 보낼 때 기준 몇 ms 전에 바뀌었는지. 서버가 수신 시각에서 빼서 시각을 잡는다(보드 시계를 맞추지 않아도 된다)
   * @param present 바뀐 뒤 상태
   */
  public record Change(@NotNull @PositiveOrZero Long ageMs, @NotNull Boolean present) {}
}
