package com.ssafy.nightingale.safety;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface AlertRepository extends JpaRepository<Alert, UUID> {

  Optional<Alert> findByEventId(String eventId);

  Page<Alert> findByWardId(UUID wardId, Pageable pageable);

  Page<Alert> findByWardIdAndEmrPatientId(UUID wardId, String emrPatientId, Pageable pageable);

  /** 미처리 목록용 병동·상태별 경보, 최신순 */
  List<Alert> findByWardIdAndStatusOrderByOccurredAtDescIdDesc(UUID wardId, AlertStatus status);

  List<Alert> findByWardIdAndStatusInOrderByOccurredAtDescIdDesc(
      UUID wardId, Collection<AlertStatus> statuses);

  /**
   * 현장 확인(ALM-04). OPEN 일 때만 결과·확인자·시각을 남기고 {@code target} 상태로 바꾼다
   *
   * <ul>
   *   <li>FALL: target CONFIRMED, closedAt null
   *   <li>NOT_FALL: target CLOSED, closedAt = 확인 시각. 같은 UPDATE 한 번이라 중간 상태가 없다
   *   <li>상태 조건부 갱신: 동시 확인 시 먼저 커밋한 쪽만 1행, 나머지 0행
   *   <li>벌크 갱신이라 {@code @Version} 자동 증가 없음 → version 직접 증가
   * </ul>
   *
   * @return 바뀐 행 수(0 또는 1)
   */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      update Alert a
         set a.status = :target,
             a.result = :result,
             a.confirmedBy = :staffId,
             a.confirmedAt = :now,
             a.closedAt = :closedAt,
             a.updatedAt = :now,
             a.version = a.version + 1
       where a.id = :alertId
         and a.status = :open
      """)
  int confirmIfOpen(
      @Param("alertId") UUID alertId,
      @Param("result") ConfirmResult result,
      @Param("staffId") String staffId,
      @Param("now") Instant now,
      @Param("closedAt") Instant closedAt,
      @Param("open") AlertStatus open,
      @Param("target") AlertStatus target);

  /** 낙상 후처리 초안 확정(FALL_FOLLOWUP)으로 FALL 확인 경보를 닫는다. 부르는 쪽 트랜잭션에 묶인다 */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      update Alert a
         set a.status = :closed,
             a.closedAt = :now,
             a.updatedAt = :now,
             a.version = a.version + 1
       where a.id = :alertId
         and a.status = :confirmed
         and a.result = :fall
         and (a.emrPatientId is null or a.emrPatientId = :patientId)
      """)
  int closeIfConfirmed(
      @Param("alertId") UUID alertId,
      @Param("patientId") String patientId,
      @Param("fall") ConfirmResult fall,
      @Param("now") Instant now,
      @Param("confirmed") AlertStatus confirmed,
      @Param("closed") AlertStatus closed);
}
