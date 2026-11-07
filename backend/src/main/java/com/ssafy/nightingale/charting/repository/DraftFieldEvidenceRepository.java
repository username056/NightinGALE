package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.domain.DraftFieldEvidence;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DraftFieldEvidenceRepository extends JpaRepository<DraftFieldEvidence, UUID> {

  List<DraftFieldEvidence> findByDraftFieldId(UUID draftFieldId);

  List<DraftFieldEvidence> findByDraftFieldIdIn(Collection<UUID> draftFieldIds);

  @Modifying(flushAutomatically = true)
  @Query("delete from DraftFieldEvidence e where e.draftFieldId in :ids")
  void deleteByDraftFieldIdIn(@Param("ids") Collection<UUID> draftFieldIds);
}
