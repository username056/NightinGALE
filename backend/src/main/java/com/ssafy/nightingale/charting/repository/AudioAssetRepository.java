package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.domain.AudioAsset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AudioAssetRepository extends JpaRepository<AudioAsset, UUID> {

  Optional<AudioAsset> findByOwnerStaffIdAndClientUploadId(
      String ownerStaffId, UUID clientUploadId);
}
