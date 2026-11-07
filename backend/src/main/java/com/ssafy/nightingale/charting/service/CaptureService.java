package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.dto.CaptureCreateRequest;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * CHT-01 구술 접수. 같은 접수 재전송을 한 건으로 합친다.
 *
 * <ul>
 *   <li>같은 {@code staffId + clientCaptureId} 가 이미 있으면 새로 만들지 않고 기존 ID 를 돌려준다. 요청 내용이 달라도 기존 접수를
 *       돌려준다(본문 비교는 범위 밖)
 *   <li>재전송은 음성 검증보다 먼저 판정한다. 그래야 첫 요청으로 이미 "사용된" 음성을 다시 보내도 409 가 아니라 기존 ID 가 나간다
 *   <li>동시 요청이 유일성 충돌을 내면 저장 트랜잭션은 롤백되고, 여기서 다시 조회해 기존 ID 또는 409 로 바꾼다. DB 오류를 500 으로 내보내지 않는다
 * </ul>
 *
 * <p>이 클래스에는 {@code @Transactional} 을 붙이지 않는다. 붙이면 {@link CaptureWriteService} 가 실패한 뒤 같은 트랜잭션에서 다시
 * 조회할 수 없다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CaptureService {

  private final CaptureRepository captureRepository;
  private final CaptureWriteService writeService;

  /**
   * 접수하고 접수 ID 를 돌려준다. 새 접수든 재전송이든 같은 응답(202)이다.
   *
   * @param wardId 접수 간호사 병동(JWT). 재전송이면 처음 저장한 값 유지
   * @throws BusinessException {@link CaptureWriteService#create} 의 오류, 동시 요청이 같은 음성을 다른 키로 먼저 커밋했으면
   *     {@code CHARTING_AUDIO_ALREADY_USED}
   */
  public UUID accept(String staffId, String wardId, CaptureCreateRequest request) {
    Optional<UUID> existing = existingCaptureId(staffId, request.clientCaptureId());
    if (existing.isPresent()) {
      return existing.get();
    }
    try {
      return writeService.create(staffId, wardId, request);
    } catch (DataIntegrityViolationException conflict) {
      return recover(staffId, request, conflict);
    } catch (BusinessException exception) {
      return recoverAlreadyUsedAudio(staffId, request, exception);
    }
  }

  /**
   * 같은 키 재전송이 기존 접수 조회 직후 커밋되면 Writer 의 음성 사전 조회가 먼저 409 를 낼 수 있다. 그때도 같은 키가 생겼으면 재전송으로 처리하고, 다른 키가
   * 음성을 쓴 경우에는 원래 409 를 유지한다.
   */
  private UUID recoverAlreadyUsedAudio(
      String staffId, CaptureCreateRequest request, BusinessException exception) {
    if (exception.getErrorCode() != ErrorCode.CHARTING_AUDIO_ALREADY_USED) {
      throw exception;
    }
    return existingCaptureId(staffId, request.clientCaptureId()).orElseThrow(() -> exception);
  }

  /**
   * 유일성 충돌 뒤 판정. 키 충돌인지 먼저 본다. 같은 요청 둘이 겹치면 PostgreSQL 이 음성 유일성(uk_capture_audio_asset)을 먼저 보고할 수도
   * 있어서 제약 이름으로 가르지 않는다.
   */
  private UUID recover(
      String staffId, CaptureCreateRequest request, DataIntegrityViolationException conflict) {
    Optional<UUID> existing = existingCaptureId(staffId, request.clientCaptureId());
    if (existing.isPresent()) {
      log.info(
          "capture retransmission raced, returning existing staffId={} clientCaptureId={}",
          staffId,
          request.clientCaptureId());
      return existing.get();
    }
    if (captureRepository.existsByAudioAssetId(request.audio().audioAssetId())) {
      throw new BusinessException(ErrorCode.CHARTING_AUDIO_ALREADY_USED);
    }
    throw conflict;
  }

  private Optional<UUID> existingCaptureId(String staffId, UUID clientCaptureId) {
    return captureRepository
        .findByStaffIdAndClientCaptureId(staffId, clientCaptureId)
        .map(Capture::getId);
  }
}
