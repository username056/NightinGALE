package com.ssafy.nightingale.dev;

import com.ssafy.nightingale.common.security.InternalApiRule;
import com.ssafy.nightingale.emr.dto.EmrRefreshResult;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * EMR 명단 즉시 다시 읽기(API-11, 시연용). 30초 스케줄러({@code emr.service.EmrRosterRefresher})와 같은 일을 지금 바로 한다.
 * 바뀐 환자가 있으면 그 병동에 {@code patient.changed} 가 간다.
 *
 * <p>{@code wardId} 를 주면 그 병동만 읽는다. 아직 한 번도 읽지 않은 병동도 이걸로 처음 읽을 수 있고, 그때 EMR 이 죽어 있으면 503. 없으면 메모리에
 * 있는 병동 전부를 읽고, 그 병동들은 버틸 명단이 있어 EMR 이 죽어도 200 에 {@code emrStale: true} 다.
 */
@Tag(
    name = "개발·시연",
    description = "nightingale.dev.enabled=true 일 때만 열리는 내부 API. 재생 도구 서비스 키(X-Service-Key)로 부른다")
@RestController
@RequestMapping(InternalApiRule.PREFIX + "/dev/emr")
@ConditionalOnProperty(name = "nightingale.dev.enabled", havingValue = "true")
@RequiredArgsConstructor
public class DevEmrController {

  private final EmrPatientService emrPatientService;

  @Operation(
      summary = "EMR 명단 즉시 다시 읽기 (API-11)",
      description =
          "30초 스케줄러와 같은 일을 지금 바로 한다. 바뀐 환자가 있으면 그 병동에 patient.changed(reason EMR_SYNC)를 보낸다. "
              + "wardId 를 주면 그 병동만(아직 안 읽은 병동도 처음 읽을 수 있음), 없으면 메모리에 있는 병동 전부. "
              + "오류: 401 SERVICE_KEY_INVALID, 503 EMR_UNAVAILABLE(안 읽은 병동인데 EMR 미응답)")
  @SecurityRequirement(name = "serviceKey")
  @PostMapping("/refresh")
  public DevEmrRefreshResponse refresh(
      @Parameter(example = "ward-3") @RequestParam(required = false) String wardId) {
    Instant now = Instant.now();
    List<EmrRefreshResult> results =
        wardId == null || wardId.isBlank()
            ? emrPatientService.refreshAll(now)
            : List.of(emrPatientService.refresh(wardId, now));
    return DevEmrRefreshResponse.of(now, results);
  }
}
