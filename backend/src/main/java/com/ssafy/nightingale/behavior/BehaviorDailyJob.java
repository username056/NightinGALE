package com.ssafy.nightingale.behavior;

import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 하루 집계·판정(설계 4절). 매일 {@code nightingale.behavior.daily-cron}(기본 02:00)에 전날분을 돌린다.
 *
 * <ol>
 *   <li>전날 위치 이력이 있는 태그마다 {@link MobilityAggregator} 로 {@code daily_mobility} 를 만든다(그날 정오에 연결된 환자를
 *       붙임)
 *   <li>환자가 있는 집계마다 {@link BaselineEvaluator} 로 두 항목을 판정하고 {@code behavior_finding} 에 남긴다. 변화
 *       시작일·며칠째는 직전 판정에서 이어 간다. 전날이 insufficient 면 판정하지 않되 이어지는 일수는 끊지 않는다
 *   <li>판정(주의·변화·복귀)마다 {@link PatternJudgedEvent} 를 발행한다. 표시 모듈(pattern)의 리스너가 받아 웹 카드에 보인다. 경보는
 *       만들지 않는다
 *   <li>보관 기간이 지난 위치 이력을 지운다
 * </ol>
 *
 * 태그 하나가 실패해도 나머지는 계속한다. 개발용 API({@code DevBehaviorController})는 같은 메서드를 임의 날짜로 부른다.
 */
@Slf4j
@Component
public class BehaviorDailyJob {

  /** 직전 판정이 이보다 오래됐으면 같은 변화로 잇지 않는다(태그를 오래 안 단 뒤 다시 걸린 경우) */
  static final int CONTINUE_WITHIN_DAYS = 7;

  private final BehaviorProperties props;
  private final PositionLogRepository positionLogs;
  private final DailyMobilityRepository dailies;
  private final BehaviorFindingRepository findings;
  private final PatientLinkService patientLinkService;
  private final ApplicationEventPublisher events;
  private final MobilityAggregator aggregator = new MobilityAggregator();
  private final BaselineEvaluator evaluator;

  public BehaviorDailyJob(
      BehaviorProperties props,
      PositionLogRepository positionLogs,
      DailyMobilityRepository dailies,
      BehaviorFindingRepository findings,
      PatientLinkService patientLinkService,
      ApplicationEventPublisher events) {
    this.props = props;
    this.positionLogs = positionLogs;
    this.dailies = dailies;
    this.findings = findings;
    this.patientLinkService = patientLinkService;
    this.events = events;
    this.evaluator =
        new BaselineEvaluator(props.suddenDropK(), props.baselineDays(), props.minBaselineDays());
  }

  @Scheduled(
      cron = "${nightingale.behavior.daily-cron:0 0 2 * * *}",
      zone = "${nightingale.behavior.zone:Asia/Seoul}")
  void runNightly() {
    if (!props.enabled()) {
      return;
    }
    LocalDate day = LocalDate.now(props.zone()).minusDays(1);
    try {
      log.info("behavior daily job {}", runFor(day, Source.AUTO));
    } catch (RuntimeException e) {
      log.error("behavior daily job failed day={}", day, e);
    }
  }

  /**
   * 하루치 집계·판정·보관 정리.
   *
   * @param day 집계할 날(병원 시간대)
   * @param source 이 날 데이터의 출처. 경보에 붙는다. 시연 데이터면 REPLAY
   */
  public Summary runFor(LocalDate day, Source source) {
    Instant from = day.atStartOfDay(props.zone()).toInstant();
    Instant to = day.plusDays(1).atStartOfDay(props.zone()).toInstant();
    Set<UUID> devices = new LinkedHashSet<>(positionLogs.deviceIdsBetween(from, to));
    devices.addAll(dailies.deviceIdsOn(day));

    int aggregated = 0;
    int findingCount = 0;
    int published = 0;
    for (UUID deviceId : devices) {
      try {
        List<PositionSample> samples =
            positionLogs.findBetween(deviceId, from, to, props.includeReplay());
        DailyMobility today;
        if (!samples.isEmpty()) {
          String patient =
              patientLinkService.patientAt(deviceId, from.plus(Duration.ofHours(12))).orElse(null);
          today = aggregator.aggregate(deviceId, patient, day, samples);
          dailies.upsert(today);
          aggregated++;
        } else {
          // 위치 이력은 없고 개발용 API 로 넣은 집계만 있는 날
          today = dailies.find(deviceId, day).orElse(null);
          if (today == null) {
            continue;
          }
        }
        Outcome outcome = evaluate(today, source);
        findingCount += outcome.findings();
        published += outcome.published();
      } catch (RuntimeException e) {
        log.error("behavior daily job failed device={} day={}", deviceId, day, e);
      }
    }

    int purged = 0;
    if (props.positionLogRetention() != null && props.positionLogRetention().isPositive()) {
      purged = positionLogs.deleteBefore(Instant.now().minus(props.positionLogRetention()));
    }
    return new Summary(day, devices.size(), aggregated, findingCount, published, purged);
  }

  /**
   * 집계 한 건을 판정하고 저장한다. 환자가 없으면 아무것도 하지 않는다.
   *
   * @return 남긴 판정 수와 발행한 이벤트 수
   */
  public Outcome evaluate(DailyMobility today, Source source) {
    if (today.emrPatientId() == null) {
      return new Outcome(0, 0);
    }
    List<DailyMobility> history =
        dailies.findByPatient(
            today.emrPatientId(),
            today.day().minusDays(props.baselineDays()),
            today.day().minusDays(1));
    int findingCount = 0;
    int published = 0;
    // 1차는 보행 속도만 판정한다. 활동 범위(총 이동 거리)는 집계만 해 두고 판정은 다음 단계
    for (FindingItem item : List.of(FindingItem.GAIT_SPEED)) {
      Optional<BehaviorFinding> previous =
          findings
              .findLatestBefore(today.emrPatientId(), item, today.day())
              .filter(p -> isRecent(p, today.day()));
      // 열린 변화가 있으면 그 시작일. 기준선에서 변화 기간을 빼고, 규칙이 안 걸리면 recovered
      LocalDate openEpisodeStart =
          previous.filter(BehaviorFinding::open).map(BehaviorFinding::startedOn).orElse(null);
      Optional<FindingDraft> draft =
          item == FindingItem.GAIT_SPEED
              ? evaluator.evaluateGait(history, today, openEpisodeStart)
              : evaluator.evaluateActivity(history, today, openEpisodeStart);
      if (draft.isEmpty()) {
        continue;
      }
      BehaviorFinding finding = materialize(draft.get(), previous, today);
      finding = finding.withId(findings.upsert(finding));
      findingCount++;
      try {
        events.publishEvent(PatternJudgedEvent.of(finding, source == Source.REPLAY));
        published++;
        log.info(
            "pattern judged patient={} item={} level={} {}",
            finding.emrPatientId(),
            finding.item().code(),
            finding.level().code(),
            finding.summary());
      } catch (RuntimeException e) {
        log.error(
            "pattern event failed patient={} day={}", finding.emrPatientId(), finding.day(), e);
      }
    }
    return new Outcome(findingCount, published);
  }

  private static boolean isRecent(BehaviorFinding previous, LocalDate day) {
    return ChronoUnit.DAYS.between(previous.day(), day) <= CONTINUE_WITHIN_DAYS;
  }

  /** 시작일·며칠째를 붙인다 */
  private static BehaviorFinding materialize(
      FindingDraft d, Optional<BehaviorFinding> previous, DailyMobility today) {
    boolean continuing = previous.isPresent() && previous.get().open();
    LocalDate startedOn;
    int days;
    if (d.level() == FindingLevel.RECOVERED) {
      startedOn = previous.map(BehaviorFinding::startedOn).orElse(today.day());
      days = previous.map(BehaviorFinding::days).orElse(0);
    } else if (continuing) {
      startedOn = previous.get().startedOn();
      days = (int) ChronoUnit.DAYS.between(startedOn, today.day()) + 1;
    } else {
      startedOn = d.changePoint() != null ? d.changePoint() : today.day();
      days = (int) ChronoUnit.DAYS.between(startedOn, today.day()) + 1;
    }
    return new BehaviorFinding(
        null,
        today.emrPatientId(),
        today.deviceId(),
        today.day(),
        d.item(),
        d.level(),
        d.baselineMean(),
        d.baselineSd(),
        d.baselineDays(),
        d.currentValue(),
        d.item().unit(),
        d.cum7(),
        startedOn,
        days,
        today.quality(),
        d.rules(),
        d.evidence());
  }

  /** 하루 실행 결과 */
  public record Summary(
      LocalDate day, int devices, int aggregated, int findings, int published, int purged) {}

  /** 집계 한 건의 판정 결과. published = 발행한 이벤트 수 */
  public record Outcome(int findings, int published) {}
}
