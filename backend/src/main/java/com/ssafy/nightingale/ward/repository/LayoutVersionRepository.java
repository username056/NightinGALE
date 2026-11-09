package com.ssafy.nightingale.ward.repository;

import com.ssafy.nightingale.ward.domain.LayoutVersion;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LayoutVersionRepository extends JpaRepository<LayoutVersion, UUID> {

  Optional<LayoutVersion> findByWardIdAndActiveTrue(UUID wardId);

  List<LayoutVersion> findByActiveTrue();

  boolean existsByVersion(String version);
}
