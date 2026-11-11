package com.ssafy.nightingale.fall.detect;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.fall.scoring.FallScorer;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 판정 입구. 태그마다 스레드 하나와 작업 큐를 둬서 같은 태그의 창은 순서대로 처리하고, 태그끼리는 서로 막지 않는다.
 *
 * <ul>
 *   <li>수신(FD-01)은 묶음을 큐에 넣고 바로 돌아간다. AI 가 느려도 ACK 는 늦어지지 않는다
 *   <li>밀림 한도는 데이터 시간으로 잡는다({@code max-lag}, 기본 60초). 낙상은 늦은 경보도 의미가 있어서, AI 가 잠깐 멈췄다 돌아오면 밀린 묶음을
 *       따라잡으며 전부 판정한다
 *   <li>AI 가 한도보다 오래 느리면 끝없이 쌓을 수 없어 오래된 묶음부터 버린다. 가장 최근 묶음은 버리지 않는다
 *   <li>{@code lag-warn}(기본 5초)보다 밀리면 경고 로그를 남긴다. 버리기 전에 AI 처리량 문제를 알 수 있게
 *   <li>잠시 쓰지 않은 태그의 스레드는 1분 뒤 정리된다. 버퍼·판정 상태는 남는다
 * </ul>
 */
@Slf4j
@Component
public class FallDetector implements DisposableBean {

  private final NightingaleProperties.Fall settings;
  private final FallScorer scorer;
  private final FallAlertWriter writer;
  private final FallConfirm confirm;
  private final ConcurrentMap<String, Worker> workers = new ConcurrentHashMap<>();

  @Autowired
  public FallDetector(
      NightingaleProperties props, FallScorer scorer, FallAlertWriter writer, MmwaveGate mmwave) {
    this(props, scorer, writer, mmwave.enabled() ? mmwave : FallConfirm.ALWAYS);
  }

  FallDetector(
      NightingaleProperties props, FallScorer scorer, FallAlertWriter writer, FallConfirm confirm) {
    this.settings = props.fall();
    this.scorer = scorer;
    this.writer = writer;
    this.confirm = confirm;
  }

  /** 새로 저장한 샘플을 판정 큐에 넣는다. AI 서버 주소가 없으면 아무것도 하지 않는다 */
  public void accept(TagSamples batch) {
    if (!scorer.enabled()) {
      return;
    }
    workers.computeIfAbsent(batch.tagId(), Worker::new).submit(batch);
  }

  /**
   * mmWave 보고가 왔다. 확인을 기다리는 태그마다 다시 확인한다(태그 작업 큐에 넣어 판정과 순서를 지킨다). 넘어진 뒤 태그 연결이 끊겨 가속도가 안 와도 경보가 나게
   */
  public void recheck() {
    workers.values().forEach(Worker::recheck);
  }

  @Override
  public void destroy() {
    workers.values().forEach(worker -> worker.executor.shutdownNow());
  }

  /** 태그 하나의 작업 큐와 판정 흐름 */
  private final class Worker {

    private final String tagId;
    private final ThreadPoolExecutor executor;
    private final TagPipeline pipeline;

    /** 큐에 있거나 처리 중인 샘플 수. 판정이 몇 초치 데이터만큼 밀렸는지 */
    private final AtomicLong pendingSamples = new AtomicLong();

    private volatile boolean lagging;

    Worker(String tagId) {
      this.tagId = tagId;
      this.executor =
          new ThreadPoolExecutor(
              1,
              1,
              1,
              TimeUnit.MINUTES,
              new LinkedBlockingQueue<>(),
              Thread.ofPlatform().name("fall-" + tagId).daemon().factory());
      this.executor.allowCoreThreadTimeOut(true);
      this.pipeline = new TagPipeline(tagId, settings, scorer, writer, confirm);
    }

    void recheck() {
      executor.execute(
          () -> {
            try {
              pipeline.recheck();
            } catch (RuntimeException e) {
              log.error("fall recheck failed tag={}", tagId, e);
            }
          });
    }

    void submit(TagSamples batch) {
      pendingSamples.addAndGet(batch.samples().size());
      executor.execute(new BatchTask(this, batch));
      dropOverLimit();
    }

    /** 밀림이 한도를 넘으면 큐 앞(오래된 묶음)부터 버린다. 가장 최근 묶음 하나는 남긴다 */
    private void dropOverLimit() {
      long dropped = 0;
      while (pendingSamples.get() > settings.maxLagSamples() && executor.getQueue().size() > 1) {
        if (!(executor.getQueue().poll() instanceof BatchTask oldest)) {
          break;
        }
        int size = oldest.batch().samples().size();
        pendingSamples.addAndGet(-size);
        dropped += size;
      }
      if (dropped > 0) {
        log.warn(
            "fall scoring lagged over {}, dropped oldest {} samples tag={}",
            settings.maxLag(),
            dropped,
            tagId);
      }
    }

    private void run(TagSamples batch) {
      warnIfLagging();
      try {
        pipeline.process(batch);
      } catch (RuntimeException e) {
        log.error("fall scoring failed tag={}", tagId, e);
      } finally {
        pendingSamples.addAndGet(-batch.samples().size());
      }
    }

    /** 밀리기 시작할 때와 따라잡았을 때만 로그를 남긴다 */
    private void warnIfLagging() {
      Duration lag = Duration.ofMillis(pendingSamples.get() * 1000 / settings.sampleRateHz());
      boolean over = lag.compareTo(settings.lagWarn()) > 0;
      if (over && !lagging) {
        lagging = true;
        log.warn(
            "fall scoring is {} behind tag={}, fall AI may be slower than real time", lag, tagId);
      } else if (!over && lagging) {
        lagging = false;
        log.info("fall scoring caught up tag={}", tagId);
      }
    }
  }

  /** 큐에서 버릴 때 샘플 수를 알 수 있게 묶음을 들고 있는 작업 */
  private record BatchTask(Worker worker, TagSamples batch) implements Runnable {

    @Override
    public void run() {
      worker.run(batch);
    }
  }
}
