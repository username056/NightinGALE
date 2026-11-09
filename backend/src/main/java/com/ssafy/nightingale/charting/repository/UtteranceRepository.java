package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.domain.Utterance;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UtteranceRepository extends JpaRepository<Utterance, UUID> {

  List<Utterance> findByCaptureIdOrderBySequence(UUID captureId);

  @Modifying(flushAutomatically = true)
  @Query("delete from Utterance u where u.captureId = :captureId")
  void deleteByCaptureId(@Param("captureId") UUID captureId);
}
