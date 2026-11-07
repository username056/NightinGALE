package com.ssafy.nightingale.charting.send;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.dto.DraftResendResponse;
import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * SEND_UNKNOWN 초안 다시 보내기(간호사 요청)
 *
 * <ul>
 *   <li>같은 externalId 로 다시 보냄 → EMR 에 이미 있으면 처음 기록(200), 없으면 새로 저장(201). 어느 쪽이든 중복 없음
 *   <li>요청 스레드는 DB 에 대기 요청만 남김. HTTP 는 커밋 뒤 worker 가 부르고, 큐에 못 들어가면 회수가 요청 시각으로 찾음
 *   <li>요청 1번에 HTTP 1번 더(상한 무시). 대기 요청이 이미 있으면 새로 만들지 않고 그 요청을 돌려줌
 *   <li>SEND_FAILED 는 대상 아님: 수동 복사가 열린 상태라 간호사가 붙여 넣는 중에 보내면 EMR 에 두 번 들어갈 수 있음
 * </ul>
 */
@Service
public class DraftResendService {

  private final DraftSendStore store;
  private final ApplicationEventPublisher events;
  private final boolean sendEnabled;

  DraftResendService(
      DraftSendStore store, ApplicationEventPublisher events, NightingaleProperties props) {
    this.store = store;
    this.events = events;
    this.sendEnabled = props.emr().send().enabled();
  }

  @Transactional
  public DraftResendResponse request(UUID draftId, String staffId) {
    if (!sendEnabled) {
      throw new BusinessException(ErrorCode.CHARTING_DRAFT_SEND_DISABLED);
    }
    // - 요청 UPDATE 가 no-op 인 뒤 다시 읽기 전에 worker 가 SENDING → SEND_UNKNOWN 으로 끝낼 수 있음
    // - 그때는 요청 없는 SEND_UNKNOWN 이 보이므로 한 번 더 요청(두 번째도 놓치면 보내는 중으로 응답)
    for (int round = 0; round < 2; round++) {
      boolean requested = store.requestResend(draftId, staffId);
      DraftSendStore.ResendState state =
          store
              .resendState(draftId)
              .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_FOUND));
      if (state.status() == DraftStatus.SEND_UNKNOWN && state.requestedAt() != null) {
        if (requested) {
          events.publishEvent(new DraftResendRequestedEvent(draftId));
        }
        return new DraftResendResponse(
            draftId, state.status(), state.requestedAt(), state.requestedBy());
      }
      if (state.status() != DraftStatus.SEND_UNKNOWN) {
        throw rejected(state.status());
      }
    }
    throw new BusinessException(ErrorCode.CHARTING_DRAFT_SENDING);
  }

  private static BusinessException rejected(DraftStatus status) {
    return switch (status) {
      case SENT -> new BusinessException(ErrorCode.CHARTING_DRAFT_ALREADY_SENT);
      case SENDING -> new BusinessException(ErrorCode.CHARTING_DRAFT_SENDING);
      default -> new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_RESENDABLE);
    };
  }
}
