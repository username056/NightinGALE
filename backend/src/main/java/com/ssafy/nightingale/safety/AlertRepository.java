package com.ssafy.nightingale.safety;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface AlertRepository extends JpaRepository<Alert, UUID> {

  Optional<Alert> findByEventId(String eventId);
}
