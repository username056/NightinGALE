package com.ssafy.nightingale.charting.send;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willCallRealMethod;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.charting.send.DraftSendEventRecorder.UnknownSends;
import com.ssafy.nightingale.charting.send.DraftSendWorker.Submission;
import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.emr.client.EmrNursingRecord;
import com.ssafy.nightingale.emr.client.NursingRecordSendError;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Certainty;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Failure;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Saved;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatcher;
import org.mockito.BDDMockito.BDDMyOngoingStubbing;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * S15P31C101-332: 확정 초안의 EMR 자동 전송·다시 보내기 상태 머신. EMR 클라이언트는 가짜, 선점·반영·회수는 실제 PostgreSQL
 *
 * <ul>
 *   <li>worker·회수 스레드 대신 {@link DraftSender} 를 테스트 스레드에서 직접 부르는 테스트가 많음(시도 순서를 정확히 재현)
 *   <li>worker 경로는 확정·다시 보내기 API·큐 대기·회수 테스트에서 확인
 *   <li>회수는 이 DB 의 다른 초안도 후보로 볼 수 있어 EMR 호출은 externalId 로 걸러 셈
 * </ul>
 */
class DraftSendIntegrationTest extends AbstractIntegrationTest {

  private static final String STAFF_PREFIX = "T332-";

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TokenService tokenService;
  @Autowired private DraftSender sender;
  @Autowired private DraftSendStore store;
  @Autowired private DraftSendWorker worker;
  @Autowired private DraftSendRecovery recovery;
  @Autowired private UnknownSends unknownSends;
  @Autowired private NightingaleProperties props;

  private MockMvc mockMvc;
  private String staffId;
  private String token;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    staffId = STAFF_PREFIX + UUID.randomUUID();
    token =
        "Bearer "
            + tokenService
                .issue(
                    new NurseRef(staffId, "테스트 간호사", "NURSE", "ward-3", Shift.DAY), Instant.now())
                .value();
  }

  @AfterEach
  void cleanUp() throws InterruptedException {
    awaitEmrSendIdle();
    jdbcTemplate.update(
        "DELETE FROM draft_field WHERE capture_id IN (SELECT id FROM capture WHERE staff_id LIKE ?)",
        STAFF_PREFIX + "%");
    jdbcTemplate.update(
        "DELETE FROM draft WHERE capture_id IN (SELECT id FROM capture WHERE staff_id LIKE ?)",
        STAFF_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM capture WHERE staff_id LIKE ?", STAFF_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM audio_asset WHERE owner_staff_id LIKE ?", STAFF_PREFIX + "%");
  }

  @Test
  void confirmSendsAfterCommitWithTheSameBodyEveryTimeAndRecordsSent() throws Exception {
    Seed seed = seed("P-332");
    insertField(seed.draftId(), "focus", "통증");
    insertField(seed.draftId(), "response", "안정");
    stubFor(seed.draftId()).willReturn(new Saved("R-" + seed.draftId()));

    confirmApi(seed.draftId()).andExpect(status().isOk());
    awaitEmrSendIdle();

    assertThat(row(seed.draftId()))
        .containsEntry("status", "SENT")
        .containsEntry("emr_record_id", "R-" + seed.draftId())
        .containsEntry("send_attempt", 1)
        .containsEntry("send_uncertain", false)
        .containsEntry("version", 1);
    assertThat(row(seed.draftId()).get("sent_at")).isNotNull();
    EmrNursingRecord sent = sentRecords(seed.draftId()).getFirst();
    assertThat(sent.externalId()).isEqualTo("DRAFT-" + seed.draftId());
    assertThat(sent.emrPatientId()).isEqualTo("P-332");
    assertThat(sent.authorStaffId()).isEqualTo(staffId);
    assertThat(sent.templateType()).isEqualTo("ROUNDING");
    assertThat(sent.recordedAt()).isEqualTo(seed.capturedAt().truncatedTo(ChronoUnit.MILLIS));
    assertThat(sent.source()).isEqualTo("NIGHTINGALE");
    assertThat(sent.fields())
        .extracting(EmrNursingRecord.Field::key, EmrNursingRecord.Field::value)
        .containsExactly(
            tuple("focus", "통증"), tuple("data", ""), tuple("action", ""), tuple("response", "안정"));
  }

  @Test
  void confirmResponseDoesNotWaitForTheEmr() throws Exception {
    Seed seed = seed("P-332");
    insertField(seed.draftId(), "focus", "통증");
    CountDownLatch entered = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    stubFor(seed.draftId())
        .willAnswer(
            invocation -> {
              entered.countDown();
              release.await(10, TimeUnit.SECONDS);
              return new Saved("R-" + seed.draftId());
            });
    try {
      long started = System.nanoTime();
      confirmApi(seed.draftId()).andExpect(status().isOk());
      Duration took = Duration.ofNanos(System.nanoTime() - started);

      assertThat(took).as("확정 응답이 EMR 응답을 기다리지 않음").isLessThan(Duration.ofSeconds(5));
      assertThat(entered.await(5, TimeUnit.SECONDS)).as("worker 가 EMR 을 부르는 중").isTrue();
      assertThat(row(seed.draftId())).containsEntry("status", "SENDING");
    } finally {
      release.countDown();
    }
    awaitEmrSendIdle();
    assertThat(row(seed.draftId())).containsEntry("status", "SENT");
  }

  @Test
  void timeoutThenRetryConvergesToTheSameRecordAndKeepsTheUncertainHistory() throws Exception {
    UUID draftId = confirmedDraft(Duration.ZERO);
    stubFor(draftId).willReturn(timeout(), new Saved("R-" + draftId));

    sender.send(SendTask.initial(draftId));
    assertThat(row(draftId))
        .containsEntry("status", "SENDING")
        .containsEntry("send_attempt", 1)
        .containsEntry("send_uncertain", true)
        .containsEntry("send_error", "TIMEOUT");
    assertThat(row(draftId).get("next_send_at")).isNotNull();

    makeRetryDue(draftId);
    recovery.recover();
    awaitEmrSendIdle();

    assertThat(row(draftId))
        .containsEntry("status", "SENT")
        .containsEntry("send_attempt", 2)
        .containsEntry("emr_record_id", "R-" + draftId)
        .containsEntry("send_uncertain", true);
    assertThat(sentRecords(draftId))
        .hasSize(2)
        .extracting(EmrNursingRecord::externalId)
        .containsOnly("DRAFT-" + draftId);
  }

  @Test
  void rejectionAfterATimeoutEndsUnknownAndKeepsManualCopyClosed() throws Exception {
    UUID draftId = confirmedDraft(Duration.ZERO);
    stubFor(draftId).willReturn(timeout(), rejected());

    sender.send(SendTask.initial(draftId));
    makeRetryDue(draftId);
    sender.send(new SendTask(draftId, SendTask.Kind.RETRY, 1));

    assertThat(row(draftId))
        .containsEntry("status", "SEND_UNKNOWN")
        .containsEntry("send_error", "VALIDATION_FAILED")
        .containsEntry("send_uncertain", true);
    assertThat(unknownSends.of(draftId))
        .containsExactly(new DraftSendUnknownEvent(draftId, 2, "VALIDATION_FAILED"));
    mockMvc
        .perform(get("/api/drafts/" + draftId).header("Authorization", token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SEND_UNKNOWN"))
        .andExpect(jsonPath("$.copyText").doesNotExist());
    copied(draftId)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_NOT_COPYABLE"));
  }

  @Test
  void certainRejectionWithoutHistoryEndsFailedAndOpensManualCopy() throws Exception {
    UUID draftId = confirmedDraft(Duration.ZERO);
    stubFor(draftId).willReturn(rejected());

    sender.send(SendTask.initial(draftId));

    assertThat(row(draftId))
        .containsEntry("status", "SEND_FAILED")
        .containsEntry("send_error", "VALIDATION_FAILED")
        .containsEntry("send_uncertain", false)
        .containsEntry("send_attempt", 1);
    assertThat(unknownSends.of(draftId)).isEmpty();
    mockMvc
        .perform(get("/api/drafts/" + draftId).header("Authorization", token))
        .andExpect(jsonPath("$.copyText").value("Focus: 통증"));
    copied(draftId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COPIED"));
  }

  @Test
  void aConnectionRefusalIsRetriedAndASavedRetryEndsSent() {
    UUID draftId = confirmedDraft(Duration.ZERO);
    stubFor(draftId).willReturn(refused(), new Saved("R-" + draftId));

    sendUntilFinished(draftId);

    assertThat(sentRecords(draftId)).hasSize(2);
    assertThat(row(draftId))
        .containsEntry("status", "SENT")
        .containsEntry("send_attempt", 2)
        .containsEntry("send_uncertain", false);
  }

  @Test
  void connectionRefusalsStopAtTheLimitAndOpenManualCopy() throws Exception {
    UUID draftId = confirmedDraft(Duration.ZERO);
    stubFor(draftId).willReturn(refused());

    sendUntilFinished(draftId);

    assertThat(sentRecords(draftId)).hasSize(maxAttempts());
    assertThat(row(draftId))
        .containsEntry("status", "SEND_FAILED")
        .containsEntry("send_error", "MAX_ATTEMPTS")
        .containsEntry("send_uncertain", false);
    assertThat(unknownSends.of(draftId)).isEmpty();
    copied(draftId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COPIED"));
  }

  @Test
  void externalIdConflictEndsUnknownWithoutRetrying() throws Exception {
    UUID draftId = confirmedDraft(Duration.ZERO);
    stubFor(draftId)
        .willReturn(
            new Failure(NursingRecordSendError.EXTERNAL_ID_CONFLICT, Certainty.UNKNOWN, false));

    sender.send(SendTask.initial(draftId));
    recovery.recover();
    awaitEmrSendIdle();

    assertThat(row(draftId))
        .containsEntry("status", "SEND_UNKNOWN")
        .containsEntry("send_error", "EXTERNAL_ID_CONFLICT")
        .containsEntry("send_attempt", 1);
    assertThat(sentRecords(draftId)).hasSize(1);
    assertThat(unknownSends.of(draftId)).hasSize(1);
    copied(draftId)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_NOT_COPYABLE"));
  }

  @Test
  void aRecordIdTakenByAnotherDraftEndsUnknownWithoutRetrying() {
    UUID owner = confirmedDraft(Duration.ZERO);
    stubFor(owner).willReturn(new Saved("R-SHARED-" + owner));
    sender.send(SendTask.initial(owner));
    UUID other = confirmedDraft(Duration.ZERO);
    stubFor(other).willReturn(new Saved("R-SHARED-" + owner));

    sender.send(SendTask.initial(other));

    assertThat(row(owner)).containsEntry("status", "SENT");
    assertThat(row(other))
        .containsEntry("status", "SEND_UNKNOWN")
        .containsEntry("send_error", "DUPLICATE_RECORD_ID")
        .containsEntry("send_uncertain", true)
        .containsEntry("send_attempt", 1)
        .containsEntry("emr_record_id", null);
    assertThat(sentRecords(other)).hasSize(1);
    assertThat(unknownSends.of(other))
        .containsExactly(new DraftSendUnknownEvent(other, 1, "DUPLICATE_RECORD_ID"));
  }

  @Test
  void aResendSendsOnceMoreWithTheSameExternalIdAndASavedResultEndsSent() throws Exception {
    UUID draftId = unknownDraft();
    stubFor(draftId).willReturn(new Saved("R-" + draftId));

    resend(draftId)
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.status").value("SEND_UNKNOWN"))
        .andExpect(jsonPath("$.resendRequestedBy").value(staffId))
        .andExpect(jsonPath("$.resendRequestedAt").exists());
    awaitEmrSendIdle();

    assertThat(sentRecords(draftId))
        .extracting(EmrNursingRecord::externalId)
        .containsExactly("DRAFT-" + draftId);
    assertThat(row(draftId))
        .containsEntry("status", "SENT")
        .containsEntry("emr_record_id", "R-" + draftId)
        .containsEntry("send_attempt", maxAttempts() + 1)
        .containsEntry("resend_requested_at", null)
        .containsEntry("resend_requested_by", staffId);
  }

  @Test
  void aResendThatTimesOutAgainEndsUnknownAfterExactlyOneMoreCallAndCanBeRequestedAgain()
      throws Exception {
    UUID draftId = unknownDraft();
    stubFor(draftId).willReturn(timeout());

    resend(draftId).andExpect(status().isAccepted());
    awaitEmrSendIdle();

    assertThat(sentRecords(draftId)).hasSize(1);
    assertThat(row(draftId))
        .containsEntry("status", "SEND_UNKNOWN")
        .containsEntry("send_error", "MAX_ATTEMPTS")
        .containsEntry("send_attempt", maxAttempts() + 1)
        .containsEntry("resend_requested_at", null);
    resend(draftId).andExpect(status().isAccepted());
    awaitEmrSendIdle();
    assertThat(sentRecords(draftId)).hasSize(2);
  }

  @Test
  void aPendingResendIsNotDuplicatedAndRecoveryPicksItUpWhenTheQueueMissedIt() throws Exception {
    UUID draftId = unknownDraft();
    // - 커밋 뒤 큐에 못 들어간 다른 간호사의 요청
    jdbcTemplate.update(
        """
        UPDATE draft SET resend_requested_at = now() - interval '1 day',
                         resend_requested_by = 'N-OTHER'
         WHERE id = ?
        """,
        draftId);
    stubFor(draftId).willReturn(new Saved("R-" + draftId));

    resend(draftId)
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.resendRequestedBy").value("N-OTHER"));
    awaitEmrSendIdle();
    verify(emrNursingRecordClient, never()).send(argThat(forDraft(draftId)));
    // - 상한을 넘긴 시도 번호여도 상한 종료가 아니라 큐로 감
    assertThat(store.findCandidates(lease(), 1000))
        .contains(new DraftSendStore.Candidate(draftId, SendTask.Kind.MANUAL, maxAttempts()));

    recovery.recover();
    awaitEmrSendIdle();

    assertThat(sentRecords(draftId)).hasSize(1);
    assertThat(row(draftId)).containsEntry("status", "SENT");
  }

  @Test
  void concurrentResendRequestsLeaveOneRequestAndOneClaim() throws Exception {
    UUID draftId = unknownDraft();

    List<Boolean> requested =
        runTogether(
            () -> store.requestResend(draftId, staffId),
            () -> store.requestResend(draftId, staffId));
    assertThat(requested).containsExactlyInAnyOrder(true, false);

    List<OptionalInt> claims =
        runTogether(() -> store.claimManual(draftId), () -> store.claimManual(draftId));
    assertThat(claims).filteredOn(OptionalInt::isPresent).hasSize(1);
    assertThat(row(draftId))
        .containsEntry("status", "SENDING")
        .containsEntry("send_attempt", maxAttempts() + 1)
        .containsEntry("resend_requested_at", null);
  }

  // 포트폴리오 검증: 전송 워커 20개가 같은 초안을 동시에 선점해도 전송 권한은 하나
  @Test
  void twentyWorkersClaimingTheSameSendLetOnlyOneSend() throws Exception {
    UUID draftId = confirmedDraft(Duration.ofMinutes(1));

    List<OptionalInt> claims =
        runTogether(times(20, () -> store.claimInitial(draftId, maxAttempts())));

    assertThat(claims).filteredOn(OptionalInt::isPresent).hasSize(1);
    assertThat(row(draftId)).containsEntry("send_attempt", 1);
  }

  // 포트폴리오 검증: 재전송 요청 20건이 동시에 와도 요청·선점은 각각 하나
  @Test
  void twentyConcurrentResendRequestsLeaveOneRequestAndOneClaim() throws Exception {
    UUID draftId = unknownDraft();

    List<Boolean> requested = runTogether(times(20, () -> store.requestResend(draftId, staffId)));
    assertThat(requested).filteredOn(Boolean::booleanValue).hasSize(1);

    List<OptionalInt> claims = runTogether(times(20, () -> store.claimManual(draftId)));
    assertThat(claims).filteredOn(OptionalInt::isPresent).hasSize(1);
    assertThat(row(draftId)).containsEntry("send_attempt", maxAttempts() + 1);
  }

  @Test
  void onlyUnknownDraftsCanBeResent() throws Exception {
    UUID failed = confirmedDraft(Duration.ZERO);
    jdbcTemplate.update(
        """
        UPDATE draft SET status = 'SEND_FAILED', send_attempt = 1, send_error = 'VALIDATION_FAILED',
                         sending_started_at = now()
         WHERE id = ?
        """,
        failed);
    UUID sent = confirmedDraft(Duration.ZERO);
    jdbcTemplate.update(
        """
        UPDATE draft SET status = 'SENT', send_attempt = 1, sending_started_at = now(),
                         sent_at = now(), emr_record_id = 'R-' || id
         WHERE id = ?
        """,
        sent);
    UUID sending = confirmedDraft(Duration.ZERO);
    jdbcTemplate.update(
        "UPDATE draft SET status = 'SENDING', send_attempt = 1, sending_started_at = now() WHERE id = ?",
        sending);
    UUID confirmed = confirmedDraft(Duration.ZERO);

    resend(failed)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_NOT_RESENDABLE"));
    resend(confirmed)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_NOT_RESENDABLE"));
    resend(sent)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_ALREADY_SENT"));
    resend(sending)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_SENDING"));
    resend(UUID.randomUUID())
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_NOT_FOUND"));
    // - DB 도 SEND_UNKNOWN 밖의 대기 요청을 막음(수동 복사 대상과 겹치지 않게)
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "UPDATE draft SET resend_requested_at = now(), resend_requested_by = ? WHERE id = ?",
                    staffId,
                    failed))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void anOlderAttemptsFailureCannotOverwriteTheLatestAttempt() {
    UUID draftId = confirmedDraft(Duration.ZERO);
    assertThat(store.claimInitial(draftId, maxAttempts())).hasValue(1);
    makeStale(draftId);
    assertThat(store.claimStale(draftId, 1, maxAttempts(), lease())).hasValue(2);

    sender.apply(draftId, 1, refused());
    assertThat(row(draftId)).containsEntry("status", "SENDING").containsEntry("send_attempt", 2);

    sender.apply(draftId, 2, new Saved("R-" + draftId));
    sender.apply(draftId, 1, refused());
    assertThat(row(draftId))
        .containsEntry("status", "SENT")
        .containsEntry("emr_record_id", "R-" + draftId);
  }

  @Test
  void aLateSavedResolvesUnknownButNeverTouchesACopiedDraft() {
    UUID unknown = confirmedDraft(Duration.ZERO);
    jdbcTemplate.update(
        """
        UPDATE draft SET status = 'SEND_UNKNOWN', send_attempt = 5, send_uncertain = true,
                         sending_started_at = now(), send_error = 'MAX_ATTEMPTS'
         WHERE id = ?
        """,
        unknown);
    UUID copied = confirmedDraft(Duration.ZERO);
    jdbcTemplate.update(
        """
        UPDATE draft SET status = 'COPIED', send_attempt = 1, send_error = 'CONNECTION_REFUSED',
                         copied_at = now(), copied_by = ?
         WHERE id = ?
        """,
        staffId,
        copied);

    sender.apply(unknown, 3, new Saved("R-" + unknown));
    sender.apply(copied, 1, new Saved("R-" + copied));

    assertThat(row(unknown))
        .containsEntry("status", "SENT")
        .containsEntry("emr_record_id", "R-" + unknown);
    assertThat(row(copied)).containsEntry("status", "COPIED").containsEntry("emr_record_id", null);
  }

  @Test
  void concurrentClaimsLetOnlyOneWorkerSend() throws Exception {
    UUID draftId = confirmedDraft(Duration.ofMinutes(1));

    List<OptionalInt> initial =
        runTogether(
            () -> store.claimInitial(draftId, maxAttempts()),
            () -> store.claimInitial(draftId, maxAttempts()));
    assertThat(initial).filteredOn(OptionalInt::isPresent).hasSize(1);

    store.scheduleRetry(draftId, 1, "TIMEOUT", true, Duration.ZERO);
    makeRetryDue(draftId);
    List<OptionalInt> retry =
        runTogether(
            () -> store.claimRetry(draftId, 1, maxAttempts()),
            () -> store.claimRetry(draftId, 1, maxAttempts()));
    assertThat(retry).filteredOn(OptionalInt::isPresent).hasSize(1);
    assertThat(row(draftId)).containsEntry("send_attempt", 2);
  }

  @Test
  void recoveryTwiceOnTheSameCandidateCallsTheEmrOnce() throws Exception {
    UUID draftId = confirmedDraft(Duration.ofMinutes(1));
    stubFor(draftId).willReturn(new Saved("R-" + draftId));

    recovery.recover();
    recovery.recover();
    awaitEmrSendIdle();

    assertThat(sentRecords(draftId)).hasSize(1);
    assertThat(row(draftId)).containsEntry("status", "SENT").containsEntry("send_attempt", 1);
  }

  @Test
  void timeWaitingInTheQueueIsNotAnAttemptOrLeaseAndTheDraftIsQueuedOnce() throws Exception {
    UUID busy = confirmedDraft(Duration.ZERO);
    // - 확정 후 lease 가 지나 큐에 있는 동안에도 회수 후보로 보이는 초안
    UUID queued = confirmedDraft(Duration.ofMinutes(1));
    CountDownLatch entered = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    stubFor(busy)
        .willAnswer(
            invocation -> {
              entered.countDown();
              release.await(10, TimeUnit.SECONDS);
              return new Saved("R-" + busy);
            });
    stubFor(queued).willReturn(new Saved("R-" + queued));
    try {
      assertThat(worker.submit(SendTask.initial(busy))).isEqualTo(Submission.QUEUED);
      assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
      assertThat(worker.submit(SendTask.initial(queued))).isEqualTo(Submission.QUEUED);

      // - 큐에 있는 동안 회수가 다시 찾아도, 같은 초안을 또 넣어도 큐에는 하나만
      recovery.recover();
      assertThat(worker.submit(SendTask.initial(queued))).isEqualTo(Submission.ALREADY_QUEUED);

      // - test 프로파일은 worker 스레드 하나. 큐에서 기다리는 동안은 선점 안 됨
      assertThat(row(queued))
          .containsEntry("status", "CONFIRMED")
          .containsEntry("send_attempt", 0)
          .containsEntry("sending_started_at", null);
    } finally {
      release.countDown();
    }
    awaitEmrSendIdle();
    assertThat(row(queued)).containsEntry("status", "SENT").containsEntry("send_attempt", 1);
    assertThat(sentRecords(queued)).hasSize(1);
  }

  @Test
  void recoveryCandidatesAreOrderedByDueTimeAcrossKinds() {
    // - due = 확정 + lease(30초) → 30초 전
    UUID initial = confirmedDraft(Duration.ofMinutes(1));
    // - due = next_send_at → 5분 전
    UUID retry = confirmedDraft(Duration.ZERO);
    assertThat(store.claimInitial(retry, maxAttempts())).hasValue(1);
    store.scheduleRetry(retry, 1, "TIMEOUT", true, Duration.ZERO);
    jdbcTemplate.update(
        "UPDATE draft SET next_send_at = now() - interval '5 minutes' WHERE id = ?", retry);
    // - due = 선점 + lease → 9분 30초 전
    UUID stale = confirmedDraft(Duration.ZERO);
    assertThat(store.claimInitial(stale, maxAttempts())).hasValue(1);
    makeStale(stale);

    List<UUID> order =
        store.findCandidates(lease(), 1000).stream()
            .map(DraftSendStore.Candidate::draftId)
            .filter(List.of(initial, retry, stale)::contains)
            .toList();

    // - 종류(INITIAL → RETRY → STALE) 순서가 아니라 오래 기다린 순서
    assertThat(order).containsExactly(stale, retry, initial);
  }

  @Test
  void aPayloadFailureIsBackedOffWithoutSpendingAnHttpAttempt() {
    UUID draftId = confirmedDraft(Duration.ZERO);
    willThrow(new IllegalStateException("template catalog down")).given(templateCatalog).get(any());

    sender.send(SendTask.initial(draftId));

    assertThat(row(draftId))
        .containsEntry("status", "CONFIRMED")
        .containsEntry("send_attempt", 0)
        .containsEntry("prepare_attempt", 1)
        .containsEntry("sending_started_at", null);
    assertThat(row(draftId).get("next_prepare_at")).isNotNull();
    assertThat(sentRecords(draftId)).isEmpty();
  }

  @Test
  void aResendWhosePayloadFailsDropsTheRequestAndStaysUnknown() {
    UUID draftId = unknownDraft();
    assertThat(store.requestResend(draftId, staffId)).isTrue();
    willThrow(new IllegalStateException("template catalog down")).given(templateCatalog).get(any());

    sender.send(SendTask.manual(draftId));

    assertThat(row(draftId))
        .containsEntry("status", "SEND_UNKNOWN")
        .containsEntry("send_attempt", maxAttempts())
        .containsEntry("send_error", "PAYLOAD_UNAVAILABLE")
        .containsEntry("resend_requested_at", null);
    assertThat(sentRecords(draftId)).isEmpty();
    // - 요청이 지워져 회수 후보에도 없음 → 간호사가 다시 눌러야 함
    assertThat(store.findCandidates(lease(), 1000))
        .extracting(DraftSendStore.Candidate::draftId)
        .doesNotContain(draftId);
  }

  @Test
  void payloadFailuresStopAtTheirOwnLimitWithoutCallingEmr() {
    UUID draftId = confirmedDraft(Duration.ZERO);
    willThrow(new IllegalStateException("template catalog down")).given(templateCatalog).get(any());

    for (int attempt = 1; attempt <= maxPrepareAttempts(); attempt++) {
      if (attempt > 1) {
        makePrepareDue(draftId);
      }
      sender.send(SendTask.initial(draftId));
    }

    assertThat(row(draftId))
        .containsEntry("status", "SEND_FAILED")
        .containsEntry("send_error", "PAYLOAD_UNAVAILABLE")
        .containsEntry("send_attempt", 0)
        .containsEntry("prepare_attempt", maxPrepareAttempts())
        .containsEntry("next_prepare_at", null);
    assertThat(sentRecords(draftId)).isEmpty();
    assertThat(unknownSends.of(draftId)).isEmpty();
  }

  @Test
  void stalePayloadFailuresEndUnknownAtThePreparationLimit() {
    UUID draftId = confirmedDraft(Duration.ZERO);
    assertThat(store.claimInitial(draftId, maxAttempts())).hasValue(1);
    makeStale(draftId);
    willThrow(new IllegalStateException("template catalog down")).given(templateCatalog).get(any());

    SendTask stale = new SendTask(draftId, SendTask.Kind.STALE, 1);
    for (int attempt = 1; attempt <= maxPrepareAttempts(); attempt++) {
      if (attempt > 1) {
        makePrepareDue(draftId);
      }
      sender.send(stale);
    }

    assertThat(row(draftId))
        .containsEntry("status", "SEND_UNKNOWN")
        .containsEntry("send_error", "PAYLOAD_UNAVAILABLE")
        .containsEntry("send_attempt", 1)
        .containsEntry("send_uncertain", true)
        .containsEntry("prepare_attempt", maxPrepareAttempts())
        .containsEntry("next_prepare_at", null);
    assertThat(sentRecords(draftId)).isEmpty();
    assertThat(unknownSends.of(draftId))
        .containsExactly(new DraftSendUnknownEvent(draftId, 1, "PAYLOAD_UNAVAILABLE"));
  }

  @Test
  void retryPayloadFailuresEndFailedWhenEveryHttpAttemptWasCertainlyUnsaved() {
    UUID draftId = confirmedDraft(Duration.ZERO);
    stubFor(draftId)
        .willReturn(new Failure(NursingRecordSendError.RATE_LIMITED, Certainty.NOT_SAVED, true));
    sender.send(SendTask.initial(draftId));
    assertThat(row(draftId))
        .containsEntry("status", "SENDING")
        .containsEntry("send_attempt", 1)
        .containsEntry("send_uncertain", false);
    willThrow(new IllegalStateException("template catalog down")).given(templateCatalog).get(any());

    SendTask retry = new SendTask(draftId, SendTask.Kind.RETRY, 1);
    for (int attempt = 1; attempt <= maxPrepareAttempts(); attempt++) {
      makeRetryDue(draftId);
      makePrepareDue(draftId);
      sender.send(retry);
    }

    // - HTTP 는 처음 한 번(미저장 확실)뿐이라 수동 복사를 열어도 됨
    assertThat(row(draftId))
        .containsEntry("status", "SEND_FAILED")
        .containsEntry("send_error", "PAYLOAD_UNAVAILABLE")
        .containsEntry("send_attempt", 1)
        .containsEntry("send_uncertain", false)
        .containsEntry("prepare_attempt", maxPrepareAttempts())
        .containsEntry("next_send_at", null)
        .containsEntry("next_prepare_at", null);
    assertThat(sentRecords(draftId)).hasSize(1);
    assertThat(unknownSends.of(draftId)).isEmpty();
  }

  @Test
  void aClaimAfterPayloadFailuresResetsThePreparationCount() {
    UUID draftId = confirmedDraft(Duration.ZERO);
    willThrow(new IllegalStateException("template catalog down")).given(templateCatalog).get(any());
    sender.send(SendTask.initial(draftId));
    assertThat(row(draftId)).containsEntry("prepare_attempt", 1);

    willCallRealMethod().given(templateCatalog).get(any());
    stubFor(draftId).willReturn(new Saved("R-" + draftId));
    makePrepareDue(draftId);
    sender.send(SendTask.initial(draftId));

    assertThat(row(draftId))
        .containsEntry("status", "SENT")
        .containsEntry("send_attempt", 1)
        .containsEntry("prepare_attempt", 0)
        .containsEntry("next_prepare_at", null);
  }

  @Test
  void recoveryPicksAPayloadFailureAtItsNextPrepareTimeNotBefore() {
    // - 방금 확정한 초안. 본문 생성에 실패한 뒤에는 확정 후 lease 가 아니라 next_prepare_at 기준으로 다시 봄
    UUID draftId = confirmedDraft(Duration.ZERO);
    willThrow(new IllegalStateException("template catalog down")).given(templateCatalog).get(any());
    sender.send(SendTask.initial(draftId));

    assertThat(store.findCandidates(lease(), 1000))
        .extracting(DraftSendStore.Candidate::draftId)
        .doesNotContain(draftId);

    makePrepareDue(draftId);
    assertThat(store.findCandidates(lease(), 1000))
        .contains(new DraftSendStore.Candidate(draftId, SendTask.Kind.INITIAL, 0));
  }

  @Test
  void theDatabaseRefusesManualCopyAfterAnUncertainAttempt() {
    UUID failed = confirmedDraft(Duration.ZERO);
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    UPDATE draft SET status = 'SEND_FAILED', send_error = 'CONNECTION_REFUSED',
                                     send_attempt = 2, send_uncertain = true
                     WHERE id = ?
                    """,
                    failed))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_draft_copy_requires_certain");
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    UPDATE draft SET status = 'COPIED', send_uncertain = true,
                                     copied_at = now(), copied_by = 'N-001'
                     WHERE id = ?
                    """,
                    failed))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void callsTheEmrExactlyMaxAttemptsTimesThenEndsUnknownWhenAnyAttemptWasUncertain() {
    UUID draftId = confirmedDraft(Duration.ZERO);
    stubFor(draftId).willReturn(timeout());

    sendUntilFinished(draftId);

    assertThat(sentRecords(draftId)).hasSize(maxAttempts());
    assertThat(row(draftId))
        .containsEntry("status", "SEND_UNKNOWN")
        .containsEntry("send_error", "MAX_ATTEMPTS")
        .containsEntry("send_attempt", maxAttempts());
    assertThat(unknownSends.of(draftId))
        .containsExactly(new DraftSendUnknownEvent(draftId, maxAttempts(), "MAX_ATTEMPTS"));
    makeRetryDue(draftId);
    assertThat(store.claimRetry(draftId, maxAttempts(), maxAttempts())).isEmpty();
  }

  @Test
  void retryableButCertainlyUnsavedAttemptsEndFailedWithoutUncertainHistory() {
    UUID draftId = confirmedDraft(Duration.ZERO);
    stubFor(draftId)
        .willReturn(new Failure(NursingRecordSendError.RATE_LIMITED, Certainty.NOT_SAVED, true));

    sender.send(SendTask.initial(draftId));
    assertThat(row(draftId))
        .containsEntry("status", "SENDING")
        .containsEntry("send_uncertain", false)
        .containsEntry("send_error", "RATE_LIMITED");

    sendUntilFinished(draftId);

    assertThat(sentRecords(draftId)).hasSize(maxAttempts());
    assertThat(row(draftId))
        .containsEntry("status", "SEND_FAILED")
        .containsEntry("send_error", "MAX_ATTEMPTS")
        .containsEntry("send_uncertain", false);
    assertThat(unknownSends.of(draftId)).isEmpty();
  }

  @Test
  void recoveringAnUnreportedAttemptLeavesUncertainHistorySoALaterRejectionIsUnknown() {
    UUID draftId = confirmedDraft(Duration.ZERO);
    // - 선점한 뒤 결과를 반영하기 전에 프로세스가 죽은 상황
    assertThat(store.claimInitial(draftId, maxAttempts())).hasValue(1);
    makeStale(draftId);
    assertThat(store.findCandidates(lease(), 1000))
        .contains(new DraftSendStore.Candidate(draftId, SendTask.Kind.STALE, 1));
    stubFor(draftId).willReturn(rejected());

    sender.send(new SendTask(draftId, SendTask.Kind.STALE, 1));

    assertThat(row(draftId))
        .containsEntry("status", "SEND_UNKNOWN")
        .containsEntry("send_uncertain", true)
        .containsEntry("send_attempt", 2);
  }

  @Test
  void recoveryClosesExhaustedSendingByItsHistoryWithoutCallingTheEmr() throws Exception {
    UUID unreported = confirmedDraft(Duration.ZERO);
    jdbcTemplate.update(
        """
        UPDATE draft SET status = 'SENDING', send_attempt = ?,
                         sending_started_at = now() - interval '10 minutes'
         WHERE id = ?
        """,
        maxAttempts(),
        unreported);
    UUID rateLimited = confirmedDraft(Duration.ZERO);
    jdbcTemplate.update(
        """
        UPDATE draft SET status = 'SENDING', send_attempt = ?, send_error = 'RATE_LIMITED',
                         sending_started_at = now() - interval '10 minutes',
                         next_send_at = now() - interval '1 second'
         WHERE id = ?
        """,
        maxAttempts(),
        rateLimited);

    recovery.recover();
    awaitEmrSendIdle();

    assertThat(row(unreported))
        .containsEntry("status", "SEND_UNKNOWN")
        .containsEntry("send_error", "MAX_ATTEMPTS")
        .containsEntry("send_uncertain", true);
    assertThat(row(rateLimited))
        .containsEntry("status", "SEND_FAILED")
        .containsEntry("send_error", "MAX_ATTEMPTS")
        .containsEntry("send_uncertain", false);
    verify(emrNursingRecordClient, never()).send(argThat(forDraft(unreported)));
    verify(emrNursingRecordClient, never()).send(argThat(forDraft(rateLimited)));
  }

  @Test
  void retryWaitsLongerAfterEachAttemptAndHonorsALongerRetryAfter() {
    Duration base = props.emr().send().retryDelay();
    assertThat(sender.retryDelay(1, null)).isEqualTo(base);
    assertThat(sender.retryDelay(3, null)).isEqualTo(base.multipliedBy(3));
    assertThat(sender.retryDelay(1, base.multipliedBy(10))).isEqualTo(base.multipliedBy(10));
    assertThat(sender.retryDelay(3, Duration.ofMillis(1))).isEqualTo(base.multipliedBy(3));
  }

  /** 상태가 SENDING 에서 벗어날 때까지 재시도 대기를 당겨 가며 테스트 스레드에서 전송 */
  private void sendUntilFinished(UUID draftId) {
    if ((int) row(draftId).get("send_attempt") == 0) {
      sender.send(SendTask.initial(draftId));
    }
    for (int guard = 0;
        guard < maxAttempts() + 2 && "SENDING".equals(row(draftId).get("status"));
        guard++) {
      int attempt = (int) row(draftId).get("send_attempt");
      makeRetryDue(draftId);
      sender.send(new SendTask(draftId, SendTask.Kind.RETRY, attempt));
    }
  }

  private BDDMyOngoingStubbing<NursingRecordSendResult> stubFor(UUID draftId) {
    return given(emrNursingRecordClient.send(argThat(forDraft(draftId))));
  }

  private static ArgumentMatcher<EmrNursingRecord> forDraft(UUID draftId) {
    return record -> record != null && ("DRAFT-" + draftId).equals(record.externalId());
  }

  /** 이 초안으로 EMR 에 보낸 본문들(호출 순서) */
  private List<EmrNursingRecord> sentRecords(UUID draftId) {
    ArgumentCaptor<EmrNursingRecord> captor = ArgumentCaptor.forClass(EmrNursingRecord.class);
    verify(emrNursingRecordClient, atLeast(0)).send(captor.capture());
    return captor.getAllValues().stream().filter(forDraft(draftId)::matches).toList();
  }

  private static Failure timeout() {
    return new Failure(NursingRecordSendError.TIMEOUT, Certainty.UNKNOWN, true);
  }

  /** 연결 거부: 미저장 확실, 재시도 */
  private static Failure refused() {
    return new Failure(NursingRecordSendError.CONNECTION_REFUSED, Certainty.NOT_SAVED, true);
  }

  /** 본문 검증 실패(400): 미저장 확실, 재시도 안 함 */
  private static Failure rejected() {
    return new Failure(NursingRecordSendError.VALIDATION_FAILED, Certainty.NOT_SAVED, false);
  }

  private int maxAttempts() {
    return props.emr().send().maxAttempts();
  }

  private int maxPrepareAttempts() {
    return props.emr().send().maxPrepareAttempts();
  }

  private Duration lease() {
    return props.emr().send().lease();
  }

  private ResultActions confirmApi(UUID draftId) throws Exception {
    return mockMvc.perform(
        post("/api/drafts/" + draftId + "/confirm")
            .header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"version\":0}"));
  }

  private ResultActions resend(UUID draftId) throws Exception {
    return mockMvc.perform(
        post("/api/drafts/" + draftId + "/resend").header("Authorization", token));
  }

  /** 상한까지 보내고 SEND_UNKNOWN 으로 끝난 초안을 직접 넣음(대기 요청 없음) */
  private UUID unknownDraft() {
    UUID draftId = confirmedDraft(Duration.ZERO);
    jdbcTemplate.update(
        """
        UPDATE draft SET status = 'SEND_UNKNOWN', send_attempt = ?, send_uncertain = true,
                         sending_started_at = now() - interval '10 minutes',
                         send_error = 'MAX_ATTEMPTS'
         WHERE id = ?
        """,
        maxAttempts(),
        draftId);
    return draftId;
  }

  private ResultActions copied(UUID draftId) throws Exception {
    return mockMvc.perform(
        post("/api/drafts/" + draftId + "/copied").header("Authorization", token));
  }

  /** 확정된 초안을 직접 넣음(확정 이벤트 없음). {@code confirmedAgo} 만큼 전에 확정한 것으로 */
  private UUID confirmedDraft(Duration confirmedAgo) {
    Seed seed = seed("P-332");
    insertField(seed.draftId(), "focus", "통증");
    jdbcTemplate.update(
        """
        UPDATE draft SET status = 'CONFIRMED', confirmed_by = ?,
                         confirmed_at = now() - (? * interval '1 millisecond'), version = 1
         WHERE id = ?
        """,
        staffId,
        confirmedAgo.toMillis(),
        seed.draftId());
    return seed.draftId();
  }

  private void makeRetryDue(UUID draftId) {
    jdbcTemplate.update(
        "UPDATE draft SET next_send_at = now() - interval '1 second' WHERE id = ? AND next_send_at IS NOT NULL",
        draftId);
  }

  private void makeStale(UUID draftId) {
    jdbcTemplate.update(
        "UPDATE draft SET sending_started_at = now() - interval '10 minutes' WHERE id = ?",
        draftId);
  }

  private void makePrepareDue(UUID draftId) {
    jdbcTemplate.update(
        "UPDATE draft SET next_prepare_at = now() - interval '1 second' WHERE id = ? AND next_prepare_at IS NOT NULL",
        draftId);
  }

  private Map<String, Object> row(UUID draftId) {
    return jdbcTemplate.queryForMap(
        """
        SELECT status, version, send_attempt, send_uncertain, prepare_attempt,
               sending_started_at, next_send_at, next_prepare_at,
               sent_at, emr_record_id, send_error, resend_requested_at, resend_requested_by
          FROM draft WHERE id = ?
        """,
        draftId);
  }

  private Seed seed(String patientId) {
    UUID audioId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO audio_asset
            (id, owner_staff_id, client_upload_id, object_key, mime_type, size_bytes,
             duration_ms, checksum, status)
        VALUES (?, ?, ?, ?, 'audio/mp4', 1024, 15000,
                '47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=', 'READY')
        """,
        audioId,
        staffId,
        UUID.randomUUID(),
        "recordings/" + audioId + ".m4a");
    UUID captureId = UUID.randomUUID();
    Instant capturedAt = Instant.now().minusSeconds(120).truncatedTo(ChronoUnit.MICROS);
    jdbcTemplate.update(
        "INSERT INTO capture (id, staff_id, client_capture_id, audio_asset_id, template_type, captured_at) VALUES (?, ?, ?, ?, 'ROUNDING', ?)",
        captureId,
        staffId,
        UUID.randomUUID(),
        audioId,
        Timestamp.from(capturedAt));
    UUID draftId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO draft
            (id, capture_id, status, emr_patient_id, patient_match_status,
             patient_match_method, initial_match_status, initial_match_method,
             initial_emr_patient_id)
        VALUES (?, ?, 'DRAFT', ?, 'MATCHED', 'TAG_PROXIMITY', 'MATCHED', 'TAG_PROXIMITY', ?)
        """,
        draftId,
        captureId,
        patientId,
        patientId);
    return new Seed(captureId, draftId, capturedAt);
  }

  private void insertField(UUID draftId, String key, String value) {
    jdbcTemplate.update(
        """
        INSERT INTO draft_field
            (id, draft_id, capture_id, field_key, value, source, initial_value, initial_source)
        SELECT ?, id, capture_id, ?, ?, 'LLM', ?, 'LLM' FROM draft WHERE id = ?
        """,
        UUID.randomUUID(),
        key,
        value,
        value,
        draftId);
  }

  @SuppressWarnings("unchecked")
  private static <T> Callable<T>[] times(int count, Callable<T> call) {
    Callable<T>[] calls = new Callable[count];
    java.util.Arrays.fill(calls, call);
    return calls;
  }

  @SafeVarargs
  private static <T> List<T> runTogether(Callable<T>... calls) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(calls.length);
    try {
      List<Future<T>> futures = new ArrayList<>();
      for (Callable<T> call : calls) {
        futures.add(
            pool.submit(
                () -> {
                  start.await();
                  return call.call();
                }));
      }
      start.countDown();
      List<T> results = new ArrayList<>();
      for (Future<T> future : futures) {
        results.add(future.get(10, TimeUnit.SECONDS));
      }
      return results;
    } finally {
      pool.shutdownNow();
    }
  }

  private record Seed(UUID captureId, UUID draftId, Instant capturedAt) {}
}
