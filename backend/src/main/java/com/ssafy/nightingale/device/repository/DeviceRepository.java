package com.ssafy.nightingale.device.repository;

import com.ssafy.nightingale.device.domain.Device;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DeviceRepository extends JpaRepository<Device, UUID> {

  Optional<Device> findByCode(String code);

  boolean existsByCode(String code);

  List<Device> findByWardIdOrderByKindAscCodeAsc(UUID wardId);

  /**
   * 마지막 수신 시각·배터리 갱신. {@code staleBefore} 보다 오래됐을 때만 쓴다(같은 행에 쓰기가 몰리지 않게).
   *
   * @return 갱신한 행 수. 아직 갱신할 때가 아니면 0
   */
  @Modifying(clearAutomatically = true)
  @Query(
      """
      update Device d
         set d.lastSeenAt = :seenAt,
             d.batteryPct = coalesce(:batteryPct, d.batteryPct)
       where d.id = :id
         and (d.lastSeenAt is null or d.lastSeenAt < :staleBefore)
      """)
  int touch(
      @Param("id") UUID id,
      @Param("seenAt") Instant seenAt,
      @Param("batteryPct") Integer batteryPct,
      @Param("staleBefore") Instant staleBefore);
}
