package com.ssafy.nightingale.fall.service;

import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.fall.detect.ClockBasis;
import com.ssafy.nightingale.fall.detect.FallDetector;
import com.ssafy.nightingale.fall.detect.Sample;
import com.ssafy.nightingale.fall.detect.TagSamples;
import com.ssafy.nightingale.fall.dto.SensorBatchRequest;
import com.ssafy.nightingale.fall.dto.SensorBatchRequest.AccelSample;
import com.ssafy.nightingale.fall.dto.SensorBatchRequest.TagAccel;
import com.ssafy.nightingale.fall.dto.SensorBatchResponse;
import com.ssafy.nightingale.fall.dto.SensorBatchResponse.Status;
import com.ssafy.nightingale.fall.dto.SensorBatchResponse.TagAck;
import com.ssafy.nightingale.fall.repository.AccelBatchRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 가속도 묶음 수신(FD-01). 태그마다 이미 받은 샘플을 빼고 저장한 뒤 바로 ACK 한다.
 *
 * <ul>
 *   <li>중복: {@code (태그, boot_id, seq)} 가 이미 있으면 건너뛴다. 재전송·묶음이 겹쳐도 같은 샘플은 한 번만 저장
 *   <li>한도: 태그당 {@value SensorBatchRequest#MAX_SAMPLES_PER_TAG} 개까지 받고 나머지는 {@code ackSeq} 로 재전송을
 *       받는다. 요청 전체를 거절하지 않아 다른 태그는 영향이 없다
 *   <li>판정: 새로 저장한 샘플만 {@link FallDetector} 로 넘긴다. AI 호출은 기다리지 않는다
 *   <li>태그끼리는 따로 커밋. 한 태그가 실패해도 앞서 저장한 태그 샘플은 남는다
 * </ul>
 */
@Slf4j
@Service
public class AccelIngestService {

  private final DeviceService deviceService;
  private final AccelBatchRepository accelBatchRepository;
  private final FallDetector fallDetector;
  private final TransactionTemplate transaction;
  private final UwbDebugRelay uwbDebugRelay;
  private final TagClock tagClock = new TagClock();

  public AccelIngestService(
      DeviceService deviceService,
      AccelBatchRepository accelBatchRepository,
      FallDetector fallDetector,
      PlatformTransactionManager transactionManager,
      UwbDebugRelay uwbDebugRelay) {
    this.deviceService = deviceService;
    this.accelBatchRepository = accelBatchRepository;
    this.fallDetector = fallDetector;
    this.uwbDebugRelay = uwbDebugRelay;
    this.transaction = new TransactionTemplate(transactionManager);
  }

  /**
   * @param source 게이트웨이 수신은 AUTO, 재생 도구는 REPLAY
   */
  public SensorBatchResponse ingest(SensorBatchRequest request, Source source) {
    Instant receivedAt = Instant.now();
    List<TagAck> results =
        request.accel().stream().map(tag -> ingest(request, tag, source, receivedAt)).toList();
    return new SensorBatchResponse(results);
  }

  private TagAck ingest(
      SensorBatchRequest request, TagAccel tag, Source source, Instant receivedAt) {
    // 받을 수 없는 묶음(순서 오류·모르는 태그)은 다시 보내도 같으니 끝까지 ACK 해서 게이트웨이 버퍼에서 지우게 한다
    long lastSeq = tag.lastSample().seq();
    List<AccelSample> accepted = accepted(tag.samples());
    if (!isAscending(accepted)) {
      log.warn(
          "accel batch rejected, samples not ascending tag={} boot={}", tag.tagId(), tag.bootId());
      return ack(tag, Status.INVALID, 0, 0, lastSeq);
    }
    Optional<Device> device = deviceService.findByCode(tag.tagId());
    if (device.isEmpty()) {
      log.warn("accel batch from unknown tag={} gateway={}", tag.tagId(), request.gatewayId());
      return ack(tag, Status.UNKNOWN_DEVICE, 0, 0, lastSeq);
    }
    UUID deviceId = device.get().getId();
    uwbDebugRelay.relay(request.gatewayId(), tag, device.get(), receivedAt);
    List<Sample> samples = accepted.stream().map(AccelIngestService::toSample).toList();
    // 게이트웨이 수신 시각은 요청의 마지막 샘플 기준(잘라 받아도 그대로)
    Long gatewayRxAtMs = request.clockSynced() ? tag.lastSampleRxAtMs() : null;

    List<Sample> stored;
    try {
      stored =
          transaction.execute(
              status ->
                  storeNew(deviceId, tag, samples, gatewayRxAtMs, receivedAt, request, source));
    } catch (DuplicateKeyException e) {
      // 같은 묶음이 동시에 들어와 다른 요청이 먼저 저장함(잠금으로 거의 없지만 마지막 방어선)
      stored = List.of();
    }

    // 저장한 샘플은 여기서 반드시 판정으로 넘긴다. 재전송되면 이미 받은 샘플로 걸러져 다시 넘길 기회가 없다
    if (!stored.isEmpty()) {
      long lastTMs = tag.lastSample().tMs();
      ClockBasis clockBasis;
      long epochOffsetMs;
      if (gatewayRxAtMs != null) {
        clockBasis = ClockBasis.GATEWAY;
        epochOffsetMs = gatewayRxAtMs - lastTMs;
      } else {
        clockBasis = ClockBasis.SERVER;
        epochOffsetMs =
            tagClock.serverOffset(deviceId, tag.bootId(), receivedAt.toEpochMilli() - lastTMs);
      }
      fallDetector.accept(
          new TagSamples(
              deviceId,
              tag.tagId(),
              tag.bootId(),
              tag.placement(),
              tag.rangeG(),
              epochOffsetMs,
              clockBasis,
              source,
              stored));
    }
    touch(deviceId, receivedAt, tag.battery());
    boolean truncated = accepted.size() < tag.samples().size();
    return ack(
        tag,
        truncated ? Status.TRUNCATED : Status.STORED,
        stored.size(),
        samples.size() - stored.size(),
        accepted.getLast().seq());
  }

  /** 연결 상태 갱신. 대시보드 표시용이라 실패해도 수신은 성공으로 둔다 */
  private void touch(UUID deviceId, Instant receivedAt, Integer battery) {
    try {
      deviceService.touch(deviceId, receivedAt, battery);
    } catch (RuntimeException e) {
      log.warn("device last-seen update failed deviceId={}", deviceId, e);
    }
  }

  /** 이미 받은 순번을 빼고 저장한다. 저장한 샘플을 돌려준다 */
  private List<Sample> storeNew(
      UUID deviceId,
      TagAccel tag,
      List<Sample> samples,
      Long gatewayRxAtMs,
      Instant receivedAt,
      SensorBatchRequest request,
      Source source) {
    accelBatchRepository.lockBoot(deviceId, tag.bootId());
    Set<Long> storedSeqs =
        accelBatchRepository.findStoredSeqs(
            deviceId, tag.bootId(), samples.getFirst().seq(), samples.getLast().seq());
    List<Sample> fresh = samples.stream().filter(s -> !storedSeqs.contains(s.seq())).toList();
    if (fresh.isEmpty()) {
      return fresh;
    }
    // 게이트웨이 시계가 맞을 때만: 마지막 샘플 수신 시각에서 태그 시각 차이만큼 거슬러 올라감
    Instant measuredAt =
        gatewayRxAtMs == null
            ? null
            : Instant.ofEpochMilli(
                gatewayRxAtMs - (tag.lastSample().tMs() - fresh.getFirst().tMs()));
    accelBatchRepository.insert(
        deviceId,
        tag.bootId(),
        fresh,
        tag.rangeG(),
        tag.placement(),
        measuredAt,
        receivedAt,
        request.gatewayId(),
        source);
    return fresh;
  }

  /** 한 번에 받는 앞부분. 한도를 넘는 뒤쪽은 게이트웨이가 ackSeq 다음부터 다시 보낸다 */
  private static List<AccelSample> accepted(List<AccelSample> samples) {
    return samples.size() > SensorBatchRequest.MAX_SAMPLES_PER_TAG
        ? samples.subList(0, SensorBatchRequest.MAX_SAMPLES_PER_TAG)
        : samples;
  }

  /** 순번은 엄격히 오르고 태그 시각은 줄지 않아야 한다 */
  private static boolean isAscending(List<AccelSample> samples) {
    for (int i = 1; i < samples.size(); i++) {
      AccelSample prev = samples.get(i - 1);
      AccelSample cur = samples.get(i);
      if (cur.seq() <= prev.seq() || cur.tMs() < prev.tMs()) {
        return false;
      }
    }
    return true;
  }

  private static Sample toSample(AccelSample s) {
    return new Sample(s.seq(), s.tMs(), s.ax(), s.ay(), s.az());
  }

  private static TagAck ack(
      TagAccel tag, Status status, int inserted, int duplicates, long ackSeq) {
    return new TagAck(tag.tagId(), tag.bootId(), status, inserted, duplicates, ackSeq);
  }
}
