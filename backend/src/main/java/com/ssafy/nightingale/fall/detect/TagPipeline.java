package com.ssafy.nightingale.fall.detect;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.fall.scoring.FallScorer;
import com.ssafy.nightingale.fall.scoring.ScoreRequest;
import com.ssafy.nightingale.fall.scoring.WindowScore;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;

/**
 * 태그 하나의 판정 흐름: 버퍼 → 창마다 AI 점수 → 연속 판정·묶기 → 경보. 한 스레드에서만 부른다(태그별 작업 큐).
 *
 * <p>경보 쓰기가 실패해도(DB 오류 등) 판정은 계속한다. 경보를 못 만들었으면 다음 창마다 같은 eventId 로 다시 만든다. 넘어진 뒤 움직임이 없으면 점수가 내려가
 * 다시 울리지 않으므로, 울림을 기다리지 않는다.
 */
@Slf4j
final class TagPipeline {

  private final TagStream stream;
  private final FallAlarmTracker tracker;
  private final FallScorer scorer;
  private final FallAlertWriter writer;

  /** 쓰기가 실패해 다시 시도 중인 eventId. 실패 로그를 사건당 한 번만 남기려고 */
  private String retrying;

  TagPipeline(
      String tagId,
      NightingaleProperties.Fall settings,
      FallScorer scorer,
      FallAlertWriter writer) {
    this.stream =
        new TagStream(
            settings.windowSamples(), settings.hopSamples(), settings.window().toMillis());
    this.tracker = new FallAlarmTracker(tagId, settings.consecutiveWindows(), settings.merge());
    this.scorer = scorer;
    this.writer = writer;
  }

  void process(TagSamples batch) {
    for (AccelWindow window : stream.append(batch)) {
      WindowScore score =
          scorer
              .score(
                  new ScoreRequest(
                      batch.tagId(),
                      batch.bootId(),
                      batch.placement(),
                      batch.rangeG(),
                      window.samples()))
              .orElse(null);
      Optional<FallAlarm> alarm = tracker.onWindow(window, batch.bootId(), score);
      if (alarm.isPresent()) {
        write(alarm.get(), window, score, batch);
      } else {
        tracker.unsaved().ifPresent(unsaved -> write(unsaved, window, score, batch));
      }
    }
  }

  private void write(FallAlarm alarm, AccelWindow window, WindowScore score, TagSamples batch) {
    try {
      if (alarm.alertId() == null) {
        tracker.bind(writer.create(alarm, batch));
      } else if (!writer.update(alarm.alertId(), alarm)) {
        // 간호사가 이미 확인한 경보. 같은 사건으로 묶지 않고 새 경보를 만든다
        FallAlarm fresh = tracker.restart(window, batch.bootId(), score);
        tracker.bind(writer.create(fresh, batch));
      }
      if (retrying != null) {
        log.info("fall alert write recovered tag={} eventId={}", batch.tagId(), retrying);
        retrying = null;
      }
    } catch (RuntimeException e) {
      if (!alarm.eventId().equals(retrying)) {
        retrying = alarm.eventId();
        log.error(
            "fall alert write failed tag={} eventId={}, retried every window until saved",
            batch.tagId(),
            alarm.eventId(),
            e);
      }
    }
  }
}
