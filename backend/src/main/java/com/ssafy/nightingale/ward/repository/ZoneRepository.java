package com.ssafy.nightingale.ward.repository;

import com.ssafy.nightingale.ward.domain.Zone;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ZoneRepository extends JpaRepository<Zone, UUID> {

  List<Zone> findByLayoutVersionIdOrderBySeqAsc(UUID layoutVersionId);
}
