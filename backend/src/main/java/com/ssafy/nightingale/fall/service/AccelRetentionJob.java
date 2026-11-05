package com.ssafy.nightingale.fall.service;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.fall.repository.AccelBatchRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 보관 기간({@code nightingale.fall.retention}, 기본 5분)이 지난 가속도 원시값을 30초마다 지운다. 태그 하나가 하루에 약 430만 샘플을
 * 보내므로 그대로 두면 DB 가 계속 커진다. 판정은 메모리의 창으로 하고 경보는 {@code alert} 에 남으므로 판정·경보에는 영향이 없다.
 */
@Slf4j
@Component
public class AccelRetentionJob {

  private final AccelBatchRepository accelBatchRepository;
  private final Duration retention;

  public AccelRetentionJob(AccelBatchRepository accelBatchRepository, NightingaleProperties props) {
    this.accelBatchRepository = accelBatchRepository;
    this.retention = props.fall().retention();
    if (enabled()) {
      log.info("accel_batch rows older than {} are deleted every 30s", retention);
    } else {
      log.info("nightingale.fall.retention is 0, accel_batch rows are kept");
    }
  }

  @Scheduled(initialDelay = 30, fixedDelay = 30, timeUnit = TimeUnit.SECONDS)
  void purgeNow() {
    purge(Instant.now());
  }

  /**
   * {@code now} 기준으로 보관 기간이 지난 행을 지운다.
   *
   * @return 지운 행 수. 보관 기간이 0 이면 지우지 않고 0
   */
  int purge(Instant now) {
    if (!enabled()) {
      return 0;
    }
    int deleted = accelBatchRepository.deleteReceivedBefore(now.minus(retention));
    if (deleted > 0) {
      log.debug("deleted {} accel_batch rows received before {}", deleted, now.minus(retention));
    }
    return deleted;
  }

  private boolean enabled() {
    return retention != null && retention.isPositive();
  }
}
