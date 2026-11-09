package com.ssafy.nightingale.fall.service;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.fall.dto.SensorBatchRequest.TagAccel;
import com.ssafy.nightingale.fall.dto.SensorBatchRequest.UwbRange;
import com.ssafy.nightingale.fall.dto.UwbRangeBatchRequest;
import com.ssafy.nightingale.fall.dto.UwbRangeBatchRequest.AnchorRange;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import com.ssafy.nightingale.ward.service.WardService;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 앵커가 잰 UWB 거리를 시험 중에 볼 수 있게 내보낸다({@code nightingale.fall.uwb-debug}, 기본 끔). 저장하지 않는다.
 *
 * <ul>
 *   <li>입력 두 가지: FD-01 에 함께 실린 {@code uwb}(앵커 = 보낸 게이트웨이), 앵커 거리 전용 입구 {@code
 *       /api/internal/uwb-ranges}(앵커 여럿, 중계 포함)
 *   <li>로그: 앵커·태그마다 한 줄 {@code uwb anchor=… tag=… gateway=… ok=…/… cm=[…]}. 서버에서 {@code docker logs
 *       -f … | grep uwb}
 *   <li>병동 WebSocket: {@code uwb.range}. 태그가 속한 병동으로 보낸다. 웹 대시보드는 쓰지 않는다
 * </ul>
 *
 * <p>위치 서버로 넘기기: {@code nightingale.fall.ranges-mqtt} 가 켜져 있으면 디버그 설정과 상관없이 받은 측거를 {@link
 * UwbRangePublisher} 로 MQTT {@code nightingale/ranges} 에 보낸다(서버 위치 계산 S15P31C101-625). 태그를 몰라도
 * 보낸다(위치 서버가 계산하고, 장치·병동 확인은 위치를 받는 {@code positioning} 모듈이 한다).
 *
 * <p>정식 앵커 측정 입력(형식·API)은 S15P31C101-497 에서 정한다. 그때 이 경로는 없앤다.
 */
@Slf4j
@Component
public class UwbDebugRelay {

  private final boolean enabled;
  private final DeviceService deviceService;
  private final WardService wardService;
  private final RealtimePublisher realtimePublisher;

  /** 위치 서버로 넘기기. ranges-mqtt 가 꺼져 있으면 없다 */
  private final UwbRangePublisher rangePublisher;

  public UwbDebugRelay(
      NightingaleProperties props,
      DeviceService deviceService,
      WardService wardService,
      RealtimePublisher realtimePublisher,
      ObjectProvider<UwbRangePublisher> rangePublisher) {
    this.enabled = props.fall().uwbDebug();
    this.deviceService = deviceService;
    this.wardService = wardService;
    this.realtimePublisher = realtimePublisher;
    this.rangePublisher = rangePublisher.getIfAvailable();
    if (enabled) {
      log.info("nightingale.fall.uwb-debug is on, UWB ranges are logged and sent as uwb.range");
    }
  }

  /** FD-01 에 함께 온 측거. 앵커는 보낸 게이트웨이다. 수신을 막지 않도록 실패는 로그만 남긴다. */
  public void relay(String gatewayId, TagAccel tag, Device device, Instant receivedAt) {
    List<UwbRange> ranges = tag.uwb();
    if (ranges == null || ranges.isEmpty()) {
      return;
    }
    forward(gatewayId, tag.tagId(), gatewayId, receivedAt, ranges);
    if (!enabled) {
      return;
    }
    try {
      publish(gatewayId, tag.tagId(), gatewayId, device, receivedAt, ranges);
    } catch (RuntimeException e) {
      log.warn("uwb debug relay failed tag={}", tag.tagId(), e);
    }
  }

  /**
   * 앵커 거리 전용 입구로 온 묶음. 앵커·태그별로 나눠 내보낸다. 모르는 태그는 건너뛴다.
   *
   * @return 받은 측거 수. 꺼져 있어도 받기는 하므로(게이트웨이가 버퍼에서 지우게) 요청의 측거 수를 그대로 돌려준다
   */
  public int relay(UwbRangeBatchRequest request, Instant receivedAt) {
    if (!enabled && rangePublisher == null) {
      return request.ranges().size();
    }
    Map<String, List<AnchorRange>> byAnchorTag =
        request.ranges().stream()
            .collect(
                Collectors.groupingBy(
                    r -> r.anchorId() + "\u0000" + r.tagId(),
                    LinkedHashMap::new,
                    Collectors.toList()));
    for (List<AnchorRange> group : byAnchorTag.values()) {
      AnchorRange first = group.getFirst();
      List<UwbRange> ranges =
          group.stream().map(r -> new UwbRange(r.ms(), r.status(), r.distanceCm())).toList();
      forward(first.anchorId(), first.tagId(), request.gatewayId(), receivedAt, ranges);
      if (!enabled) {
        continue;
      }
      try {
        Optional<Device> device = deviceService.findByCode(first.tagId());
        if (device.isEmpty()) {
          log.warn("uwb ranges for unknown tag={} anchor={}", first.tagId(), first.anchorId());
          continue;
        }
        publish(
            first.anchorId(), first.tagId(), request.gatewayId(), device.get(), receivedAt, ranges);
      } catch (RuntimeException e) {
        log.warn("uwb debug relay failed tag={} anchor={}", first.tagId(), first.anchorId(), e);
      }
    }
    return request.ranges().size();
  }

  private void publish(
      String anchorId,
      String tagId,
      String gatewayId,
      Device device,
      Instant receivedAt,
      List<UwbRange> ranges) {
    long ok = ranges.stream().filter(UwbDebugRelay::isOk).count();
    String cm =
        ranges.stream()
            .map(
                r ->
                    isOk(r)
                        ? String.valueOf(r.distanceCm())
                        : "x" + Integer.toHexString(r.status()))
            .collect(Collectors.joining(","));
    log.info(
        "uwb anchor={} tag={} gateway={} ok={}/{} cm=[{}]",
        anchorId,
        tagId,
        gatewayId,
        ok,
        ranges.size(),
        cm);
    if (device.getWardId() == null) {
      return;
    }
    wardService
        .codeOf(device.getWardId())
        .ifPresent(
            ward ->
                realtimePublisher.broadcast(
                    ward,
                    MessageTypes.UWB_RANGE,
                    new UwbRangePayload(anchorId, tagId, gatewayId, receivedAt, ranges)));
  }

  /** 위치 서버로 넘긴다. 실패해도 수신·디버그 처리는 계속한다 */
  private void forward(
      String anchorId, String tagId, String gatewayId, Instant receivedAt, List<UwbRange> ranges) {
    if (rangePublisher == null) {
      return;
    }
    try {
      rangePublisher.publish(anchorId, tagId, gatewayId, receivedAt, ranges);
    } catch (RuntimeException e) {
      log.warn("uwb ranges forward failed tag={} anchor={}", tagId, anchorId, e);
    }
  }

  private static boolean isOk(UwbRange r) {
    return r.status() == 0 && r.distanceCm() != 0xFFFF;
  }

  /**
   * {@code uwb.range} payload. ranges 는 요청에 온 그대로(앵커 시각 ms, 상태, 거리 cm).
   *
   * @param anchorId 거리를 잰 앵커(예: A). FD-01 로 온 것은 게이트웨이 ID
   * @param gatewayId 서버로 보낸 게이트웨이. 앵커가 중계를 거치면 앵커와 다르다
   */
  public record UwbRangePayload(
      String anchorId, String tagId, String gatewayId, Instant receivedAt, List<UwbRange> ranges) {}
}
