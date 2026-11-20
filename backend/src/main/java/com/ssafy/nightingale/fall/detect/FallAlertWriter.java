package com.ssafy.nightingale.fall.detect;

import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import com.ssafy.nightingale.positioning.LivePositions;
import com.ssafy.nightingale.positioning.PositionUpdated;
import com.ssafy.nightingale.safety.AlertCreateCommand;
import com.ssafy.nightingale.safety.AlertService;
import com.ssafy.nightingale.safety.AlertType;
import com.ssafy.nightingale.safety.CreatedAlert;
import com.ssafy.nightingale.ward.service.WardService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 판정한 낙상 의심을 경보로 남긴다. 저장·중복 판정·실시간 알림은 {@link AlertService}(백엔드 2)가 한다.
 *
 * <ul>
 *   <li>환자: 첫 경보 창 시각에 태그에 연결돼 있던 환자. 없으면 환자 미확인 경보
 *   <li>병동: 태그 장치의 병동
 *   <li>병실·침상·낙상 고위험: EMR 환자 조회(백엔드 1)가 생기기 전까지 비움
 *   <li>넘어진 곳: payload 의 {@code zoneId}. 경보를 만들기 직전 태그의 실시간 위치 구역({@link #zoneOf})
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FallAlertWriter {

  private final AlertService alertService;
  private final DeviceService deviceService;
  private final WardService wardService;
  private final PatientLinkService patientLinkService;
  private final LivePositions livePositions;

  /**
   * 태그가 지금 있는 구역. 경보는 넘어진 뒤(mmWave 확인까지 최대 약 10초)에 만들어지므로 쓰러져 있는 곳이다. 몸에 가려 수신이 끊겨도 stale(3초~) 동안은
   * 마지막 구역을 그대로 쓰고, unknown(30초 무수신)·서버 재시작 뒤 수신 전이면 null
   */
  public String zoneOf(String tagId) {
    return livePositions.lastOf(tagId).map(PositionUpdated::zoneId).orElse(null);
  }

  /**
   * 새 경보. 같은 eventId 경보가 이미 있으면(앞서 만들고 ID 를 못 받은 경우) 그 경보의 payload 를 지금 상태로 맞춘다.
   *
   * @return 경보 ID
   */
  public UUID create(FallAlarm alarm, TagSamples tag) {
    String wardCode =
        deviceService
            .findById(tag.deviceId())
            .map(Device::getWardId)
            .flatMap(wardService::codeOf)
            .orElse(null);
    String emrPatientId =
        patientLinkService.patientAt(tag.deviceId(), alarm.firstWindowEndAt()).orElse(null);
    CreatedAlert created =
        alertService.createAlert(
            new AlertCreateCommand(
                alarm.eventId(),
                AlertType.FALL_SUSPECT,
                tag.source(),
                tag.tagId(),
                emrPatientId,
                wardCode,
                null,
                null,
                null,
                null,
                alarm.firstWindowEndAt(),
                alarm.payload()));
    if (created.duplicated()) {
      update(created.alertId(), alarm);
    } else {
      log.info(
          "fall suspect alert created alertId={} eventId={} patient={} zone={} score={}",
          created.alertId(),
          alarm.eventId(),
          emrPatientId,
          alarm.zoneId(),
          alarm.score());
    }
    return created.alertId();
  }

  /**
   * 묶인 사건으로 기존 경보 payload 를 바꾼다.
   *
   * @return 간호사가 이미 확인해 열린 경보가 아니면(또는 지워졌으면) false. 이때는 새 경보를 만든다
   */
  public boolean update(UUID alertId, FallAlarm alarm) {
    try {
      alertService.updatePayload(alertId, alarm.payload());
      return true;
    } catch (BusinessException e) {
      if (e.getErrorCode() == ErrorCode.ALERT_NOT_OPEN
          || e.getErrorCode() == ErrorCode.ALERT_NOT_FOUND) {
        return false;
      }
      throw e;
    }
  }
}
