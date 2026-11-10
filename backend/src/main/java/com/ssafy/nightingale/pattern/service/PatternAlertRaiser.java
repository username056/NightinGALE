package com.ssafy.nightingale.pattern.service;

import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.pattern.dto.PatternAlertOutcome;
import com.ssafy.nightingale.pattern.dto.PatternFinding;
import com.ssafy.nightingale.pattern.dto.PatternLevel;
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
 * change 판정을 BEHAVIOR 경보로 올린다(BHV-02). 경보 저장·중복 방지·{@code safety.event.created} 전송은 경보 모듈의 {@link
 * AlertService#createAlert} 가 하고, 여기서는 경보 입력만 만든다. watch·recovered 는 경보가 아니라 카드 문구({@code
 * pattern.detected})로만 보인다.
 *
 * <p>같은 변화로 경보가 두 번 뜨지 않게 이벤트 ID 를 정한다. 경보 모듈은 같은 이벤트 ID 가 다시 오면 새로 만들지 않는다.
 *
 * <ul>
 *   <li>실제 판정: {@code behavior:{환자}:{항목}:{변화 시작일}}. 변화가 이어지는 동안 판정은 날마다 다시 나오지만 시작일이 같아 경보는 1건이다.
 *       회복 뒤 새 변화가 시작되면 시작일이 달라 새 경보가 뜬다. 카드의 "n일째"는 {@code pattern.detected} 로 날마다 바뀐다
 *   <li>개발용 입구로 넣은 판정: {@code behavior-replay:{판정 ID}}. 경보는 DB 에 남으므로 위 규칙이면 리허설 두 번째부터 배너가 뜨지 않는다.
 *       판정 ID 를 주지 않으면 넣을 때마다 새 경보, 같은 판정 ID 면 한 번만. 실제 판정과 접두어가 달라 서로 막지 않는다
 * </ul>
 *
 * <p>경보 저장이 실패해도 판정은 이미 메모리에 있고 카드 문구도 나갔으므로, 예외를 잡아 로그만 남기고 {@link PatternAlertOutcome#FAILED} 를
 * 돌려준다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PatternAlertRaiser {

  static final String EVENT_PREFIX = "behavior:";
  static final String REPLAY_EVENT_PREFIX = "behavior-replay:";

  private final AlertService alertService;

  /**
   * change 판정이면 BEHAVIOR 경보를 만든다.
   *
   * @param patient 판정을 받을 때 EMR 명단에서 찾은 환자. 병동·병실·침상·낙상 고위험을 발생 시점 값으로 채운다
   * @param receivedAt 서버가 판정을 받은 시각. 경보 발생 시각으로 쓴다(판정 날짜를 쓰면 웹이 뜨자마자 "응답 지연"으로 보인다)
   */
  public PatternAlertOutcome raise(PatternFinding finding, EmrPatient patient, Instant receivedAt) {
    if (finding.level() != PatternLevel.CHANGE) {
      return PatternAlertOutcome.NONE;
    }
    try {
      CreatedAlert created = alertService.createAlert(command(finding, patient, receivedAt));
      return created.duplicated() ? PatternAlertOutcome.DUPLICATE : PatternAlertOutcome.CREATED;
    } catch (RuntimeException e) {
      log.error(
          "behavior alert failed patient={} item={} finding={}",
          finding.emrPatientId(),
          finding.item(),
          finding.findingId(),
          e);
      return PatternAlertOutcome.FAILED;
    }
  }

  /** 경보 입력. 태그·감지 기기는 없다(판정은 환자 기준) */
  static AlertCreateCommand command(
      PatternFinding finding, EmrPatient patient, Instant receivedAt) {
    return new AlertCreateCommand(
        eventId(finding),
        AlertType.BEHAVIOR,
        finding.replay() ? Source.REPLAY : Source.AUTO,
        null,
        finding.emrPatientId(),
        patient.wardId(),
        patient.roomName(),
        patient.bedNo(),
        patient.fallHighRisk(),
        null,
        receivedAt,
        payload(finding));
  }

  static String eventId(PatternFinding finding) {
    if (finding.replay()) {
      return REPLAY_EVENT_PREFIX + finding.findingId();
    }
    return EVENT_PREFIX
        + finding.emrPatientId()
        + ":"
        + lower(finding.item())
        + ":"
        + finding.startedOn();
  }

  /**
   * 경보 payload. {@code pattern.detected} 와 같은 이름·값이고, {@code summary} 가 경보 배너의 근거 문구가 된다. 경보
   * payload 규칙대로 날짜는 ISO 글자, 단계·항목은 웹과 같은 소문자 글자로 넣는다.
   */
  static Map<String, Object> payload(PatternFinding finding) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("findingId", finding.findingId());
    payload.put("item", lower(finding.item()));
    payload.put("level", lower(finding.level()));
    payload.put("baseline", finding.baseline());
    payload.put("current", finding.current());
    payload.put("unit", finding.unit());
    payload.put("startedOn", finding.startedOn().toString());
    payload.put("days", finding.days());
    payload.put("quality", lower(finding.quality()));
    payload.put("judgedFor", finding.judgedFor().toString());
    payload.put("summary", finding.summary());
    return payload;
  }

  /** enum 의 JSON 값과 같은 소문자(gait_speed, change, ok) */
  private static String lower(Enum<?> value) {
    return value.name().toLowerCase(Locale.ROOT);
  }
}
