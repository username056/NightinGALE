package com.ssafy.nightingale.safety;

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
   * 경보가 있는지
   *
   * <ul>
   *   <li>차팅 낙상 후처리 접수(CHT-01)가 대상 경보를 확인할 때 씀
   *   <li>상태(열림·종료)는 보지 않음
   * </ul>
   */
  boolean exists(UUID alertId);

  /**
   * 현장 확인(ALM-04)
   *
   * <ul>
   *   <li>OPEN → CONFIRMED, 결과·확인자·시각 저장
   *   <li>같은 결과 재확인: 처음 기록 그대로 반환, 알림 다시 안 보냄
   *   <li>커밋 후 경보 병동으로 {@code safety.event.updated}
   * </ul>
   *
   * @throws com.ssafy.nightingale.global.exception.BusinessException 없는 경보면 {@code
   *     ALERT_NOT_FOUND}, 다른 결과로 이미 확인했거나 닫힌 경보면 {@code ALERT_NOT_OPEN}
   */
  ConfirmedAlert confirm(UUID alertId, ConfirmResult result, String staffId);

  Optional<AlertView> find(UUID alertId);

  CloseOutcome closeForFollowup(UUID alertId, String draftPatientId);
}
