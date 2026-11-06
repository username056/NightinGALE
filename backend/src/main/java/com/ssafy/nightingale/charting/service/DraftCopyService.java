package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.domain.Draft;
import com.ssafy.nightingale.charting.dto.DraftCopyCompleteResponse;
import com.ssafy.nightingale.charting.repository.DraftRepository;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 자동 전송 실패가 확실한 초안의 수동 복사 완료를 멱등 기록한다. */
@Service
@RequiredArgsConstructor
public class DraftCopyService {

  private final DraftRepository draftRepository;

  @Transactional
  public DraftCopyCompleteResponse copied(UUID draftId, String copiedBy) {
    draftRepository.copyIfSendFailed(
        draftId, copiedBy, Instant.now(), DraftStatus.SEND_FAILED, DraftStatus.COPIED);
    Draft draft =
        draftRepository
            .findById(draftId)
            .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_FOUND));
    if (draft.getStatus() == DraftStatus.COPIED) {
      return new DraftCopyCompleteResponse(
          draft.getId(), draft.getStatus(), draft.getCopiedAt(), draft.getCopiedBy());
    }
    if (draft.getStatus() == DraftStatus.SENT) {
      throw new BusinessException(ErrorCode.CHARTING_DRAFT_ALREADY_SENT);
    }
    throw new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_COPYABLE);
  }
}
