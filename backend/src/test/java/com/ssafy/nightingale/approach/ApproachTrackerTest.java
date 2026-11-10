package com.ssafy.nightingale.approach;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.approach.ApproachTracker.Decision;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** 연속 2초 안에 있어야 경보, 벗어나 120초 지나야 재경보. Docker 불필요. */
class ApproachTrackerTest {

  private static final Instant T0 = Instant.parse("2026-11-10T05:00:00Z");
  private final ApproachTracker tracker = new ApproachTracker(2, 120);

  @Test
  void needsTwoConsecutiveSecondsThenAlertsOnce() {
    assertThat(tracker.update("tag", true, T0)).isEqualTo(Decision.NONE);
    assertThat(tracker.update("tag", true, T0.plusSeconds(1))).isEqualTo(Decision.NONE);
    assertThat(tracker.update("tag", true, T0.plusSeconds(2))).isEqualTo(Decision.TRIGGER);
    assertThat(tracker.episodeStart("tag")).contains(T0);
    // 계속 머물러도 다시 내지 않는다
    assertThat(tracker.update("tag", true, T0.plusSeconds(30))).isEqualTo(Decision.NONE);
  }

  @Test
  void oneSecondBlipDoesNotAlert() {
    tracker.update("tag", true, T0);
    assertThat(tracker.update("tag", false, T0.plusSeconds(1))).isEqualTo(Decision.NONE);
    // 1초 뒤 다시 들어옴: 같은 에피소드라 시작 시각은 T0, 2초 조건은 이미 채움 → 경보
    assertThat(tracker.update("tag", true, T0.plusSeconds(2))).isEqualTo(Decision.TRIGGER);
  }

  @Test
  void rearmsAfterLeavingLongEnough() {
    tracker.update("tag", true, T0);
    tracker.update("tag", true, T0.plusSeconds(2));
    // 반경 밖으로 나가 121초 뒤 → 잊음
    assertThat(tracker.update("tag", false, T0.plusSeconds(123))).isEqualTo(Decision.NONE);
    assertThat(tracker.size()).isZero();
    // 다시 접근하면 새 에피소드
    assertThat(tracker.update("tag", true, T0.plusSeconds(200))).isEqualTo(Decision.NONE);
    assertThat(tracker.update("tag", true, T0.plusSeconds(202))).isEqualTo(Decision.TRIGGER);
    assertThat(tracker.episodeStart("tag")).contains(T0.plusSeconds(200));
  }

  @Test
  void leavingBrieflyKeepsTheEpisode() {
    tracker.update("tag", true, T0);
    tracker.update("tag", true, T0.plusSeconds(2));
    tracker.update("tag", false, T0.plusSeconds(10));
    // 60초 뒤 돌아옴(재경보 120초 전) → 같은 에피소드, 경보 없음
    assertThat(tracker.update("tag", true, T0.plusSeconds(60))).isEqualTo(Decision.NONE);
  }

  @Test
  void tagsAreIndependent() {
    tracker.update("a", true, T0);
    tracker.update("a", true, T0.plusSeconds(2));
    assertThat(tracker.update("b", true, T0.plusSeconds(2))).isEqualTo(Decision.NONE);
    assertThat(tracker.update("b", true, T0.plusSeconds(4))).isEqualTo(Decision.TRIGGER);
  }
}
