package com.ssafy.nightingale.fall.controller;

import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.common.security.InternalApiRule;
import com.ssafy.nightingale.fall.dto.SensorBatchRequest;
import com.ssafy.nightingale.fall.dto.SensorBatchResponse;
import com.ssafy.nightingale.fall.service.AccelIngestService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 기록해 둔 가속도 재생(FD-01R). 본문은 FD-01 과 같고 저장·경보 출처가 REPLAY 다.
 *
 * <ul>
 *   <li>{@code nightingale.dev.enabled=true}(local·test)에서만 열림, 재생 도구 서비스 키로 호출({@code DevConfig})
 *   <li>태그는 등록된 태그 코드(예: patient-tag-01)를 쓰고 bootId 는 새로 만든다. 실제 수집 때의 bootId 를 그대로 쓰면 이미 받은 샘플로 보고
 *       건너뛴다
 * </ul>
 */
@Tag(name = "낙상", description = "FD 가속도 수신")
@RestController
@RequestMapping(InternalApiRule.PREFIX + "/dev/sensor-batches")
@ConditionalOnProperty(name = "nightingale.dev.enabled", havingValue = "true")
@RequiredArgsConstructor
public class DevSensorBatchController {

  private final AccelIngestService accelIngestService;

  @Operation(summary = "FD-01R 가속도 재생", description = "권한: REPLAY(X-Service-Key). local·test 전용")
  @PostMapping
  public SensorBatchResponse replay(@Valid @RequestBody SensorBatchRequest request) {
    return accelIngestService.ingest(request, Source.REPLAY);
  }
}
