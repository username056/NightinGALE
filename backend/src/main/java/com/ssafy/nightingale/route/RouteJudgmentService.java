package com.ssafy.nightingale.route;

import com.ssafy.nightingale.approach.ApproachProperties;
import com.ssafy.nightingale.route.RouteCells.Cell;
import com.ssafy.nightingale.route.RouteRepository.JudgedTrip;
import com.ssafy.nightingale.ward.dto.LayoutDocument;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 이동 한 번을 판정해 {@code route_judgment} 에 남긴다.
 *
 * <ol>
 *   <li>평소 기록(그 태그의 직전 14일 이동)과 비교해 사실을 계산한다({@link RouteFactsCalculator})
 *   <li>평소 기록이 모자라면 learning, 평소 경로와 같으면 routine 으로 끝낸다(GMS 를 부르지 않는다)
 *   <li>나머지는 사실·비슷한 과거 이동·구역 설명·간호사 평가·지도 그림을 GMS 에 주고 "다른가"를 받는다({@link RouteJudge})
 * </ol>
 *
 * <p>"평소와 다름"은 문헌 기준이 있는 판정이 아니라 AI 추정이다. 하루 지표의 문헌 규칙 판정({@code behavior.BaselineEvaluator})과 섞지
 * 않고 따로 저장·표시한다. 경보는 만들지 않는다.
 */
@Slf4j
@Service
public class RouteJudgmentService {

  /** 지도 그림에 겹쳐 그리는 평소 이동 수 상한 */
  static final int MAX_PAST_ON_MAP = 80;

  static final int MAX_NURSE_NOTES = 5;

  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MM-dd");
  private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

  private final RouteRepository repository;
  private final RouteLayouts layouts;
  private final RouteProperties props;
  private final ApproachProperties approachProps;
  private final RouteFactsCalculator calculator;

  /** 판단하는 쪽. 통합 테스트가 GMS 대신 가짜로 바꿔 끼운다({@link #useJudge}) */
  private volatile RouteJudge judge;

  /** 지도 그림을 못 그리는 환경이다(서버에 그림 라이브러리가 없는 등). 한 번 실패하면 글만 보낸다 */
  private volatile boolean mapBroken;

  public RouteJudgmentService(
      RouteRepository repository,
      RouteLayouts layouts,
      RouteProperties props,
      ApproachProperties approachProps,
      RouteJudge judge) {
    this.repository = repository;
    this.layouts = layouts;
    this.props = props;
    this.approachProps = approachProps;
    this.judge = judge;
    this.calculator = new RouteFactsCalculator(props.zone());
  }

  /** 테스트용: 판단하는 쪽을 바꾼다 */
  void useJudge(RouteJudge replacement) {
    this.judge = replacement;
  }

  /**
   * 저장된 이동 하나를 판정하고 결과를 저장한다. 이미 판정이 있으면 저장은 무시된다.
   *
   * @return 남긴 상태
   */
  public RouteStatus judge(Trip trip) {
    List<Trip> history =
        repository.findHistory(
            trip.deviceId(),
            trip.startedAt().minus(Duration.ofDays(props.historyDays())),
            trip.startedAt());
    RouteFacts facts = calculator.compute(trip, history);

    if (facts.daysObserved() < props.minHistoryDays()) {
      return save(trip, RouteStatus.LEARNING, facts, null);
    }
    if (facts.routine()) {
      return save(trip, RouteStatus.ROUTINE, facts, null);
    }
    if (!props.llmEnabled()
        || repository.countLlmJudged(trip.deviceId(), Instant.now().minus(Duration.ofDays(1)))
            >= props.maxLlmTripsPerDay()) {
      return save(trip, RouteStatus.SKIPPED, facts, null);
    }

    Optional<LayoutDocument> layout = layouts.forDevice(trip.deviceId());
    RouteJudge.Input input =
        new RouteJudge.Input(
            trip,
            facts,
            homeZone(history),
            calculator.similar(trip, history, props.similarTrips()).stream()
                .map(this::pastTrip)
                .toList(),
            layout.map(this::zones).orElse(List.of()),
            nurseNotes(trip.emrPatientId()),
            layout.map(l -> map(l, history, trip)).orElse(null));

    RouteJudge.Verdict verdict;
    try {
      verdict = judge.judge(input);
    } catch (RuntimeException e) {
      log.warn("route judge failed trip={}", trip.id(), e);
      verdict = RouteJudge.Verdict.failure(false, null);
    }
    if (verdict.failed()) {
      return save(trip, RouteStatus.FAILED, facts, verdict);
    }
    if (!verdict.different()) {
      return save(trip, RouteStatus.SAME, facts, verdict);
    }
    if (verdict.note() == null) {
      verdict = withDefaultNote(verdict);
    }
    return save(trip, RouteStatus.DIFFERENT, facts, verdict);
  }

  private RouteStatus save(Trip trip, RouteStatus status, RouteFacts facts, RouteJudge.Verdict v) {
    repository.insertJudgment(trip.id(), status, facts, v);
    if (status == RouteStatus.DIFFERENT) {
      log.info(
          "route judged different trip={} patient={} type={} votes={}/{}",
          trip.id(),
          trip.emrPatientId(),
          v.type().code(),
          v.votesDifferent(),
          v.votes());
    }
    return status;
  }

  /** GMS 가 쓴 문구를 못 쓸 때(진단명이 섞임 등)의 기본 문구 */
  private static RouteJudge.Verdict withDefaultNote(RouteJudge.Verdict v) {
    return new RouteJudge.Verdict(
        v.failed(),
        v.different(),
        v.type(),
        v.where(),
        v.type().label(),
        v.evidence(),
        v.votes(),
        v.votesDifferent(),
        v.withImage(),
        v.model());
  }

  /** 평소 가장 많이 출발한 구역. 환자의 병실로 본다 */
  static String homeZone(List<Trip> history) {
    Map<String, Integer> counts = new HashMap<>();
    for (Trip past : history) {
      if (past.fromZone() != null) {
        counts.merge(past.fromZone(), 1, Integer::sum);
      }
    }
    return counts.entrySet().stream()
        .max(Map.Entry.comparingByValue())
        .map(Map.Entry::getKey)
        .orElse(null);
  }

  private RouteJudge.PastTrip pastTrip(Trip past) {
    var local = past.startedAt().atZone(props.zone());
    return new RouteJudge.PastTrip(
        local.format(DAY),
        local.format(HHMM),
        past.timeSlot().code(),
        past.toZone(),
        past.lengthM(),
        past.cells());
  }

  /** 구역 설명. 위험 구역은 이탈 접근 경보({@code approach})와 같은 설정으로 정한다 */
  private List<RouteJudge.ZoneInfo> zones(LayoutDocument layout) {
    List<RouteJudge.ZoneInfo> out = new ArrayList<>();
    for (LayoutDocument.Zone zone : layout.zones()) {
      int minX = Integer.MAX_VALUE;
      int minY = Integer.MAX_VALUE;
      int maxX = Integer.MIN_VALUE;
      int maxY = Integer.MIN_VALUE;
      for (List<Double> corner : zone.polygon()) {
        // 구역 안쪽 칸만 잡히게 꼭짓점을 아주 조금 안으로 당긴다(경계가 칸 경계와 겹칠 때)
        Cell low = RouteCells.of(corner.get(0), corner.get(1), props.cellSizeM());
        Cell high = RouteCells.of(corner.get(0) - 1e-6, corner.get(1) - 1e-6, props.cellSizeM());
        minX = Math.min(minX, low.ix());
        minY = Math.min(minY, low.iy());
        maxX = Math.max(maxX, high.ix());
        maxY = Math.max(maxY, high.iy());
      }
      boolean restricted =
          approachProps.restrictedZoneIds().contains(zone.id())
              || (zone.kind() != null && approachProps.restrictedZoneKinds().contains(zone.kind()));
      out.add(
          new RouteJudge.ZoneInfo(
              zone.id(),
              zone.label(),
              zone.kind(),
              restricted,
              List.of(minX, maxX),
              List.of(minY, maxY)));
    }
    return out;
  }

  private List<RouteJudge.NurseNote> nurseNotes(String emrPatientId) {
    if (emrPatientId == null) {
      return List.of();
    }
    List<RouteJudge.NurseNote> notes = new ArrayList<>();
    for (JudgedTrip labeled : repository.recentLabeled(emrPatientId, MAX_NURSE_NOTES)) {
      Trip t = labeled.trip();
      var j = labeled.judgment();
      String summary =
          t.startedAt().atZone(props.zone()).format(HHMM)
              + " "
              + t.timeSlot().code()
              + " "
              + t.fromZone()
              + " → "
              + t.toZone()
              + ", "
              + j.status().code()
              + (j.type() == null ? "" : "/" + j.type().code());
      notes.add(new RouteJudge.NurseNote(j.nurseLabel(), j.nurseNote(), summary));
    }
    return notes;
  }

  /** 지도 그림. 꺼져 있거나 못 그리면 null(글만 보낸다) */
  private byte[] map(LayoutDocument layout, List<Trip> history, Trip trip) {
    if (!props.imageEnabled() || mapBroken) {
      return null;
    }
    try {
      return RouteMapRenderer.render(layout, pastPaths(history), trip.path());
    } catch (RuntimeException | LinkageError e) {
      mapBroken = true;
      log.warn("route map rendering is unavailable, judging with text only", e);
      return null;
    }
  }

  /** 지도에 겹칠 평소 이동(최근 것부터 {@value #MAX_PAST_ON_MAP} 개) */
  static List<List<List<Double>>> pastPaths(List<Trip> history) {
    int from = Math.max(0, history.size() - MAX_PAST_ON_MAP);
    return history.subList(from, history.size()).stream().map(Trip::path).toList();
  }
}
