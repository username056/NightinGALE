package com.ssafy.nightingale.fall.service;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.fall.dto.SensorBatchRequest.TagAccel;
import com.ssafy.nightingale.fall.dto.SensorBatchRequest.UwbRange;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import com.ssafy.nightingale.ward.service.WardService;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * FD-01 에 함께 온 UWB 측거를 시험 중에 볼 수 있게 내보낸다({@code nightingale.fall.uwb-debug}, 기본 끔). 저장하지 않는다.
 *
 * <ul>
 *   <li>로그: 묶음마다 한 줄 {@code uwb tag=… gateway=… ok=…/… cm=[…]}. 서버에서 {@code docker logs -f … | grep
 *       uwb}
 *   <li>병동 WebSocket: {@code uwb.range}. 태그가 속한 병동으로 보낸다. 웹 대시보드는 쓰지 않는다
 * </ul>
 *
 * <p>정식 앵커 측정 입력(형식·API)은 S15P31C101-497 에서 정한다. 그때 이 경로는 없앤다.
 */
@Slf4j
@Component
public class UwbDebugRelay {

  private final boolean enabled;
  private final WardService wardService;
  private final RealtimePublisher realtimePublisher;

  public UwbDebugRelay(
      NightingaleProperties props, WardService wardService, RealtimePublisher realtimePublisher) {
    this.enabled = props.fall().uwbDebug();
    this.wardService = wardService;
    this.realtimePublisher = realtimePublisher;
    if (enabled) {
      log.info(
          "nightingale.fall.uwb-debug is on, UWB ranges in FD-01 are logged and sent as uwb.range");
    }
  }

  /** 측거가 있으면 로그와 병동 WebSocket 으로 내보낸다. 꺼져 있거나 측거가 없으면 아무것도 하지 않는다. 수신을 막지 않도록 실패는 로그만 남긴다. */
  public void relay(String gatewayId, TagAccel tag, Device device, Instant receivedAt) {
    List<UwbRange> ranges = tag.uwb();
    if (!enabled || ranges == null || ranges.isEmpty()) {
      return;
    }
    try {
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
          "uwb tag={} gateway={} ok={}/{} cm=[{}]", tag.tagId(), gatewayId, ok, ranges.size(), cm);
      if (device.getWardId() != null) {
        wardService
            .codeOf(device.getWardId())
            .ifPresent(
                ward ->
                    realtimePublisher.broadcast(
                        ward,
                        MessageTypes.UWB_RANGE,
                        new UwbRangePayload(tag.tagId(), gatewayId, receivedAt, ranges)));
      }
    } catch (RuntimeException e) {
      log.warn("uwb debug relay failed tag={}", tag.tagId(), e);
    }
  }

  private static boolean isOk(UwbRange r) {
    return r.status() == 0 && r.distanceCm() != 0xFFFF;
  }

  /** {@code uwb.range} payload. ranges 는 요청에 온 그대로(게이트웨이 시각 ms, 상태, 거리 cm) */
  public record UwbRangePayload(
      String tagId, String gatewayId, Instant receivedAt, List<UwbRange> ranges) {}
}
