package com.ssafy.nightingale.behavior;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * 당일 지표를 직전 14일 평소와 비교해 판정한다(설계 4.4~4.5). 순수 계산이라 DB·Spring 없이 테스트한다.
 *
 * <p>기준선: 직전 {@value #BASELINE_DAYS}일 중 quality = ok 이고 값이 있는 날. {@value #MIN_BASELINE_DAYS}일 미만이면
 * 판정하지 않는다("기준선 학습 중"). 표준편차에는 하한을 둔다(너무 일정한 환자에게 사소한 변화로 경보가 나지 않게).
 *
 * <table>
 *   <tr><th>규칙</th><th>내용</th><th>출처</th></tr>
 *   <tr><td>R1</td><td>급변: 당일 &lt; 평균 − k·SD (k 기본 2.5)</td><td>Skubic·Rantz 2015(TigerPlace)</td></tr>
 *   <tr><td>R2</td><td>누적(속도): 최근 7일 첫날 − 당일 ≥ 0.05 m/s 주의, ≥ 0.10 변화</td><td>Phillips 2017, Perera 2006</td></tr>
 *   <tr><td>R3</td><td>추세: 하락 CUSUM(여유 0.5·SD, 한계 4·SD)</td><td>변화점 분석은 Bowen 2021. CUSUM 매개변수는 공정관리 표준값(Page
 *       1954, Montgomery)</td></tr>
 *   <tr><td>R4</td><td>절대(속도): 당일 &lt; 0.8 m/s 표시만(국내 0.6 m/s 느림)</td><td>World Falls Guidelines 2022</td></tr>
 *   <tr><td>-</td><td>변동성(속도): 7일 CV 평균 / 14일 평균을 근거에 적기만 한다. 기준값 문헌이 없어 규칙이 아니다</td><td>Piau 2019(낙상 전
 *       변동성 감소, 방향만)</td></tr>
 * </table>
 *
 * <p>수준: change = R1 또는 R2(0.10) 또는 R3. watch = R2(0.05). 활동 범위는 총 이동 거리·회전 반경·연속 보행 거리 각각에 R1·R3 를
 * 적용한다(어느 값인지 규칙 이름에 붙임). 열린 변화가 있는데 아무 규칙도 안 걸리면 recovered.
 *
 * <p>열린 변화(주의·변화가 이어지는 중)가 있으면 그 시작일부터의 날은 기준선에서 뺀다. 떨어진 값이 평소에 섞여 들어가 며칠 뒤 "복귀"로 잘못 닫히지 않게 하기
 * 위해서다(TigerPlace 도 기준선을 변화 전으로 고정). 변화가 14일 넘게 이어지면 기준선 날이 7일 미만이 돼 판정이 멈추고 경보는 간호사 확인으로 닫힌다.
 */
public final class BaselineEvaluator {

  /** 기본값. 실제 값은 생성자로 받는다({@code nightingale.behavior.baseline-days / min-baseline-days}) */
  public static final int BASELINE_DAYS = 14;

  public static final int MIN_BASELINE_DAYS = 7;

  /** SD 하한: 속도 m/s, 거리 m, 반경 m, 연속 보행 m */
  public static final double SPEED_SD_FLOOR = 0.03;

  public static final double DISTANCE_SD_FLOOR = 20;
  public static final double RADIUS_SD_FLOOR = 0.3;
  public static final double WALK_SD_FLOOR = 5;

  public static final double CUM7_WATCH_MPS = 0.05;
  public static final double CUM7_CHANGE_MPS = 0.10;

  public static final double CUSUM_SLACK_SD = 0.5;
  public static final double CUSUM_LIMIT_SD = 4.0;

  public static final double SLOW_MPS = 0.8;
  public static final double SLOW_KR_MPS = 0.6;

  private final double suddenDropK;
  private final int baselineDays;
  private final int minBaselineDays;

  /** 기본 창(14일, 최소 7일). 테스트용 */
  public BaselineEvaluator(double suddenDropK) {
    this(suddenDropK, BASELINE_DAYS, MIN_BASELINE_DAYS);
  }

  /**
   * @param suddenDropK 급변 규칙(R1)의 k. 기본 2.5
   * @param baselineDays 기준선 창(직전 며칠)
   * @param minBaselineDays 판정을 시작하는 최소 유효 일수(시연에서 1)
   */
  public BaselineEvaluator(double suddenDropK, int baselineDays, int minBaselineDays) {
    this.suddenDropK = suddenDropK;
    this.baselineDays = baselineDays;
    this.minBaselineDays = Math.max(1, minBaselineDays);
  }

  /**
   * 지표 1 보행 속도.
   *
   * @param history 당일 이전 집계(날짜 오름차순, 14일보다 길어도 됨). 당일은 넣지 않는다
   * @param today 당일 집계
   * @param openEpisodeStart 이 항목에 닫히지 않은 판정(주의·변화)이 있으면 그 시작일, 없으면 null. 있으면 그날부터는 기준선에서 빼고, 규칙이 안
   *     걸릴 때 recovered 를 낸다
   * @return 판정. 당일이 insufficient 거나 속도가 없거나 기준선이 모자라거나 아무 일도 없으면 비어 있음
   */
  public Optional<FindingDraft> evaluateGait(
      List<DailyMobility> history, DailyMobility today, LocalDate openEpisodeStart) {
    if (!today.ok() || today.gaitSpeedMps() == null) {
      return Optional.empty();
    }
    boolean episodeOpen = openEpisodeStart != null;
    // 기준선은 변화 전 날들로, 누적(R2)·추세(R3)는 변화 기간을 포함한 최근 값으로 본다
    List<Dated> baselineSeries =
        series(history, today.day(), openEpisodeStart, DailyMobility::gaitSpeedMps);
    List<Dated> recent = series(history, today.day(), null, DailyMobility::gaitSpeedMps);
    if (baselineSeries.size() < minBaselineDays) {
      return Optional.empty();
    }
    Baseline base = baseline(baselineSeries, SPEED_SD_FLOOR);
    double v = today.gaitSpeedMps();
    List<String> rules = new ArrayList<>();
    Map<String, Object> evidence = new LinkedHashMap<>();
    boolean change = false;
    boolean watch = false;

    if (v < base.mean() - suddenDropK * base.sd()) {
      rules.add("R1");
      change = true;
    }
    Double cum7 = null;
    LocalDate weekAgo = today.day().minusDays(6);
    List<Dated> last7 = recent.stream().filter(d -> !d.day().isBefore(weekAgo)).toList();
    if (!last7.isEmpty()) {
      cum7 = Stats.round(last7.getFirst().value() - v, 3);
      if (cum7 >= CUM7_CHANGE_MPS) {
        rules.add("R2");
        change = true;
      } else if (cum7 >= CUM7_WATCH_MPS) {
        rules.add("R2");
        watch = true;
      }
    }
    Cusum cusum = cusum(recent, today.day(), v, base);
    LocalDate changePoint = null;
    if (cusum.triggered()) {
      rules.add("R3");
      change = true;
      changePoint = cusum.start();
    }
    if (v < SLOW_MPS) {
      rules.add("R4");
      evidence.put("slow", true);
      evidence.put("slowKr", v < SLOW_KR_MPS);
    }
    cvRatio(history, today, openEpisodeStart)
        .ifPresent(ratio -> evidence.put("cvRatio", Stats.round(ratio, 2)));

    FindingLevel level = level(change, watch, episodeOpen);
    if (level == null) {
      return Optional.empty();
    }
    evidence.put("cusum", Stats.round(cusum.value(), 3));
    evidence.put("recent", recentValues(recent, today.day(), v));
    return Optional.of(
        new FindingDraft(
            FindingItem.GAIT_SPEED,
            level,
            Stats.round(base.mean(), 3),
            Stats.round(base.sd(), 3),
            base.days(),
            Stats.round(v, 3),
            cum7,
            rules,
            evidence,
            changePoint));
  }

  /**
   * 지표 2 활동 반경·총 이동 거리. 총 이동 거리·회전 반경·연속 보행 거리를 각각 보고 한 항목으로 묶는다. 대표값은 총 이동 거리.
   *
   * @see #evaluateGait
   */
  public Optional<FindingDraft> evaluateActivity(
      List<DailyMobility> history, DailyMobility today, LocalDate openEpisodeStart) {
    if (!today.ok() || today.totalDistanceM() == null) {
      return Optional.empty();
    }
    boolean episodeOpen = openEpisodeStart != null;
    List<Metric> metrics =
        List.of(
            new Metric("total_distance", DailyMobility::totalDistanceM, DISTANCE_SD_FLOOR),
            new Metric("radius", DailyMobility::radiusM, RADIUS_SD_FLOOR),
            new Metric("sustained_walk", DailyMobility::sustainedWalkM, WALK_SD_FLOOR));
    List<String> rules = new ArrayList<>();
    Map<String, Object> evidence = new LinkedHashMap<>();
    boolean change = false;
    boolean watch = false;
    Baseline primary = null;
    LocalDate changePoint = null;

    for (Metric metric : metrics) {
      Double v = metric.value().apply(today);
      if (v == null) {
        continue;
      }
      List<Dated> baselineSeries = series(history, today.day(), openEpisodeStart, metric.value());
      if (baselineSeries.size() < minBaselineDays) {
        continue;
      }
      Baseline base = baseline(baselineSeries, metric.sdFloor());
      List<Dated> recent = series(history, today.day(), null, metric.value());
      if (metric.name().equals("total_distance")) {
        primary = base;
      }
      Map<String, Object> detail = new LinkedHashMap<>();
      detail.put("baselineMean", Stats.round(base.mean(), 2));
      detail.put("baselineSd", Stats.round(base.sd(), 2));
      detail.put("baselineDays", base.days());
      detail.put("current", Stats.round(v, 2));
      detail.put("z", Stats.round((v - base.mean()) / base.sd(), 2));
      if (v < base.mean() - suddenDropK * base.sd()) {
        rules.add("R1:" + metric.name());
        change = true;
      }
      Cusum cusum = cusum(recent, today.day(), v, base);
      detail.put("cusum", Stats.round(cusum.value(), 2));
      if (cusum.triggered()) {
        rules.add("R3:" + metric.name());
        change = true;
        if (changePoint == null || cusum.start().isBefore(changePoint)) {
          changePoint = cusum.start();
        }
      }
      evidence.put(metric.name(), detail);
    }
    if (primary == null) {
      return Optional.empty();
    }
    FindingLevel level = level(change, watch, episodeOpen);
    if (level == null) {
      return Optional.empty();
    }
    return Optional.of(
        new FindingDraft(
            FindingItem.ACTIVITY_RANGE,
            level,
            Stats.round(primary.mean(), 2),
            Stats.round(primary.sd(), 2),
            primary.days(),
            Stats.round(today.totalDistanceM(), 2),
            null,
            rules,
            evidence,
            changePoint));
  }

  private static FindingLevel level(boolean change, boolean watch, boolean episodeOpen) {
    if (change) {
      return FindingLevel.CHANGE;
    }
    if (watch) {
      return FindingLevel.WATCH;
    }
    return episodeOpen ? FindingLevel.RECOVERED : null;
  }

  /** 당일 이전 {@value #BASELINE_DAYS}일 중 ok 이고 값이 있는 날, 오름차순. 열린 변화의 시작일부터는 뺀다 */
  List<Dated> series(
      List<DailyMobility> history,
      LocalDate today,
      LocalDate openEpisodeStart,
      Function<DailyMobility, Double> value) {
    LocalDate from = today.minusDays(baselineDays);
    LocalDate end = openEpisodeStart == null ? today : openEpisodeStart;
    List<Dated> out = new ArrayList<>();
    for (DailyMobility m : history) {
      Double v = value.apply(m);
      if (m.ok() && v != null && !m.day().isBefore(from) && m.day().isBefore(end)) {
        out.add(new Dated(m.day(), v));
      }
    }
    out.sort((a, b) -> a.day().compareTo(b.day()));
    return out;
  }

  static Baseline baseline(List<Dated> series, double sdFloor) {
    List<Double> values = series.stream().map(Dated::value).toList();
    return new Baseline(Stats.mean(values), Math.max(sdFloor, Stats.sd(values)), values.size());
  }

  /**
   * 하락 CUSUM(Page 1954). 기준선 평균보다 여유(0.5·SD) 넘게 낮은 날이 쌓이면 커지고, 평균 근처로 돌아오면 0 이 된다. 한계(4·SD) 이상이면 추세
   * 하락. 여유 0.5σ·한계 4σ 는 공정관리의 표준 설정값(Montgomery). 한계를 넘으면 그날 신호를 내고 누적을 0 으로 되돌린다(신호 뒤 리셋,
   * Montgomery). 시작일은 누적이 0 에서 처음 양수가 된 날이고 리셋 뒤에도 하락이 이어지면 유지한다
   */
  static Cusum cusum(List<Dated> series, LocalDate today, double todayValue, Baseline base) {
    List<Dated> all = new ArrayList<>(series);
    all.add(new Dated(today, todayValue));
    double limit = CUSUM_LIMIT_SD * base.sd();
    double s = 0;
    double value = 0;
    LocalDate start = null;
    int run = 0;
    boolean signaled = false;
    for (Dated d : all) {
      s = Math.max(0, s + (base.mean() - d.value()) - CUSUM_SLACK_SD * base.sd());
      value = s;
      if (s == 0) {
        start = null;
        run = 0;
        signaled = false;
        continue;
      }
      if (start == null) {
        start = d.day();
      }
      run++;
      signaled = s >= limit;
      if (signaled) {
        s = 0; // 신호 뒤 리셋. 다음 날도 낮으면 다시 쌓이고, 평균으로 돌아오면 0 에 머문다
      }
    }
    return new Cusum(value, start, run, signaled);
  }

  /**
   * 속도 변동성 비율(근거용). 7일 CV 평균 / 14일 CV 평균. 낙상 전 변동성이 준다는 보고(Piau 2019)가 있어 보여 주되 기준값 문헌이 없어 규칙은 아니다
   */
  private Optional<Double> cvRatio(
      List<DailyMobility> history, DailyMobility today, LocalDate openEpisodeStart) {
    List<Dated> cvs = series(history, today.day(), openEpisodeStart, DailyMobility::gaitSpeedCv);
    List<Double> cv14 = new ArrayList<>(cvs.stream().map(Dated::value).toList());
    LocalDate weekAgo = today.day().minusDays(6);
    List<Double> cv7 =
        new ArrayList<>(
            cvs.stream().filter(d -> !d.day().isBefore(weekAgo)).map(Dated::value).toList());
    if (today.gaitSpeedCv() != null) {
      cv14.add(today.gaitSpeedCv());
      cv7.add(today.gaitSpeedCv());
    }
    if (cv14.size() < minBaselineDays || cv7.size() < 3) {
      return Optional.empty();
    }
    double mean14 = Stats.mean(cv14);
    if (mean14 <= 0) {
      return Optional.empty();
    }
    return Optional.of(Stats.mean(cv7) / mean14);
  }

  /** 근거용 최근 값 목록(기준선 기간 + 당일) */
  private static List<Map<String, Object>> recentValues(
      List<Dated> series, LocalDate today, double todayValue) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (Dated d : series) {
      out.add(entry(d.day(), d.value()));
    }
    out.add(entry(today, todayValue));
    return out;
  }

  private static Map<String, Object> entry(LocalDate day, double value) {
    Map<String, Object> entry = new LinkedHashMap<>();
    entry.put("day", day.toString());
    entry.put("value", Stats.round(value, 3));
    return entry;
  }

  record Dated(LocalDate day, double value) {}

  record Baseline(double mean, double sd, int days) {}

  record Cusum(double value, LocalDate start, int run, boolean triggered) {}

  private record Metric(String name, Function<DailyMobility, Double> value, double sdFloor) {}
}
