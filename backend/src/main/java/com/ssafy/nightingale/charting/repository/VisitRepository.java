package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.domain.Visit;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

public interface VisitRepository extends JpaRepository<Visit, UUID> {

  /** 종료와 자동 종료가 겹치지 않게 잠가서 읽는다 */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select v from Visit v where v.id = :id")
  Optional<Visit> lockById(@Param("id") UUID id);

  /** 같은 간호사·환자의 열린 방문 */
  @Query(
      """
      select v from Visit v
       where v.staffId = :staffId
         and v.emrPatientId = :patientId
         and v.endedAt is null
      """)
  Optional<Visit> findOpen(@Param("staffId") String staffId, @Param("patientId") String patientId);

  /** 환자를 모르는 방문 중 같은 간호사·태그의 열린 방문 */
  @Query(
      """
      select v from Visit v
       where v.staffId = :staffId
         and v.tagId = :tagId
         and v.emrPatientId is null
         and v.endedAt is null
      """)
  Optional<Visit> findOpenUnlinked(@Param("staffId") String staffId, @Param("tagId") String tagId);

  /**
   * 자동 종료 대상. 오래된 것부터 잠그되 다른 요청이 잡고 있는 행은 건너뛴다(SKIP LOCKED)
   *
   * <p>스케줄러는 위치 판단(1초) 등과 스레드 하나를 같이 쓰므로 행 잠금을 기다리면 다른 주기 작업까지 밀린다. 건너뛴 방문은 다음 확인에서 닫히거나, 그 사이 종료
   * 요청으로 이미 닫혀 있다
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
  @Query(
      """
      select v from Visit v
       where v.endedAt is null
         and v.startedAt < :before
       order by v.startedAt, v.id
      """)
  List<Visit> lockOpenStartedBefore(@Param("before") Instant before);

  /**
   * 이 방문({@code visitId}) 말고 그 대상(환자 또는 태그)에 {@code after} 뒤 {@code before} 전에 시작한 방문이 있는지. 낙상 뒤 처음
   * 온 방문을 가릴 때 쓴다. 환자·태그가 null 이면 그 조건은 맞지 않는 것으로 본다
   */
  @Query(
      """
      select case when count(v) > 0 then true else false end from Visit v
       where v.id <> :visitId
         and v.startedAt > :after
         and v.startedAt < :before
         and (v.emrPatientId = :patientId or v.tagId = :tagId)
      """)
  boolean existsOtherStartedBetween(
      @Param("visitId") UUID visitId,
      @Param("patientId") String patientId,
      @Param("tagId") String tagId,
      @Param("after") Instant after,
      @Param("before") Instant before);

  /**
   * 이 간호사가 {@code from}~{@code until} 사이에 그 환자 곁에 있었던 방문. 최근 시작 순
   *
   * <ul>
   *   <li>상한은 서버가 방문을 받은 시각({@code createdAt})으로 본다. 폰 시계가 앞서 있어도 방금 연 방문이 빠지지 않게
   *   <li>하한({@code from})은 경보 발생(태그 시계)과 방문 종료(폰 시계)를 비교하므로 부르는 쪽이 여유를 둔다
   * </ul>
   */
  @Query(
      """
      select v.id from Visit v
       where v.staffId = :staffId
         and v.emrPatientId = :patientId
         and v.createdAt <= :until
         and (v.endedAt is null or v.endedAt >= :from)
       order by v.startedAt desc
      """)
  List<UUID> findOverlapping(
      @Param("staffId") String staffId,
      @Param("patientId") String patientId,
      @Param("from") Instant from,
      @Param("until") Instant until);

  /** 병동의 환자별 마지막 방문(스냅샷 lastVisits) */
  @Query(
      value =
          """
          select distinct on (emr_patient_id) *
            from visit
           where ward_id = :wardId
             and emr_patient_id is not null
           order by emr_patient_id, started_at desc
          """,
      nativeQuery = true)
  List<Visit> findLastPerPatientInWard(@Param("wardId") String wardId);
}
