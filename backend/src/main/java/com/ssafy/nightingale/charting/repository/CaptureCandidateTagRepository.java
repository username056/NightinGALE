package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.domain.CaptureCandidateTag;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CaptureCandidateTagRepository extends JpaRepository<CaptureCandidateTag, UUID> {

  List<CaptureCandidateTag> findByCaptureIdOrderByCandidateOrder(UUID captureId);

  @Modifying(flushAutomatically = true)
  @Query("delete from CaptureCandidateTag c where c.captureId = :captureId")
  void deleteByCaptureId(@Param("captureId") UUID captureId);
}
