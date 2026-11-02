package com.ssafy.nightingale.fall.detect;

import com.ssafy.nightingale.fall.scoring.WindowScore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 낙상 의심 경보 하나의 판정 상태. 같은 사건의 반복 경보는 여기에 묶인다(ERD FL-12).
 *
 * @param alertId 만든 경보 ID. 아직 만들지 않았으면 null
 * @param eventId {@code 태그코드:bootId:첫 경보 창 마지막 seq}. 다시 처리해도 같은 값이라 중복 경보가 생기지 않는다
 * @param firstWindowEndAt 첫 경보 창 끝 시각. 경보 발생 시각
 * @param lastWindowEndAt 마지막으로 묶인 경보 창 끝 시각. 묶기 기준
 * @param clockBasis 발생 시각을 무엇으로 계산했는지(첫 경보 창 기준)
 * @param nAlarms 묶인 경보 수
 * @param score 묶인 창들의 최고 점수
 * @param latest 마지막 경보 창의 AI 응답(모델 버전·임계값·품질)
 * @param evidence 묶인 창들의 근거 코드, 처음 나온 순서
 */
public record FallAlarm(
    UUID alertId,
    String eventId,
    Instant firstWindowEndAt,
    Instant lastWindowEndAt,
    ClockBasis clockBasis,
    int nAlarms,
    double score,
    WindowScore latest,
    List<String> evidence) {

  public FallAlarm {
    evidence = List.copyOf(evidence);
  }

  /**
   * @param window 첫 경보 창
   * @param runEvidence 이번 연속 구간 창들의 근거 코드. 충격이 찍힌 앞 창의 근거가 빠지지 않게 마지막 창만 쓰지 않는다
   */
  static FallAlarm start(
      String eventId,
      AccelWindow window,
      double score,
      WindowScore latest,
      Collection<String> runEvidence) {
    return new FallAlarm(
        null,
        eventId,
        window.endAt(),
        window.endAt(),
        window.clockBasis(),
        1,
        score,
        latest,
        List.copyOf(runEvidence));
  }

  /** 같은 사건으로 다시 울린 창을 묶는다 */
  FallAlarm merge(
      Instant windowEndAt, double runMaxScore, WindowScore next, Collection<String> runEvidence) {
    LinkedHashSet<String> merged = new LinkedHashSet<>(evidence);
    merged.addAll(runEvidence);
    return new FallAlarm(
        alertId,
        eventId,
        firstWindowEndAt,
        windowEndAt,
        clockBasis,
        nAlarms + 1,
        Math.max(score, runMaxScore),
        next,
        new ArrayList<>(merged));
  }

  FallAlarm withAlertId(UUID id) {
    return new FallAlarm(
        id,
        eventId,
        firstWindowEndAt,
        lastWindowEndAt,
        clockBasis,
        nAlarms,
        score,
        latest,
        evidence);
  }

  /**
   * {@code alert.payload}. 키는 ERD 03_낙상 3.4 를 camelCase 로({@code AlertCreateCommand} 규칙), 시각은
   * ISO-8601 문자열.
   *
   * <ul>
   *   <li>위치 연동 전이라 {@code zoneState} 는 unknown, C4001 채택 전이라 {@code radar} 는 null(정상으로 간주하지 않음)
   *   <li>{@code clockBasis}: 시각을 게이트웨이 시계로 잡았으면 gateway, 서버 수신 시각으로 추정했으면 server(전송 지연만큼 늦을 수 있음)
   * </ul>
   */
  public Map<String, Object> payload() {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("modelVersion", latest.modelVersion());
    payload.put("score", score);
    payload.put("threshold", latest.threshold());
    payload.put("firstWindowEndAt", firstWindowEndAt.toString());
    payload.put("lastWindowEndAt", lastWindowEndAt.toString());
    payload.put("clockBasis", clockBasis.code());
    payload.put("nAlarms", nAlarms);
    payload.put("evidence", evidence);
    payload.put("zoneState", "unknown");
    payload.put("zoneAgeMs", null);
    payload.put("accelQuality", accelQuality(latest.accelQuality()));
    payload.put("radar", null);
    return payload;
  }

  private static Map<String, Object> accelQuality(WindowScore.AccelQuality quality) {
    if (quality == null) {
      return null;
    }
    Map<String, Object> map = new LinkedHashMap<>();
    map.put("missingRatio", quality.missingRatio());
    map.put("saturatedRatio", quality.saturatedRatio());
    return map;
  }
}
