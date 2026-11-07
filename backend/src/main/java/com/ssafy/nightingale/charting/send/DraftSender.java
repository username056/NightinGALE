package com.ssafy.nightingale.charting.send;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.emr.client.EmrNursingRecord;
import com.ssafy.nightingale.emr.client.EmrNursingRecordClient;
import com.ssafy.nightingale.emr.client.NursingRecordSendError;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Certainty;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Failure;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Saved;
import java.time.Duration;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 본문 → 선점 → HTTP → 결과 반영. worker 스레드에서 실행
 *
 * <ul>
 *   <li>본문은 선점 전에 만듦. 본문 생성 실패는 {@code prepare_attempt} 로 따로 세고 간격을 늘려 재시도. 상한에 닿으면 확실한 건
 *       SEND_FAILED, 이전 HTTP 결과가 불명인 건 SEND_UNKNOWN 으로 종료. 따라서 {@code send_attempt} 는 실제 HTTP 호출
 *       횟수만 셈
 *   <li>선점은 HTTP 직전 조건부 UPDATE. 받은 {@code send_attempt} 가 이번 시도의 번호. 실패·재시도 반영은 그 번호가 아직 최신일 때만(오래된
 *       결과가 최신 시도를 덮지 못함)
 *   <li>저장 확인({@code Saved})은 attempt 와 상관없이 SENDING·SEND_UNKNOWN 을 SENT 로 해소
 *   <li>받은 recordId 가 다른 초안 것이면 재시도 없이 SEND_UNKNOWN 종료(재전송해도 같은 recordId 라 반복될 뿐)
 *   <li>재시도하지 않는 실패: 불명 이력이 없으면 SEND_FAILED(수동 복사 허용), 있으면 SEND_UNKNOWN
 *   <li>재시도할 실패: 상한 전이면 next_send_at 을 정해 SENDING 유지, 상한이면 MAX_ATTEMPTS 로 종료. 연결 거부·DNS 실패도 미저장
 *       확실이라 여기로 옴
 *   <li>다시 보내기(MANUAL): 상한 없이 HTTP 1번 더. 본문 생성 실패면 대기 요청만 지우고 SEND_UNKNOWN 유지
 *   <li>SEND_UNKNOWN 이 되면 같은 트랜잭션에서 {@link DraftSendUnknownEvent}
 * </ul>
 */
@Slf4j
@Component
class DraftSender {

  private final DraftSendStore store;
  private final DraftSendPayloadReader payloadReader;
  private final EmrNursingRecordClient client;
  private final ApplicationEventPublisher events;
  private final DraftSendMetrics metrics;
  private final TransactionTemplate transaction;
  private final NightingaleProperties.Send settings;

  DraftSender(
      DraftSendStore store,
      DraftSendPayloadReader payloadReader,
      EmrNursingRecordClient client,
      ApplicationEventPublisher events,
      DraftSendMetrics metrics,
      PlatformTransactionManager transactionManager,
      NightingaleProperties props) {
    this.store = store;
    this.payloadReader = payloadReader;
    this.client = client;
    this.events = events;
    this.metrics = metrics;
    this.transaction = new TransactionTemplate(transactionManager);
    this.settings = props.emr().send();
  }

  /** 작업 하나. 본문 생성 실패면 반영, 본문을 만들었으면 선점 뒤 전송 */
  void send(SendTask task) {
    Optional<EmrNursingRecord> record;
    try {
      record = payloadReader.read(task.draftId());
    } catch (RuntimeException e) {
      handlePreparationFailure(task, e);
      return;
    }
    if (record.isEmpty()) {
      log.warn("EMR send skipped, draft no longer exists draftId={}", task.draftId());
      return;
    }
    OptionalInt claimed = claim(task);
    if (claimed.isEmpty()) {
      log.debug("EMR send not claimed draftId={} kind={}", task.draftId(), task.kind());
      return;
    }
    int attempt = claimed.getAsInt();
    if (task.kind() == SendTask.Kind.MANUAL) {
      log.info("EMR resend requested by a nurse draftId={} attempt={}", task.draftId(), attempt);
    }
    if (task.kind() == SendTask.Kind.STALE) {
      metrics.result("stale", null);
      log.warn(
          "EMR send lease expired, resending with the same externalId draftId={} attempt={}",
          task.draftId(),
          attempt);
    }
    apply(task.draftId(), attempt, call(record.get()));
  }

  private void handlePreparationFailure(SendTask task, RuntimeException cause) {
    String error = NursingRecordSendError.PAYLOAD_UNAVAILABLE.name();
    if (task.kind() == SendTask.Kind.MANUAL) {
      // - 다시 보내기는 자동 재시도 없음 → 대기 요청만 지우고 SEND_UNKNOWN 유지, 간호사가 다시 누를 수 있음
      if (store.abandonResend(task.draftId(), error)) {
        metrics.result("payload_failed", error);
        log.warn("EMR resend dropped, payload unavailable draftId={}", task.draftId(), cause);
      }
      return;
    }
    Optional<DraftSendStore.PreparationFailure> result =
        transaction.execute(
            tx -> {
              Optional<DraftSendStore.PreparationFailure> recorded =
                  store.recordPreparationFailure(
                      task,
                      settings.maxPrepareAttempts(),
                      settings.prepareRetryDelay(),
                      settings.lease());
              recorded
                  .filter(r -> r.status() == DraftStatus.SEND_UNKNOWN)
                  .ifPresent(
                      r ->
                          events.publishEvent(
                              new DraftSendUnknownEvent(
                                  task.draftId(), task.readAttempt(), error)));
              return recorded;
            });
    if (result == null || result.isEmpty()) {
      log.debug(
          "EMR payload failure ignored, draft is no longer due draftId={} kind={}",
          task.draftId(),
          task.kind());
      return;
    }
    // - DB 에 반영된 실패만 셈(다른 worker 가 이미 처리한 no-op 은 빼고)
    metrics.result("payload_failed", error);

    DraftSendStore.PreparationFailure failure = result.get();
    if (failure.finished()) {
      logFinished(task.draftId(), task.readAttempt(), error, failure.status());
      log.error(
          "EMR payload preparation reached its limit draftId={} kind={} prepareAttempt={}",
          task.draftId(),
          task.kind(),
          failure.attempt(),
          cause);
      return;
    }

    Duration delay = settings.prepareRetryDelay().multipliedBy(failure.attempt());
    log.warn(
        "EMR payload preparation failed; retry scheduled draftId={} kind={} prepareAttempt={} in={}",
        task.draftId(),
        task.kind(),
        failure.attempt(),
        delay,
        cause);
  }

  private OptionalInt claim(SendTask task) {
    return switch (task.kind()) {
      case INITIAL -> store.claimInitial(task.draftId(), settings.maxAttempts());
      case RETRY -> store.claimRetry(task.draftId(), task.readAttempt(), settings.maxAttempts());
      case STALE ->
          store.claimStale(
              task.draftId(), task.readAttempt(), settings.maxAttempts(), settings.lease());
      case MANUAL -> store.claimManual(task.draftId());
    };
  }

  private NursingRecordSendResult call(EmrNursingRecord record) {
    try {
      NursingRecordSendResult result = client.send(record);
      return result != null
          ? result
          : new Failure(NursingRecordSendError.INVALID_RESPONSE, Certainty.UNKNOWN, true);
    } catch (RuntimeException e) {
      log.error(
          "EMR client threw instead of returning a result externalId={}", record.externalId(), e);
      return new Failure(NursingRecordSendError.UNEXPECTED, Certainty.UNKNOWN, true);
    }
  }

  /** {@code attempt} 번째 시도의 결과 반영 */
  void apply(UUID draftId, int attempt, NursingRecordSendResult result) {
    switch (result) {
      case Saved saved -> applySaved(draftId, attempt, saved);
      case Failure failure -> applyFailure(draftId, attempt, failure);
    }
  }

  private void applySaved(UUID draftId, int attempt, Saved saved) {
    try {
      if (store.markSent(draftId, saved.recordId())) {
        metrics.result("sent", null);
        log.info(
            "EMR nursing record saved draftId={} attempt={} recordId={}",
            draftId,
            attempt,
            saved.recordId());
      } else {
        log.debug("EMR saved result ignored, draft already finished draftId={}", draftId);
      }
    } catch (DuplicateKeyException e) {
      // - 다른 초안이 이미 이 recordId 로 끝남 → EMR 응답을 믿을 수 없어 저장 여부 불명
      // - 같은 externalId 로 다시 보내도 같은 recordId 가 와서 반복될 뿐 → 회수·상한에 맡기지 않고 바로 종료
      log.error(
          "EMR recordId already belongs to another draft draftId={} attempt={} recordId={}",
          draftId,
          attempt,
          saved.recordId());
      finish(draftId, attempt, NursingRecordSendError.DUPLICATE_RECORD_ID.name(), true);
    }
  }

  private void applyFailure(UUID draftId, int attempt, Failure failure) {
    String error = failure.error().name();
    if (!failure.retryable()) {
      finish(draftId, attempt, error, failure.uncertain());
      return;
    }
    if (attempt >= settings.maxAttempts()) {
      finish(draftId, attempt, NursingRecordSendError.MAX_ATTEMPTS.name(), failure.uncertain());
      return;
    }
    Duration delay = retryDelay(attempt, failure.retryAfter());
    if (store.scheduleRetry(draftId, attempt, error, failure.uncertain(), delay)) {
      metrics.result("retry", error);
      log.info(
          "EMR send will retry draftId={} attempt={} error={} certainty={} in={}",
          draftId,
          attempt,
          error,
          failure.certainty(),
          delay);
    } else {
      log.debug("EMR stale failure ignored draftId={} attempt={}", draftId, attempt);
    }
  }

  /** 회수 시점에 상한에 닿은 SENDING 종료 */
  void finishExhausted(UUID draftId, int readAttempt) {
    Optional<DraftStatus> status =
        inTransaction(
            () ->
                published(
                    draftId,
                    readAttempt,
                    NursingRecordSendError.MAX_ATTEMPTS.name(),
                    store.finishExhausted(
                        draftId, readAttempt, settings.maxAttempts(), settings.lease())));
    status.ifPresent(
        s -> logFinished(draftId, readAttempt, NursingRecordSendError.MAX_ATTEMPTS.name(), s));
  }

  private void finish(UUID draftId, int attempt, String error, boolean uncertain) {
    Optional<DraftStatus> status =
        inTransaction(
            () ->
                published(
                    draftId, attempt, error, store.finish(draftId, attempt, error, uncertain)));
    status.ifPresentOrElse(
        s -> logFinished(draftId, attempt, error, s),
        () -> log.debug("EMR stale failure ignored draftId={} attempt={}", draftId, attempt));
  }

  /** SEND_UNKNOWN 이 됐으면 상태를 바꾼 트랜잭션 안에서 이벤트 발행 */
  private Optional<DraftStatus> published(
      UUID draftId, int attempt, String error, Optional<DraftStatus> status) {
    status
        .filter(s -> s == DraftStatus.SEND_UNKNOWN)
        .ifPresent(s -> events.publishEvent(new DraftSendUnknownEvent(draftId, attempt, error)));
    return status;
  }

  private void logFinished(UUID draftId, int attempt, String error, DraftStatus status) {
    if (status == DraftStatus.SEND_UNKNOWN) {
      metrics.result("unknown", error);
      log.warn(
          "EMR send ended SEND_UNKNOWN, manual copy stays closed draftId={} attempt={} error={}",
          draftId,
          attempt,
          error);
    } else {
      metrics.result("failed", error);
      log.warn(
          "EMR send ended SEND_FAILED, manual copy allowed draftId={} attempt={} error={}",
          draftId,
          attempt,
          error);
    }
  }

  private Optional<DraftStatus> inTransaction(Supplier<Optional<DraftStatus>> work) {
    Optional<DraftStatus> status = transaction.execute(tx -> work.get());
    return status == null ? Optional.empty() : status;
  }

  /** n 번째 시도 뒤 retryDelay × n. EMR 이 Retry-After 를 더 길게 주면 그쪽 */
  Duration retryDelay(int attempt, Duration retryAfter) {
    Duration backoff = settings.retryDelay().multipliedBy(Math.max(1, attempt));
    return retryAfter != null && retryAfter.compareTo(backoff) > 0 ? retryAfter : backoff;
  }
}
