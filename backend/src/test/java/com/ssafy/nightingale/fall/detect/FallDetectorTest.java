package com.ssafy.nightingale.fall.detect;

import static com.ssafy.nightingale.fall.detect.FallTestData.batch;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.fall.scoring.FallScorer;
import com.ssafy.nightingale.fall.scoring.ScoreRequest;
import com.ssafy.nightingale.fall.scoring.WindowScore;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** 태그별 작업 큐: 밀림 한도 안에서는 전부 판정, 넘으면 오래된 묶음부터 버리되 최신 묶음은 남긴다. Docker 불필요 */
class FallDetectorTest {

  /** AI 가 막혀 있는 동안 판정이 밀린다. 풀면 쌓인 묶음을 처리한다 */
  private final CountDownLatch aiReleased = new CountDownLatch(1);

  private final CountDownLatch firstCallStarted = new CountDownLatch(1);
  private final List<Long> scoredWindowEnds = new CopyOnWriteArrayList<>();
  private FallDetector detector;

  @AfterEach
  void tearDown() {
    aiReleased.countDown();
    detector.destroy();
  }

  @Test
  void withinTheLagLimitEveryBatchIsScored() throws Exception {
    detector = detector(Duration.ofSeconds(60));

    detector.accept(batch("b1", 1, 100));
    firstCallStarted.await(5, TimeUnit.SECONDS);
    detector.accept(batch("b1", 101, 10));
    detector.accept(batch("b1", 111, 10));
    aiReleased.countDown();

    awaitScored(3);
    assertThat(scoredWindowEnds).containsExactly(100L, 110L, 120L);
  }

  @Test
  void overTheLagLimitOldestBatchesAreDroppedButTheNewestIsKept() throws Exception {
    // 한도 2초 = 100샘플. 처리 중인 묶음(100)만으로 한도에 닿는다
    detector = detector(Duration.ofSeconds(2));

    detector.accept(batch("b1", 1, 100));
    firstCallStarted.await(5, TimeUnit.SECONDS);
    detector.accept(batch("b1", 101, 100));
    detector.accept(batch("b1", 201, 100));
    detector.accept(batch("b1", 301, 100));
    aiReleased.countDown();

    // 101~200, 201~300 은 버려지고 301~400 만 판정(앞과 4초 공백이라 새로 채운 창)
    awaitScored(2);
    assertThat(scoredWindowEnds).containsExactly(100L, 400L);
  }

  private FallDetector detector(Duration maxLag) {
    FallScorer scorer =
        new FallScorer() {
          @Override
          public boolean enabled() {
            return true;
          }

          @Override
          public Optional<WindowScore> score(ScoreRequest request) {
            firstCallStarted.countDown();
            try {
              aiReleased.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
            scoredWindowEnds.add(request.samples().getLast().seq());
            return Optional.of(FallTestData.score(0.1));
          }
        };
    NightingaleProperties props =
        new NightingaleProperties(
            null, null, null, null, null, null, FallTestData.settings(maxLag), null);
    return new FallDetector(props, scorer, mock(FallAlertWriter.class), FallConfirm.ALWAYS);
  }

  private void awaitScored(int count) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (scoredWindowEnds.size() < count && System.nanoTime() < deadline) {
      Thread.sleep(10);
    }
    // 더 처리될 게 없는지 잠깐 더 본다
    Thread.sleep(100);
  }
}
