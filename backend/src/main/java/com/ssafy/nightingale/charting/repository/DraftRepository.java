package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.domain.Draft;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DraftRepository extends JpaRepository<Draft, UUID> {

  Optional<Draft> findByCaptureId(UUID captureId);
}
