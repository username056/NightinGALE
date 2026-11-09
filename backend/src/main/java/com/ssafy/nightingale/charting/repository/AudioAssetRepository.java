package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.AudioAssetStatus;
import com.ssafy.nightingale.charting.domain.AudioAsset;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface AudioAssetRepository extends JpaRepository<AudioAsset, UUID> {

  Optional<AudioAsset> findByOwnerStaffIdAndClientUploadId(
      String ownerStaffId, UUID clientUploadId);

  List<AudioAsset>
      findByStatusAndObjectDeletedAtIsNullAndDeletedAtLessThanEqualOrderByDeletedAtAscIdAsc(
          AudioAssetStatus status, Instant deletedBefore, Pageable pageable);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update AudioAsset a set a.objectDeletedAt = :now, a.updatedAt = :now"
          + " where a.id = :id and a.status = :deleted and a.objectDeletedAt is null")
  int markObjectDeleted(
      @Param("id") UUID id, @Param("deleted") AudioAssetStatus deleted, @Param("now") Instant now);

  /**
   * 상태 전이. 현재 상태가 {@code from} 일 때만 바꿈
   *
   * <ul>
   *   <li>"아직 PENDING 인지" 판단과 저장을 한 문장에서 처리 → 동시 complete 가 READY 를 FAILED 로 덮어쓰지 못함
   *   <li>일괄 UPDATE 라 {@code @UpdateTimestamp} 미적용 → updatedAt 직접 지정
   *   <li>영속성 컨텍스트 우회 → 실행 뒤 비움(clearAutomatically). 다시 읽으면 DB 값
   * </ul>
   *
   * @param durationMs READY 로 바꿀 때 앱이 잰 길이. FAILED 면 null
   * @return 바뀐 행 수. 0 이면 다른 요청이 먼저 바꿈
   */
  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update AudioAsset a set a.status = :to, a.durationMs = :durationMs, a.updatedAt = :now"
          + " where a.id = :id and a.status = :from")
  int transition(
      @Param("id") UUID id,
      @Param("from") AudioAssetStatus from,
      @Param("to") AudioAssetStatus to,
      @Param("durationMs") Long durationMs,
      @Param("now") Instant now);
}
