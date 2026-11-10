package com.ssafy.nightingale.behavior;

import com.ssafy.nightingale.behavior.dto.DevDailyMobilityRequest;
import com.ssafy.nightingale.behavior.dto.DevScenarioRequest;
import com.ssafy.nightingale.behavior.dto.DevScenarioResponse;
import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.common.security.InternalApiRule;
import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.Map;
import java.util.Random;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 개발·시연용 이상행동 입구(설계 5절). {@code nightingale.dev.enabled=true} 에서만 열리고 재생 도구 서비스 키로 부른다({@code
 * DevConfig}).
 *
 * <ul>
 *   <li>{@code POST daily-mobility}: 하루 집계를 과거 날짜에 직접 넣는다
 *   <li>{@code POST scenario}: 정상 n일 + 하락 시나리오를 만들어 넣고 날짜 순으로 판정해 웹 카드("n일째")를 바로 만든다
 *   <li>{@code POST run?day=}: 02:00 작업을 그 날짜로 지금 돌린다(위치 이력 집계 포함)
 * </ul>
 */
@Tag(name = "개발·시연")
@RestController
@RequestMapping(InternalApiRule.PREFIX + "/dev/behavior")
@ConditionalOnProperty(name = "nightingale.dev.enabled", havingValue = "true")
@RequiredArgsConstructor
public class DevBehaviorController {

  /** 시연 기본 평소 속도. 한국 농촌 노인 코호트(평창 ASPRA, 평균 76세) 남성 평균 보행 속도 */
  static final double ASPRA_MALE_MPS = 0.85;

  private final DeviceService deviceService;
  private final DailyMobilityRepository dailies;
  private final BehaviorDailyJob job;
  private final BehaviorProperties props;

  @Operation(
      summary = "하루 집계 직접 넣기 (이상행동 시연)",
      description = "태그·날짜별 daily_mobility 행을 넣는다(같은 날은 덮어씀). 판정은 run 이나 scenario 로 따로 돌린다",
      security = @SecurityRequirement(name = "serviceKey"))
  @PostMapping("/daily-mobility")
  public Map<String, Integer> putDailyMobility(
      @Valid @RequestBody DevDailyMobilityRequest request) {
    Device device = tag(request.tagId());
    for (DevDailyMobilityRequest.Row row : request.days()) {
      dailies.upsert(row.toDailyMobility(device.getId(), request.emrPatientId()));
    }
    return Map.of("rows", request.days().size());
  }

  @Operation(
      summary = "시연 시나리오 만들기 (이상행동)",
      description =
          "정상 하루 집계를 days 일 만들고 declineFromDay 부터 속도·거리를 떨어뜨린다. evaluate 가 true 면 날짜 순으로 판정해 "
              + "변화가 걸린 날부터 웹 카드(pattern.detected, replay 표시)가 생기고 이어지는 날은 며칠째가 올라간다",
      security = @SecurityRequirement(name = "serviceKey"))
  @PostMapping("/scenario")
  public DevScenarioResponse scenario(@Valid @RequestBody DevScenarioRequest request) {
    Device device = tag(request.tagId());
    int days = request.days() == null ? 14 : request.days();
    if (days < 1 || days > 60) {
      throw new BusinessException(ErrorCode.COMMON_INVALID_REQUEST, "days 는 1~60 이어야 합니다.");
    }
    LocalDate end =
        request.endDay() == null ? LocalDate.now(props.zone()).minusDays(1) : request.endDay();
    LocalDate start = end.minusDays(days - 1L);
    double baseline = request.baselineMps() == null ? ASPRA_MALE_MPS : request.baselineMps();
    double speedDrop = request.speedDrop() == null ? 0.18 : request.speedDrop(); // 0.85 → 0.70
    double distanceDrop = request.distanceDrop() == null ? 0.3 : request.distanceDrop();
    boolean evaluate = request.evaluate() == null || request.evaluate();
    Random random = new Random(request.seed() == null ? 1 : request.seed());

    int findings = 0;
    int published = 0;
    for (int i = 0; i < days; i++) {
      int dayNo = i + 1;
      // 평소 속도: 한국 농촌 노인 코호트(평창 ASPRA, 평균 76세) 남성 평균 0.85 m/s, 날마다 ±0.03
      double speed = baseline + random.nextGaussian() * 0.03;
      double cv = Math.max(0.05, 0.12 + random.nextGaussian() * 0.015);
      double distance = 650 + random.nextGaussian() * 45;
      double radius = 4.5 + random.nextGaussian() * 0.3;
      double walk = 25 + random.nextGaussian() * 3;
      if (request.declineFromDay() != null && dayNo >= request.declineFromDay()) {
        // 이틀에 걸쳐 떨어진 뒤 유지
        double ramp = Math.min(1.0, (dayNo - request.declineFromDay() + 1) / 2.0);
        speed *= 1 - speedDrop * ramp;
        distance *= 1 - distanceDrop * ramp;
        radius *= 1 - distanceDrop * 0.5 * ramp;
        walk *= 1 - distanceDrop * ramp;
      }
      DailyMobility row =
          new DailyMobility(
              device.getId(),
              request.emrPatientId(),
              start.plusDays(i),
              Stats.round(speed, 3),
              Stats.round(cv, 3),
              24,
              Stats.round(walk, 1),
              Stats.round(distance, 1),
              Stats.round(radius, 2),
              3,
              600,
              MobilityQuality.OK);
      dailies.upsert(row);
      if (evaluate) {
        BehaviorDailyJob.Outcome outcome = job.evaluate(row, Source.REPLAY);
        findings += outcome.findings();
        published += outcome.published();
      }
    }
    return new DevScenarioResponse(start, end, days, findings, published);
  }

  @Operation(
      summary = "하루 집계·판정 지금 돌리기 (이상행동)",
      description = "02:00 작업을 그 날짜로 지금 돌린다. day 를 비우면 어제. 위치 이력 집계 → 판정 → 경보 → 보관 정리",
      security = @SecurityRequirement(name = "serviceKey"))
  @PostMapping("/run")
  public BehaviorDailyJob.Summary run(
      @Parameter(example = "2026-11-08")
          @RequestParam(required = false)
          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate day) {
    LocalDate target = day == null ? LocalDate.now(props.zone()).minusDays(1) : day;
    return job.runFor(target, Source.REPLAY);
  }

  private Device tag(String tagId) {
    Device device =
        deviceService
            .findByCode(tagId)
            .orElseThrow(() -> new BusinessException(ErrorCode.DEVICE_NOT_FOUND));
    if (!device.isPatientTag()) {
      throw new BusinessException(ErrorCode.COMMON_INVALID_REQUEST, tagId + " 은 환자 태그가 아닙니다.");
    }
    return device;
  }
}
