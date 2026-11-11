package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.AudioAssetStatus;
import com.ssafy.nightingale.charting.domain.AudioAsset;
import java.time.Instant;
import java.util.Collection;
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

  /**
   * 접수에 쓰이지 않은 채 {@code before} 전에 만든 음성을 삭제 처리한다. 객체는 삭제 회수기가 지운다
   *
   * <ul>
   *   <li>대상: 앱이 업로드 뒤 녹음을 취소했거나(낙상 아님) 접수에 실패해 남은 음성, 업로드를 끝내지 못한 음성
   *   <li>보존 시간이 하루라 접수 직전 음성과 겹칠 일은 사실상 없다. 접수는 READY 만 받으므로 겹쳐도 그 접수가 409 로 끝난다
   * </ul>
   *
   * @return 삭제 처리한 행 수
   */
  @Transactional
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      update AudioAsset a
         set a.status = :deleted,
             a.deletedAt = :now,
             a.deletedBy = :deletedBy,
             a.updatedAt = :now
       where a.status in :unused
         and a.createdAt <= :before
         and not exists (select 1 from Capture c where c.audioAssetId = a.id)
      """)
  int markUnusedDeleted(
      @Param("unused") Collection<AudioAssetStatus> unused,
      @Param("before") Instant before,
      @Param("now") Instant now,
      @Param("deleted") AudioAssetStatus deleted,
      @Param("deletedBy") String deletedBy);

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
