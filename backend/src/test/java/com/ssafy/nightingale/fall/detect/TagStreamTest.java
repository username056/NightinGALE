package com.ssafy.nightingale.fall.detect;

import static com.ssafy.nightingale.fall.detect.FallTestData.batch;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 태그 버퍼: 창이 언제 나오는지, 언제 처음부터 다시 채우는지. Docker 불필요 */
class TagStreamTest {

  /** 50Hz·창 100샘플·간격 10샘플·공백 기준 2초 */
  private final TagStream stream = new TagStream(100, 10, 2000);

  @Test
  void firstWindowComesWhenTheBufferIsFullThenEveryHop() {
    assertThat(stream.append(batch("b1", 1, 99))).isEmpty();

    List<AccelWindow> first = stream.append(batch("b1", 100, 1));
    assertThat(first).hasSize(1);
    assertThat(first.getFirst().samples()).hasSize(100);
    assertThat(first.getFirst().endSeq()).isEqualTo(100);
    assertThat(first.getFirst().continuous()).isFalse();

    // 1초 묶음(50샘플)이면 창 5개
    List<AccelWindow> next = stream.append(batch("b1", 101, 50));
    assertThat(next).extracting(AccelWindow::endSeq).containsExactly(110L, 120L, 130L, 140L, 150L);
    assertThat(next).allMatch(AccelWindow::continuous);
    assertThat(next.getLast().samples().getFirst().seq()).isEqualTo(51);
  }

  @Test
  void windowTimeIsTheLastSampleOnTheCommonClock() {
    AccelWindow window = stream.append(batch("b1", 1, 100)).getFirst();

    // 태그 시각 100 × 20ms = 2초
    assertThat(window.endAt()).isEqualTo(Instant.parse("2026-11-03T05:00:02Z"));
  }

  @Test
  void rebootStartsOver() {
    stream.append(batch("b1", 1, 100));

    assertThat(stream.append(batch("b2", 1, 99))).isEmpty();
    List<AccelWindow> afterReboot = stream.append(batch("b2", 100, 1));
    assertThat(afterReboot).singleElement().satisfies(w -> assertThat(w.continuous()).isFalse());
  }

  @Test
  void gapLongerThanTheWindowStartsOver() {
    stream.append(batch("b1", 1, 100));

    // 순번 300 = 태그 시각 6초. 마지막(2초)에서 4초 공백
    assertThat(stream.append(batch("b1", 300, 99))).isEmpty();
  }

  @Test
  void shortGapIsKeptForTheAiToTreatAsMissing() {
    stream.append(batch("b1", 1, 100));

    // 105~109 가 빠졌지만 0.12초 공백이라 버퍼 유지. 101~104, 110~115 로 10샘플째에서 창
    stream.append(batch("b1", 101, 4));
    List<AccelWindow> windows = stream.append(batch("b1", 110, 6));
    assertThat(windows).singleElement().satisfies(w -> assertThat(w.continuous()).isTrue());
  }

  @Test
  void alreadyAppendedSamplesAreIgnored() {
    stream.append(batch("b1", 1, 100));

    assertThat(stream.append(batch("b1", 95, 6))).isEmpty();
  }
}
