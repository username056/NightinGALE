package com.ssafy.nightingale.fall.controller;

import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.common.security.InternalApiRule;
import com.ssafy.nightingale.fall.dto.SensorBatchRequest;
import com.ssafy.nightingale.fall.dto.SensorBatchResponse;
import com.ssafy.nightingale.fall.service.AccelIngestService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 게이트웨이(C33)의 태그 가속도 수신. */
@Tag(name = "낙상", description = "FD 가속도 수신")
@RestController
@RequestMapping(InternalApiRule.PREFIX + "/sensor-batches")
@RequiredArgsConstructor
public class SensorBatchController {

  private final AccelIngestService accelIngestService;

  @Operation(
      summary = "FD-01 가속도 묶음 수신",
      description =
          "권한: GATEWAY(X-Service-Key). 이미 받은 샘플은 건너뛰고 200 을 준다. 게이트웨이는 태그별 ackSeq 이하를 버퍼에서"
              + " 지운다. 태그당 500개를 넘으면 앞 500개만 받고 TRUNCATED. 같은 태그는 ACK 를 받은 뒤 다음 묶음을 보낸다.")
  @ApiResponse(responseCode = "200", description = "태그별 처리 결과")
  @ApiResponse(responseCode = "400", description = "요청 값 오류(필수 값 없음, 형식 오류)")
  @PostMapping
  public SensorBatchResponse receive(@Valid @RequestBody SensorBatchRequest request) {
    return accelIngestService.ingest(request, Source.AUTO);
  }
}
