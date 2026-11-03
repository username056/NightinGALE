package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.domain.Capture;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CaptureRepository extends JpaRepository<Capture, UUID> {

  Optional<Capture> findByStaffIdAndClientCaptureId(String staffId, UUID clientCaptureId);
}
