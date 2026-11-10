package com.ssafy.nightingale.approach;

import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.positioning.PositionUpdated;
import com.ssafy.nightingale.safety.AlertCreateCommand;
import com.ssafy.nightingale.safety.AlertService;
import com.ssafy.nightingale.safety.AlertType;
import com.ssafy.nightingale.safety.CreatedAlert;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 접근·진입 경보를 만든다. 저장·중복 판정·{@code safety.event.created} 전송은 기존 {@link AlertService} 가 한다(낙상 경보와 같은
 * 길). 둘 다 경보 종류는 {@code EXIT_APPROACH}(웹 kind {@code exit_approach})이고 {@code payload.kind} 로 구분한다.
 *
 * <ul>
 *   <li>eventId {@code approach:태그:구역:에피소드시작초} 또는 {@code entry:태그:구역:에피소드시작초}. 같은 에피소드가 다시 와도 새 경보를
 *       만들지 않는다
 *   <li>병실·침상·낙상 고위험은 EMR 명단에서. EMR 이 안 되거나 환자 미확인이면 비운다
 *   <li>재생 도구가 넣은 위치면 출처 REPLAY(대시보드가 '재생' 표시)
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ApproachAlertWriter {

  /** 경보 종류. eventId 접두사와 {@code payload.kind} 값 */
  public enum Kind {
    /** 출입문 접근 반경 안에 머묾 */
    APPROACH("approach"),
    /** 위험 구역 안으로 들어감 */
    ENTRY("entry");

    private final String code;

    Kind(String code) {
      this.code = code;
    }

    public String code() {
      return code;
    }
  }

  private final AlertService alertService;
  private final EmrPatientService emrPatientService;

  /**
   * @param kind 접근인지 진입인지
   * @param tagCode 태그 장치 코드
   * @param position 경보 시점 위치(환자 ID 포함)
   * @param wardCode 태그 장치의 병동
   * @param hit 가장 가까운 위험 구역
   * @param radiusM 접근 반경(배치 설정값)
   * @param episodeStart 반경(접근) 또는 구역(진입)에 처음 들어온 시각
   */
  public CreatedAlert raise(
      Kind kind,
      String tagCode,
      PositionUpdated position,
      String wardCode,
      RestrictedGeometry.Hit hit,
      double radiusM,
      Instant episodeStart) {
    EmrPatient patient = lookup(position.emrPatientId());
    String summary = summaryOf(kind, hit);
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("kind", kind.code());
    payload.put("zoneId", hit.zoneId());
    payload.put("zoneLabel", hit.zoneLabel());
    payload.put("doorId", hit.doorId());
    payload.put("distanceM", round(hit.distanceM()));
    payload.put("radiusM", radiusM);
    payload.put("inside", hit.inside());
    payload.put("xM", position.x());
    payload.put("yM", position.y());
    payload.put("positionZoneId", position.zoneId());
    payload.put("episodeStart", episodeStart.toString());
    payload.put("summary", summary);
    CreatedAlert created =
        alertService.createAlert(
            new AlertCreateCommand(
                kind.code()
                    + ":"
                    + tagCode
                    + ":"
                    + hit.zoneId()
                    + ":"
                    + episodeStart.getEpochSecond(),
                AlertType.EXIT_APPROACH,
                position.replay() ? Source.REPLAY : Source.AUTO,
                tagCode,
                position.emrPatientId(),
                wardCode,
                patient == null ? null : patient.roomName(),
                patient == null ? null : patient.bedNo(),
                patient == null ? null : patient.fallHighRisk(),
                null,
                position.measuredAt(),
                payload));
    if (!created.duplicated()) {
      log.info(
          "approach alert created kind={} alertId={} tag={} patient={} {}",
          kind.code(),
          created.alertId(),
          tagCode,
          position.emrPatientId(),
          summary);
    }
    return created;
  }

  /** 카드 문구. 예) 접근 "관계자 외 출입 금지 출입문 2.1 m 접근", 진입 "비상계단 진입" */
  static String summaryOf(Kind kind, RestrictedGeometry.Hit hit) {
    if (kind == Kind.ENTRY) {
      return hit.zoneLabel() + " 진입";
    }
    String where = hit.doorId() != null ? " 출입문 " : " ";
    return hit.zoneLabel() + where + String.format(Locale.ROOT, "%.1f", hit.distanceM()) + " m 접근";
  }

  private static double round(double v) {
    return Math.round(v * 100) / 100.0;
  }

  private EmrPatient lookup(String emrPatientId) {
    if (emrPatientId == null) {
      return null;
    }
    try {
      return emrPatientService.find(emrPatientId).orElse(null);
    } catch (RuntimeException e) {
      log.warn("EMR lookup failed for approach alert patient={}", emrPatientId, e);
      return null;
    }
  }
}
