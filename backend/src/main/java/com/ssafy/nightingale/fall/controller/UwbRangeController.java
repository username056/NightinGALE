package com.ssafy.nightingale.fall.controller;

import com.ssafy.nightingale.common.security.InternalApiRule;
import com.ssafy.nightingale.fall.dto.UwbRangeBatchRequest;
import com.ssafy.nightingale.fall.service.UwbDebugRelay;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 앵커 UWB 거리 수신(시험용). 정식 앵커 측정 입력은 S15P31C101-497. */
@Tag(name = "낙상", description = "FD 가속도 수신")
@RestController
@RequestMapping(InternalApiRule.PREFIX + "/uwb-ranges")
@RequiredArgsConstructor
public class UwbRangeController {

  private final UwbDebugRelay uwbDebugRelay;

  @Operation(
      summary = "앵커 UWB 거리 묶음 수신(시험용)",
      description =
          "권한: GATEWAY(X-Service-Key). 저장하지 않는다. nightingale.fall.ranges-mqtt 가 켜져 있으면 앵커·태그별로 위치 서버용"
              + " MQTT(nightingale/ranges)로 넘기고, nightingale.fall.uwb-debug 가 켜져 있으면 로그와 병동 WebSocket(uwb.range)으로도"
              + " 내보낸다. 둘 다 꺼져 있어도 200 을 주므로 게이트웨이는 보낸 것을 버퍼에서 지운다.")
  @ApiResponse(responseCode = "200", description = "받은 측거 수")
  @ApiResponse(responseCode = "400", description = "요청 값 오류")
  @PostMapping
  public Accepted receive(@Valid @RequestBody UwbRangeBatchRequest request) {
    return new Accepted(uwbDebugRelay.relay(request, Instant.now()));
  }

  /** 받은 측거 수 */
  public record Accepted(int accepted) {}
}
