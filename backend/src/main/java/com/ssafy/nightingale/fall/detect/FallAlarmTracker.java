package com.ssafy.nightingale.fall.detect;

import com.ssafy.nightingale.fall.scoring.WindowScore;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 태그 하나의 연속 판정과 반복 경보 묶기. 규칙은 {@code ai/Fall/model/evaluate.py} 와 같다.
 *
 * <ul>
 *   <li>경보: 점수 ≥ 임계값인 창이 {@code consecutive} 개 이어지면 그 창부터 매 창 울림. 누락 창(AI 실패)·끊긴 창이 끼면 처음부터 센다
 *   <li>묶기: 직전 경보 창 끝에서 {@code merge} 안에 다시 울리면 같은 사건으로 묶는다
 *   <li>한 스레드에서만 쓴다(태그별 작업 큐). 마지막 경보는 메모리에만 있어 서버를 다시 켜면 새 경보로 시작한다
 * </ul>
 */
final class FallAlarmTracker {

  private final String tagId;
  private final int consecutive;
  private final Duration merge;

  private int run;
  private double runMaxScore;
  private final Set<String> runEvidence = new LinkedHashSet<>();
  private FallAlarm last;

  FallAlarmTracker(String tagId, int consecutive, Duration merge) {
    if (consecutive <= 0) {
      throw new IllegalArgumentException("연속 창 수는 1 이상이어야 합니다.");
    }
    this.tagId = tagId;
    this.consecutive = consecutive;
    this.merge = merge;
  }

  /**
   * 창 하나의 결과를 반영한다.
   *
   * @param score AI 점수. 누락(AI 실패)이면 null
   * @return 이 창에서 울린 경보. 새 사건이면 {@code alertId} 가 null, 묶인 사건이면 기존 경보 ID. 안 울리면 빈 값
   */
  Optional<FallAlarm> onWindow(AccelWindow window, String bootId, WindowScore score) {
    if (!window.continuous()) {
      // 끊긴 뒤 첫 창. 앞 창과 이어 세지 않고 이 창부터 다시 센다
      resetRun();
    }
    if (score == null || !score.hit()) {
      resetRun();
      return Optional.empty();
    }
    run++;
    runMaxScore = Math.max(runMaxScore, score.score());
    runEvidence.addAll(score.evidence());
    if (run < consecutive) {
      return Optional.empty();
    }
    if (last != null && !window.endAt().isAfter(last.lastWindowEndAt().plus(merge))) {
      last = last.merge(window.endAt(), runMaxScore, score, runEvidence);
    } else {
      last = FallAlarm.start(eventId(bootId, window), window, runMaxScore, score, runEvidence);
    }
    return Optional.of(last);
  }

  /** 울렸지만 아직 만들지 못한(경보 저장이 실패한) 경보. 다음 창에서 점수와 상관없이 다시 만든다 */
  Optional<FallAlarm> unsaved() {
    return last != null && last.alertId() == null ? Optional.of(last) : Optional.empty();
  }

  /** mmWave 로 확인됐다. 근거를 붙여 두고, 이후 묶이는 창도 같은 근거를 갖는다 */
  FallAlarm confirm(Map<String, Object> radar) {
    last = last.withRadar(radar);
    return last;
  }

  /** 넘어진 곳의 구역을 붙여 둔다. 이후 묶이는 창도 같은 구역을 가져, 경보 payload 를 갈아끼워도 지워지지 않는다 */
  FallAlarm locate(String zoneId) {
    last = last.withZone(zoneId);
    return last;
  }

  /** 확인 기한 안에 근거가 없어 경보를 만들지 않는다. 이 사건은 잊고, 점수가 계속 높으면 다음 창부터 새 사건으로 센다. */
  void discard() {
    last = null;
  }

  /** 경보를 만들었으면 ID 를 기억해 다음 묶기에서 갱신한다 */
  void bind(UUID alertId) {
    if (last != null) {
      last = last.withAlertId(alertId);
    }
  }

  /**
   * 기존 경보가 이미 확인돼 더 갱신할 수 없을 때. 이 창에서 새 사건을 시작한다.
   *
   * @return 새로 만들 경보(alertId null)
   */
  FallAlarm restart(AccelWindow window, String bootId, WindowScore score) {
    last = FallAlarm.start(eventId(bootId, window), window, runMaxScore, score, runEvidence);
    return last;
  }

  private void resetRun() {
    run = 0;
    runMaxScore = 0;
    runEvidence.clear();
  }

  private String eventId(String bootId, AccelWindow window) {
    return tagId + ":" + bootId + ":" + window.endSeq();
  }
}
