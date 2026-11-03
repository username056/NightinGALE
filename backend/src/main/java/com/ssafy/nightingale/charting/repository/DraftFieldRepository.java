package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.domain.DraftField;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DraftFieldRepository extends JpaRepository<DraftField, UUID> {

  List<DraftField> findByDraftId(UUID draftId);
}
