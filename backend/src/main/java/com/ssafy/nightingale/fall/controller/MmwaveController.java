package com.ssafy.nightingale.fall.controller;

import com.ssafy.nightingale.common.security.InternalApiRule;
import com.ssafy.nightingale.fall.detect.FallDetector;
import com.ssafy.nightingale.fall.detect.MmwaveGate;
import com.ssafy.nightingale.fall.dto.MmwaveReportRequest;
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

/** mmWave(C4001) 상태 수신. 가속도 낙상 판정을 경보로 만들기 전 확인에 쓴다({@link MmwaveGate}). */
@Tag(name = "낙상", description = "FD 가속도 수신")
@RestController
@RequestMapping(InternalApiRule.PREFIX + "/mmwave")
@RequiredArgsConstructor
public class MmwaveController {

  private final MmwaveGate mmwaveGate;
  private final FallDetector fallDetector;

  @Operation(
      summary = "mmWave 상태 보고 수신",
      description =
          "권한: GATEWAY(X-Service-Key). 저장하지 않는다. 사람 있음 → 없음으로 바뀐 순간을 메모리에 잠시 두고, nightingale.fall.mmwave.gate 가"
              + " 켜져 있으면 가속도 낙상 판정이 이 바뀜으로 확인될 때만 경보를 만든다. 바뀜이 있으면 확인을 기다리는 태그를 바로 다시 본다.")
  @ApiResponse(responseCode = "200", description = "사람 있음 → 없음으로 바뀐 수")
  @ApiResponse(responseCode = "400", description = "요청 값 오류")
  @PostMapping
  public Accepted receive(@Valid @RequestBody MmwaveReportRequest request) {
    int drops =
        mmwaveGate.record(
            request.sensorId(),
            request.present(),
            request.changes().stream()
                .map(c -> new MmwaveGate.Change(c.ageMs(), c.present()))
                .toList(),
            Instant.now());
    if (drops > 0 && mmwaveGate.enabled()) {
      fallDetector.recheck();
    }
    return new Accepted(drops);
  }

  /** 사람 있음 → 없음으로 바뀐 수 */
  public record Accepted(int drops) {}
}
