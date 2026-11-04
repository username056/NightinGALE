package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.domain.AudioAsset;
import com.ssafy.nightingale.charting.dto.AudioUploadCreateRequest;
import com.ssafy.nightingale.charting.repository.AudioAssetRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 새 음성 자산 저장. {@link AudioAssetService} 만 부름
 *
 * <ul>
 *   <li>항상 새 트랜잭션(REQUIRES_NEW)으로 따로 커밋
 *   <li>같은 업로드 ID 동시 요청이면 uk_audio_asset_owner_client 충돌로 롤백 → 바깥 서비스가 트랜잭션 밖에서 다시 조회
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class AudioAssetWriter {

  /** 버킷 안 객체 키 앞부분. 뒤는 서버가 만든 UUID(직원 ID 등 식별 정보 없음) */
  static final String OBJECT_KEY_PREFIX = "recordings/";

  private final AudioAssetRepository audioAssetRepository;

  /**
   * UPLOAD_PENDING 자산 저장
   *
   * @throws org.springframework.dao.DataIntegrityViolationException 같은 업로드 ID 가 먼저 커밋됨
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public AudioAsset create(String staffId, AudioUploadCreateRequest request) {
    return audioAssetRepository.saveAndFlush(
        AudioAsset.pending(
            staffId,
            request.clientUploadId(),
            OBJECT_KEY_PREFIX + UUID.randomUUID(),
            request.mimeType(),
            request.sizeBytes(),
            request.checksum()));
  }
}
