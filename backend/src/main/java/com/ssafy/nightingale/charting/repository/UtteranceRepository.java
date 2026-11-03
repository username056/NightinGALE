package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.domain.Utterance;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UtteranceRepository extends JpaRepository<Utterance, UUID> {

  List<Utterance> findByCaptureIdOrderBySequence(UUID captureId);
}
