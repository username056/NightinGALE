package com.ssafy.nightingale.device.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.dto.DeviceRegisterRequest;
import com.ssafy.nightingale.device.dto.DeviceStatus;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import com.ssafy.nightingale.ward.service.WardService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * 장치 연결이 이어지거나 끊기면, 배터리가 바뀌면, 새 장치가 생기면 그 병동으로 device.status 를 보낸다. 시각을 직접 넣고, 스케줄러가 도는 빈과 따로 만든
 * 감시기로 보낸 메시지를 모은다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class DeviceStatusMonitorTest {

  @Autowired private DeviceService deviceService;
  @Autowired private WardService wardService;

  private final List<Sent> sent = new ArrayList<>();

  @Test
  void onlyConnectionAndBatteryChangesAreSent() {
    Device tag = newTag();
    DeviceStatusMonitor monitor = new DeviceStatusMonitor(deviceService, wardService, recorder());
    Instant t0 = Instant.now();

    monitor.check(t0);
    assertThat(sentFor(tag)).as("서버가 뜬 뒤 첫 확인의 상태는 스냅샷으로 받으므로 보내지 않는다").isEmpty();

    deviceService.touch(tag.getId(), t0, 80);
    monitor.check(t0.plusSeconds(1));
    monitor.check(t0.plusSeconds(4));
    assertThat(sentFor(tag)).singleElement().satisfies(s -> assertThat(s.online()).isTrue());
    assertThat(sentFor(tag).getFirst().battery()).isEqualTo(80);

    deviceService.touch(tag.getId(), t0.plusSeconds(6), 79);
    monitor.check(t0.plusSeconds(7));
    assertThat(sentFor(tag)).hasSize(2);
    assertThat(sentFor(tag).getLast().battery()).isEqualTo(79);

    monitor.check(t0.plusSeconds(6).plus(Device.OFFLINE_AFTER).plusSeconds(1));
    assertThat(sentFor(tag)).hasSize(3);
    assertThat(sentFor(tag).getLast().online()).isFalse();
    assertThat(sent).allSatisfy(s -> assertThat(s.type()).isEqualTo(MessageTypes.DEVICE_STATUS));
  }

  @Test
  void deviceRegisteredAfterTheFirstCheckIsAnnouncedOnce() {
    DeviceStatusMonitor monitor = new DeviceStatusMonitor(deviceService, wardService, recorder());
    Instant now = Instant.now();
    monitor.check(now);

    Device tag = newTag();
    monitor.check(now.plusSeconds(1));
    monitor.check(now.plusSeconds(2));

    assertThat(sentFor(tag)).singleElement().satisfies(s -> assertThat(s.online()).isFalse());
  }

  private Device newTag() {
    return deviceService.register(
        new DeviceRegisterRequest(
            "monitor-" + UUID.randomUUID().toString().substring(0, 8),
            Device.PATIENT_TAG,
            null,
            null,
            "ward-3",
            null));
  }

  private List<DeviceStatus> sentFor(Device device) {
    return sent.stream()
        .filter(s -> s.wardId().equals("ward-3"))
        .map(s -> (DeviceStatus) s.payload())
        .filter(status -> status.deviceId().equals(device.getCode()))
        .toList();
  }

  private RealtimePublisher recorder() {
    return new RealtimePublisher() {
      @Override
      public void broadcast(String wardId, String type, Object payload) {
        sent.add(new Sent(wardId, type, payload));
      }

      @Override
      public long currentSeq(String wardId) {
        return 0;
      }
    };
  }

  private record Sent(String wardId, String type, Object payload) {}
}
