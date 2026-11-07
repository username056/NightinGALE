package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.PatientMatchMethod;
import com.ssafy.nightingale.charting.PatientMatchStatus;
import com.ssafy.nightingale.charting.domain.Draft;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface DraftRepository extends JpaRepository<Draft, UUID> {

  Optional<Draft> findByCaptureId(UUID captureId);

  /** 미처리 목록: 접수 병동 기준 초안(환자 미정 초안용). 최신순 */
  @Query(
      """
      select new com.ssafy.nightingale.charting.repository.PendingDraftRow(
             d.id, d.captureId, d.emrPatientId, c.staffId, d.createdAt, d.confirmedAt)
        from Draft d
        join Capture c on c.id = d.captureId
       where c.wardId = :wardId
         and d.status = :status
         and d.patientMatchStatus = :matchStatus
       order by d.createdAt desc, d.id
      """)
  List<PendingDraftRow> findPendingByCaptureWard(
      @Param("wardId") String wardId,
      @Param("status") DraftStatus status,
      @Param("matchStatus") PatientMatchStatus matchStatus);

  /** 미처리 목록: 지정 환자 기준 초안(병동 입원 환자). 최신순. {@code patientIds} 는 비어 있지 않아야 함 */
  @Query(
      """
      select new com.ssafy.nightingale.charting.repository.PendingDraftRow(
             d.id, d.captureId, d.emrPatientId, c.staffId, d.createdAt, d.confirmedAt)
        from Draft d
        join Capture c on c.id = d.captureId
       where d.emrPatientId in :patientIds
         and d.status = :status
         and d.patientMatchStatus = :matchStatus
       order by d.createdAt desc, d.id
      """)
  List<PendingDraftRow> findPendingByPatients(
      @Param("patientIds") Collection<String> patientIds,
      @Param("status") DraftStatus status,
      @Param("matchStatus") PatientMatchStatus matchStatus);

  /**
   * 환자·기간 기준 초안 목록
   *
   * <ul>
   *   <li>현재 지정 환자({@code emr_patient_id}) 기준. 최초 자동 매칭 환자 아님
   *   <li>기간은 Capture 시각 반열린 구간 [from, to)
   *   <li>정렬: Capture 시각 최신순, 같으면 draftId
   * </ul>
   */
  @Query(
      """
      select new com.ssafy.nightingale.charting.repository.PatientDraftRow(
             d.id, d.captureId, d.version, d.status, d.confirmedAt, c.templateType, c.capturedAt)
        from Draft d
        join Capture c on c.id = d.captureId
       where d.emrPatientId = :patientId
         and d.patientMatchStatus = :matchStatus
         and d.status in :statuses
         and c.capturedAt >= :from
         and c.capturedAt < :to
       order by c.capturedAt desc, d.id
      """)
  List<PatientDraftRow> findPatientDrafts(
      @Param("patientId") String patientId,
      @Param("matchStatus") PatientMatchStatus matchStatus,
      @Param("statuses") Collection<DraftStatus> statuses,
      @Param("from") Instant from,
      @Param("to") Instant to);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      update Draft d
         set d.status = :confirmed,
             d.confirmedBy = :staffId,
             d.confirmedAt = :now,
             d.updatedAt = :now,
             d.version = d.version + 1
       where d.id = :draftId
         and d.status = :draft
         and d.version = :expectedVersion
         and d.patientMatchStatus = :matched
      """)
  int confirmIfDraft(
      @Param("draftId") UUID draftId,
      @Param("expectedVersion") int expectedVersion,
      @Param("staffId") String staffId,
      @Param("now") Instant now,
      @Param("draft") DraftStatus draft,
      @Param("confirmed") DraftStatus confirmed,
      @Param("matched") PatientMatchStatus matched);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      update Draft d
         set d.status = :copied,
             d.copiedBy = :staffId,
             d.copiedAt = :now,
             d.updatedAt = :now,
             d.version = d.version + 1
       where d.id = :draftId
         and d.status = :sendFailed
      """)
  int copyIfSendFailed(
      @Param("draftId") UUID draftId,
      @Param("staffId") String staffId,
      @Param("now") Instant now,
      @Param("sendFailed") DraftStatus sendFailed,
      @Param("copied") DraftStatus copied);

  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      update Draft d
         set d.emrPatientId = :patientId,
             d.patientMatchStatus = :matchStatus,
             d.patientMatchMethod = :matchMethod,
             d.patientMatchReason = :reason,
             d.updatedAt = :now,
             d.version = d.version + 1
       where d.id = :draftId
         and d.status = :status
         and d.version = :expectedVersion
      """)
  int assignPatientIfEditable(
      @Param("draftId") UUID draftId,
      @Param("expectedVersion") int expectedVersion,
      @Param("patientId") String patientId,
      @Param("matchStatus") PatientMatchStatus matchStatus,
      @Param("matchMethod") PatientMatchMethod matchMethod,
      @Param("reason") String reason,
      @Param("status") DraftStatus status,
      @Param("now") Instant now);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      update Draft d
         set d.updatedAt = :now,
             d.version = d.version + 1
       where d.id = :draftId
         and d.status = :status
         and d.version = :expectedVersion
      """)
  int bumpVersionIfEditable(
      @Param("draftId") UUID draftId,
      @Param("expectedVersion") int expectedVersion,
      @Param("status") DraftStatus status,
      @Param("now") Instant now);
}
