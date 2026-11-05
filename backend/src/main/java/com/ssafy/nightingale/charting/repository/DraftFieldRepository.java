package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.domain.DraftField;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DraftFieldRepository extends JpaRepository<DraftField, UUID> {

  List<DraftField> findByDraftId(UUID draftId);

  /** 목록 조회용. 초안 여러 건의 필드를 한 번에 조회 */
  List<DraftField> findByDraftIdIn(Collection<UUID> draftIds);
}
