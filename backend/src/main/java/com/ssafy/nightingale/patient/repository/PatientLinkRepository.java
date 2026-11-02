package com.ssafy.nightingale.patient.repository;

import com.ssafy.nightingale.patient.domain.PatientLink;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PatientLinkRepository extends JpaRepository<PatientLink, UUID> {

  /** 태그의 지금 연결. 태그 하나에 활성 연결은 하나뿐이다(부분 유일 인덱스) */
  Optional<PatientLink> findByDeviceIdAndUnlinkedAtIsNull(UUID deviceId);

  List<PatientLink> findByDeviceIdInAndUnlinkedAtIsNull(Collection<UUID> deviceIds);

  /** 환자의 지금 연결 중 가장 최근 것. 환자 한 명의 활성 태그 수는 아직 제한하지 않는다(ERD D11) */
  Optional<PatientLink> findFirstByEmrPatientIdAndUnlinkedAtIsNullOrderByLinkedAtDesc(
      String emrPatientId);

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
