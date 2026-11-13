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
 * <p>mmWave 확인({@link FallConfirm})을 켜면 판정이 나도 바로 만들지 않고, 확인될 때까지 창마다(또는 mmWave 보고가 올 때 {@link
 * #recheck()}) 다시 묻는다. 기한이 지나면 버린다.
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
  private final FallConfirm confirm;

  /** 마지막으로 받은 묶음. 데이터 없이 다시 확인할 때(recheck) 경보에 넣을 태그·장치 정보 */
  private TagSamples lastBatch;

  /** 쓰기가 실패해 다시 시도 중인 eventId. 실패 로그를 사건당 한 번만 남기려고 */
  private String retrying;

  TagPipeline(
      String tagId,
      NightingaleProperties.Fall settings,
      FallScorer scorer,
      FallAlertWriter writer,
      FallConfirm confirm) {
    this.stream =
        new TagStream(
            settings.windowSamples(), settings.hopSamples(), settings.window().toMillis());
    this.tracker = new FallAlarmTracker(tagId, settings.consecutiveWindows(), settings.merge());
    this.scorer = scorer;
    this.writer = writer;
    this.confirm = confirm;
  }

  void process(TagSamples batch) {
    lastBatch = batch;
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

  /**
   * 새 가속도 없이 확인을 기다리는 판정을 다시 본다(mmWave 보고가 왔을 때). 넘어진 뒤 태그 연결이 끊겨 창이 안 와도 경보가 나게. 이미 만든 경보는 건드리지
   * 않는다
   */
  void recheck() {
    if (lastBatch == null) {
      return;
    }
    tracker
        .unsaved()
        .filter(alarm -> alarm.radar() == null)
        .ifPresent(alarm -> write(alarm, null, null, lastBatch));
  }

  private void write(FallAlarm alarm, AccelWindow window, WindowScore score, TagSamples batch) {
    if (alarm.alertId() == null && alarm.radar() == null) {
      FallConfirm.Decision decision = confirm.check(alarm);
      switch (decision.state()) {
        case WAITING -> {
          return;
        }
        case EXPIRED -> {
          log.info(
              "fall not confirmed by mmwave, dropped tag={} eventId={} score={}",
              batch.tagId(),
              alarm.eventId(),
              alarm.score());
          tracker.discard();
          return;
        }
        case CONFIRMED -> {
          if (decision.radar() != null) {
            alarm = tracker.confirm(decision.radar());
            log.info(
                "fall confirmed by mmwave tag={} eventId={} radar={}",
                batch.tagId(),
                alarm.eventId(),
                decision.radar());
          }
        }
      }
    }
    try {
      if (alarm.alertId() == null) {
        alarm = locate(alarm, batch);
        tracker.bind(writer.create(alarm, batch));
      } else if (!writer.update(alarm.alertId(), alarm)) {
        // 간호사가 이미 확인한 경보. 같은 사건으로 묶지 않고 새 경보를 만든다
        // 같은 낙상이 이어지는 것이라 앞 경보의 mmWave 확인을 그대로 쓴다
        FallAlarm fresh = tracker.restart(window, batch.bootId(), score);
        if (alarm.radar() != null) {
          fresh = tracker.confirm(alarm.radar());
        }
        fresh = locate(fresh, batch);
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

  /** 넘어진 곳 구역을 아직 못 잡았으면 지금 태그 위치에서 잡는다. 한 번 잡으면 묶이는 창·재시도에서 바꾸지 않는다 */
  private FallAlarm locate(FallAlarm alarm, TagSamples batch) {
    if (alarm.zoneId() != null) {
      return alarm;
    }
    return tracker.locate(writer.zoneOf(batch.tagId()));
  }
}
