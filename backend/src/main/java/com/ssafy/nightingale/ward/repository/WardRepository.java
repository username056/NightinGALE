package com.ssafy.nightingale.ward.repository;

import com.ssafy.nightingale.ward.domain.Ward;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WardRepository extends JpaRepository<Ward, UUID> {

  Optional<Ward> findByCode(String code);
}
