package com.ssafy.nightingale.route;

import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.ward.dto.LayoutDocument;
import com.ssafy.nightingale.ward.dto.LayoutSettings;
import com.ssafy.nightingale.ward.service.LayoutService;
import com.ssafy.nightingale.ward.service.WardService;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 태그가 속한 병동의 배치를 읽어 잠깐 둔다. 배치 코드({@code ward})·장치 코드({@code device})는 손대지 않고 읽기만 한다.
 *
 * <p>배치가 없거나 읽지 못하면 빈 값을 준다. 그때는 야간을 기본값(22:00~06:00)으로 나누고 지도 그림 없이 판정한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RouteLayouts {

  static final Duration CACHE_TTL = Duration.ofSeconds(60);

  private final DeviceService deviceService;
  private final WardService wardService;
  private final LayoutService layoutService;

  /** 장치 ID → 병동 코드. 장치의 병동은 바뀌지 않는다고 본다(없으면 빈 문자열) */
  private final Map<UUID, String> wardCodes = new ConcurrentHashMap<>();

  private final Map<String, Cached> layouts = new ConcurrentHashMap<>();

  private record Cached(LayoutDocument layout, Instant loadedAt) {}

  /** 야간 시작·끝 */
  public record NightWindow(LocalTime start, LocalTime end) {

    static final NightWindow DEFAULT =
        new NightWindow(
            LocalTime.parse(LayoutSettings.DEFAULTS.nightStart()),
            LocalTime.parse(LayoutSettings.DEFAULTS.nightEnd()));
  }

  /** 그 태그 병동의 지금 배치. 없으면 빈 값 */
  public Optional<LayoutDocument> forDevice(UUID deviceId) {
    String wardCode = wardCodes.computeIfAbsent(deviceId, this::wardCodeOf);
    if (wardCode.isEmpty()) {
      return Optional.empty();
    }
    Instant now = Instant.now();
    Cached cached = layouts.get(wardCode);
    if (cached != null && now.isBefore(cached.loadedAt().plus(CACHE_TTL))) {
      return Optional.ofNullable(cached.layout());
    }
    LayoutDocument layout = null;
    try {
      layout = layoutService.active(wardCode);
    } catch (BusinessException e) {
      // 배치가 없는 병동
    } catch (RuntimeException e) {
      log.warn("route layout load failed ward={}", wardCode, e);
      if (cached != null) {
        return Optional.ofNullable(cached.layout()); // 옛 것으로 버틴다
      }
    }
    layouts.put(wardCode, new Cached(layout, now));
    return Optional.ofNullable(layout);
  }

  /** 그 태그 병동의 야간 시간. 배치가 없으면 기본값(22:00~06:00) */
  public NightWindow nightWindow(UUID deviceId) {
    return forDevice(deviceId)
        .map(LayoutDocument::settings)
        .filter(s -> s != null && s.nightStart() != null && s.nightEnd() != null)
        .map(s -> new NightWindow(LocalTime.parse(s.nightStart()), LocalTime.parse(s.nightEnd())))
        .orElse(NightWindow.DEFAULT);
  }

  private String wardCodeOf(UUID deviceId) {
    return deviceService
        .findById(deviceId)
        .map(Device::getWardId)
        .flatMap(wardService::codeOf)
        .orElse("");
  }
}
