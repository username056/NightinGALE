package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.PatientMatchMethod;
import com.ssafy.nightingale.charting.PatientMatchStatus;
import com.ssafy.nightingale.charting.domain.Draft;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface DraftRepository extends JpaRepository<Draft, UUID> {

  Optional<Draft> findByCaptureId(UUID captureId);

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
