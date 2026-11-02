package com.ssafy.nightingale.fall.detect;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * 태그 하나의 최근 샘플 버퍼. 샘플을 넣으면 판정 간격마다 창을 만들어 돌려준다(50Hz 면 10샘플마다 최근 100샘플).
 *
 * <ul>
 *   <li>재부팅(bootId 변경)이나 창 길이보다 긴 공백이 생기면 버퍼를 비우고 처음부터 채운다
 *   <li>짧게 빠진 순번은 그대로 둔다. AI 가 결측으로 처리한다
 *   <li>한 스레드에서만 쓴다(태그별 작업 큐)
 * </ul>
 */
final class TagStream {

  private final int windowSamples;
  private final int hopSamples;
  private final long maxGapMs;
  private final ArrayDeque<Sample> buffer;

  private String bootId;
  private Sample last;
  private int sinceLastWindow;
  private boolean continuous;

  /**
   * @param maxGapMs 샘플 사이가 이보다 벌어지면 끊긴 것으로 본다(창 길이)
   */
  TagStream(int windowSamples, int hopSamples, long maxGapMs) {
    if (windowSamples <= 0 || hopSamples <= 0) {
      throw new IllegalArgumentException("창·간격 샘플 수는 1 이상이어야 합니다.");
    }
    this.windowSamples = windowSamples;
    this.hopSamples = hopSamples;
    this.maxGapMs = maxGapMs;
    this.buffer = new ArrayDeque<>(windowSamples);
  }

  /** 새 샘플을 넣고, 이번에 판정할 창들을 시간 순서대로 돌려준다 */
  List<AccelWindow> append(TagSamples batch) {
    if (!batch.bootId().equals(bootId)) {
      reset();
      bootId = batch.bootId();
    }
    List<AccelWindow> windows = new ArrayList<>();
    for (Sample sample : batch.samples()) {
      if (last != null && sample.seq() <= last.seq()) {
        continue; // 이미 넣은 샘플(저장 쪽에서 걸러지지만 큐가 밀려 순서가 바뀐 경우 대비)
      }
      if (last != null && sample.tMs() - last.tMs() > maxGapMs) {
        reset();
      }
      buffer.addLast(sample);
      if (buffer.size() > windowSamples) {
        buffer.removeFirst();
      }
      last = sample;
      sinceLastWindow++;
      if (buffer.size() == windowSamples && sinceLastWindow >= hopSamples) {
        windows.add(
            new AccelWindow(
                List.copyOf(buffer),
                sample.seq(),
                batch.toInstant(sample.tMs()),
                batch.clockBasis(),
                continuous));
        sinceLastWindow = 0;
        continuous = true;
      }
    }
    return windows;
  }

  private void reset() {
    buffer.clear();
    last = null;
    sinceLastWindow = 0;
    continuous = false;
  }
}
