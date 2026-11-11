package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.TemplateType;
import com.ssafy.nightingale.charting.domain.Capture;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CaptureRepository extends JpaRepository<Capture, UUID> {

  Optional<Capture> findByStaffIdAndClientCaptureId(String staffId, UUID clientCaptureId);

  /** 같은 음성이 이미 다른 접수에 연결됐는지. 최종 보장은 uk_capture_audio_asset 이고 이 조회는 빠른 409 용이다. */
  boolean existsByAudioAssetId(UUID audioAssetId);

  /** 이 경보에 이미 붙은 접수가 있는지. 낙상 후속 기록은 경보당 하나만 붙인다 */
  boolean existsByAlertIdAndTemplateType(UUID alertId, TemplateType templateType);

  /** 경보에 붙은 후속 접수. 오경보로 닫힐 때 지운다 */
  List<Capture> findByAlertIdAndTemplateType(UUID alertId, TemplateType templateType);

  /** 초안 없는 접수를 지운다. 이미 지워졌으면 0 */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from Capture c where c.id = :id")
  int deleteCapture(@Param("id") UUID id);
}
