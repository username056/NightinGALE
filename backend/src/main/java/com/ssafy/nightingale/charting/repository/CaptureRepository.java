package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.domain.Capture;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CaptureRepository extends JpaRepository<Capture, UUID> {

  Optional<Capture> findByStaffIdAndClientCaptureId(String staffId, UUID clientCaptureId);

  /** 같은 음성이 이미 다른 접수에 연결됐는지. 최종 보장은 uk_capture_audio_asset 이고 이 조회는 빠른 409 용이다. */
  boolean existsByAudioAssetId(UUID audioAssetId);
}
