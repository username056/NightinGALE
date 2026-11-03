package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.domain.CaptureCandidateTag;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CaptureCandidateTagRepository extends JpaRepository<CaptureCandidateTag, UUID> {

  List<CaptureCandidateTag> findByCaptureIdOrderByCandidateOrder(UUID captureId);
}
