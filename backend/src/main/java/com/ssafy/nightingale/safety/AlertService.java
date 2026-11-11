package com.ssafy.nightingale.safety;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 경보 생성 입구
 *
 * <ul>
 *   <li>낙상 백엔드·백엔드 1(패턴 변화)이 같은 서버 안에서 직접 호출(HTTP 아님)
 *   <li>새 경보 저장 시 경보가 난 병동으로 {@code safety.event.created} 송신
 * </ul>
 */
public interface AlertService {

  /**
   * 경보 생성
   *
   * <ul>
   *   <li>같은 eventId 가 이미 있으면 새로 안 만들고 기존 경보 반환
   *   <li>생성 직후 상태 OPEN
   *   <li>부르는 쪽 트랜잭션과 따로 커밋
   *   <li>모르는 병동 코드면 병동 없이 저장
   * </ul>
   */
  CreatedAlert createAlert(AlertCreateCommand command);

  /**
   * 열린 경보의 payload 통째로 교체
   *
   * <ul>
   *   <li>낙상 반복 경보 묶기(ERD FL-12)용
   *   <li>묶는 계산(최고 점수, 횟수 증가 등)은 부르는 쪽이 끝내고 결과만 넘김
   * </ul>
   *
   * @throws com.ssafy.nightingale.global.exception.BusinessException 없는 경보면 {@code
   *     ALERT_NOT_FOUND}, 열린 경보가 아니면 {@code ALERT_NOT_OPEN}
   */
  void updatePayload(UUID alertId, Map<String, Object> payload);

  /**
   * 현장 확인(ALM-04)
   *
   * <ul>
   *   <li>FALL: OPEN → CONFIRMED, 결과·확인자·시각 저장
   *   <li>NOT_FALL·CHECKED: OPEN → CLOSED 를 UPDATE 한 번으로. 결과·확인자·시각과 closedAt(= 확인 시각) 저장
   *   <li>경보 종류에 맞지 않는 결과(낙상 계열에 CHECKED, 위험 구역 접근에 FALL·NOT_FALL): 409 ALERT_RESULT_NOT_ALLOWED
   *   <li>같은 결과 재확인: 상태(CONFIRMED·CLOSED)와 상관없이 처음 기록 그대로 반환, 알림 다시 안 보냄
   *   <li>커밋 후 경보 병동으로 {@code safety.event.updated} 한 번
   * </ul>
   *
   * @throws com.ssafy.nightingale.global.exception.BusinessException 없는 경보면 {@code
   *     ALERT_NOT_FOUND}, 다른 결과로 이미 확인했거나 결과 없이 닫힌 경보면 {@code ALERT_NOT_OPEN}
   */
  ConfirmedAlert confirm(UUID alertId, ConfirmResult result, String staffId);

  Optional<AlertView> find(UUID alertId);

  /**
   * 방문이 시작되면 그 환자 경보에 반영한다(VIS-01). 부르는 쪽(방문 저장) 트랜잭션에 묶이고, 바뀐 경보마다 커밋 뒤 {@code
   * safety.event.updated}
   *
   * <ul>
   *   <li>첫 도착: 닫히지 않았고 아직 아무도 도착하지 않은 경보에 이 간호사와 서버 시각을 남긴다. 이미 도착이 있으면 그대로
   *   <li>현장 확인 근거: 이 간호사가 방금(2분 안) 방문 기록 없이 확인한 경보에 이 방문을 잇는다. 앱은 30 cm 에 10초 머문 뒤에야 방문을 열어, 도착 직후
   *       바로 누른 확인이 방문보다 먼저 저장될 수 있다
   *   <li>대상 경보를 최신순으로 잠근 뒤 판단한다. 동시에 닫힌(NOT_FALL) 경보에는 도착을 남기지 않는다
   * </ul>
   */
  void onVisitStarted(String emrPatientId, String staffId, UUID visitId);

  /** 낙상 후속 기록 접수 전에 경보 행을 잠근다. 부르는 쪽(접수 저장) 트랜잭션에 묶인다. 같은 경보에 동시에 들어온 접수는 먼저 커밋한 쪽 뒤에 판단한다 */
  Optional<AlertView> lockForFollowup(UUID alertId);

  /**
   * 대시보드에서 낙상 후속 기록 초안을 확정할 때 낙상 경보를 FALL 로 닫는다(부르는 쪽 트랜잭션에 묶임)
   *
   * <ul>
   *   <li>확인자·확인 시각이 비어 있으면 구술한 간호사({@code followupStaffId})와 구술 시각({@code followupAt})으로 채운다
   *   <li>현장 확인 근거가 없으면 그 간호사의 경보 뒤 방문을 찾아 잇는다
   * </ul>
   */
  CloseOutcome closeForFollowup(
      UUID alertId, String draftPatientId, String followupStaffId, Instant followupAt);
}
