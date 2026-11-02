package com.ssafy.nightingale.patient.repository;

import com.ssafy.nightingale.patient.domain.PatientLink;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PatientLinkRepository extends JpaRepository<PatientLink, UUID> {

  /** {@code at} 시각에 그 태그에 연결돼 있던 기록. 연결 기간이 겹치지 않으면 0~1건 */
  @Query(
      """
      select l from PatientLink l
       where l.deviceId = :deviceId
         and l.linkedAt <= :at
         and (l.unlinkedAt is null or l.unlinkedAt > :at)
       order by l.linkedAt desc
      """)
  List<PatientLink> findLinkedAt(@Param("deviceId") UUID deviceId, @Param("at") Instant at);
}
