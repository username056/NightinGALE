package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.domain.DraftFieldEvidence;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DraftFieldEvidenceRepository extends JpaRepository<DraftFieldEvidence, UUID> {

  List<DraftFieldEvidence> findByDraftFieldId(UUID draftFieldId);

  List<DraftFieldEvidence> findByDraftFieldIdIn(Collection<UUID> draftFieldIds);
}
