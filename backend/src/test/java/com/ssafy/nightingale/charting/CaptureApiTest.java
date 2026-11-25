package com.ssafy.nightingale.charting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.charting.CaptureEventRecorder.AcceptedCaptures;
import com.ssafy.nightingale.charting.domain.AudioAsset;
import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.domain.CaptureCandidateTag;
import com.ssafy.nightingale.charting.domain.Utterance;
import com.ssafy.nightingale.charting.dto.CaptureCreateRequest;
import com.ssafy.nightingale.charting.repository.CaptureCandidateTagRepository;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.charting.repository.UtteranceRepository;
import com.ssafy.nightingale.charting.service.CaptureService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * CHT-01 구술 접수(S15P31C101-333). 실제 PostgreSQL 에 READY 음성을 직접 넣고 접수한다(업로드 API #541 없이).
 *
 * <p>동시 요청과 커밋 후 이벤트를 보려면 실제로 커밋돼야 하므로 {@code @Transactional} 을 붙이지 않고, 이 테스트가 만든 행은 {@code T333-}
 * 직원 ID 로 모아 지운다.
 */
class CaptureApiTest extends AbstractIntegrationTest {

  private static final String FIXTURE = "fixtures/capture-create-request.json";
  private static final UUID FIXTURE_AUDIO_ID =
      UUID.fromString("6a8af62a-2bd2-49f8-a880-10be2190ba1c");
  private static final UUID FIXTURE_CLIENT_CAPTURE_ID =
      UUID.fromString("7b8c9d0e-1f2a-4b3c-8d4e-5f6a7b8c9d0e");
  private static final long FIXTURE_LAST_END_MS = 7100;
  private static final String STAFF_PREFIX = "T333-";
  private static final String ALERT_EVENT_PREFIX = "t333-";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TokenService tokenService;
  @Autowired private CaptureService captureService;
  @Autowired private CaptureRepository captureRepository;
  @Autowired private CaptureCandidateTagRepository candidateTagRepository;
  @Autowired private UtteranceRepository utteranceRepository;
  @Autowired private AcceptedCaptures acceptedCaptures;

  private MockMvc mockMvc;
  private String staffId;
  private String nurseToken;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    staffId = newStaffId();
    nurseToken = tokenOf(staffId, "NURSE");
  }

  @AfterEach
  void cleanUp() {
    String captures = "SELECT id FROM capture WHERE staff_id LIKE '" + STAFF_PREFIX + "%'";
    jdbcTemplate.update("DELETE FROM utterance WHERE capture_id IN (" + captures + ")");
    jdbcTemplate.update("DELETE FROM capture_candidate_tag WHERE capture_id IN (" + captures + ")");
    jdbcTemplate.update("DELETE FROM capture WHERE staff_id LIKE ?", STAFF_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM audio_asset WHERE owner_staff_id LIKE ?", STAFF_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM alert WHERE event_id LIKE ?", ALERT_EVENT_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM visit WHERE staff_id LIKE ?", STAFF_PREFIX + "%");
  }

  // --- 정상 접수 ---

  @Test
  void fixtureIsAcceptedAndStoredAsSent() throws Exception {
    insertAudio(FIXTURE_AUDIO_ID, staffId, "READY", 15_000L);

    UUID captureId =
        captureIdOf(postCapture(fixture(), nurseToken).andExpect(status().isAccepted()));

    Capture capture = captureRepository.findById(captureId).orElseThrow();
    assertThat(capture.getStaffId()).isEqualTo(staffId);
    assertThat(capture.getClientCaptureId()).isEqualTo(FIXTURE_CLIENT_CAPTURE_ID);
    assertThat(capture.getAudioAssetId()).isEqualTo(FIXTURE_AUDIO_ID);
    assertThat(capture.getTemplateType()).isEqualTo(TemplateType.ROUNDING);
    assertThat(capture.getCapturedAt()).isEqualTo(Instant.parse("2026-11-03T05:12:30Z"));
    assertThat(capture.getAlertId()).isNull();
    // - 접수 간호사 병동은 JWT 값 그대로(초안 알림·미처리 목록 기준)
    assertThat(capture.getWardId()).isEqualTo("ward-3");
    assertThat(candidateTagRepository.findByCaptureIdOrderByCandidateOrder(captureId))
        .extracting(CaptureCandidateTag::getCandidateOrder, CaptureCandidateTag::getTagId)
        .containsExactly(tuple(1, "patient-tag-01"), tuple(2, "patient-tag-02"));
    assertThat(utteranceRepository.findByCaptureIdOrderBySequence(captureId))
        .extracting(
            Utterance::getSequence,
            Utterance::getSpeakerLabel,
            Utterance::getSpeaker,
            Utterance::getText,
            Utterance::getStartMs,
            Utterance::getEndMs,
            Utterance::getConfidence)
        .containsExactly(
            tuple(1, "SPEAKER_1", Speaker.NURSE, "어르신, 밤사이 불편한 데 있으셨어요?", 0L, 3200L, 0.97),
            tuple(2, "SPEAKER_2", Speaker.PATIENT, "오늘 아침부터 머리가 아파요.", 3400L, 7100L, 0.94));
    assertThat(acceptedCaptures.count(captureId)).isEqualTo(1);
  }

  /** 미등록 태그는 #322 가 판단하므로 접수에서는 거르지 않고 보낸 순서 그대로 남긴다. */
  @Test
  void unregisteredTagsAreKeptInTheOrderSent() throws Exception {
    ObjectNode body = request(readyAudio(staffId));
    tags(body, "unregistered-tag-99", "patient-tag-01");

    UUID captureId = captureIdOf(postCapture(body, nurseToken).andExpect(status().isAccepted()));

    assertThat(candidateTagRepository.findByCaptureIdOrderByCandidateOrder(captureId))
        .extracting(CaptureCandidateTag::getCandidateOrder, CaptureCandidateTag::getTagId)
        .containsExactly(tuple(1, "unregistered-tag-99"), tuple(2, "patient-tag-01"));
  }

  @Test
  void noCandidatesIsAccepted() throws Exception {
    ObjectNode body = request(readyAudio(staffId));
    tags(body);

    UUID captureId = captureIdOf(postCapture(body, nurseToken).andExpect(status().isAccepted()));

    assertThat(candidateTagRepository.findByCaptureIdOrderByCandidateOrder(captureId)).isEmpty();
  }

  @Test
  void utteranceEndingExactlyAtTheAudioEndIsAccepted() throws Exception {
    ObjectNode body =
        request(insertAudio(UUID.randomUUID(), staffId, "READY", FIXTURE_LAST_END_MS));

    postCapture(body, nurseToken).andExpect(status().isAccepted());
  }

  @Test
  void fallFollowupIsStoredWithItsAlert() throws Exception {
    UUID alertId = insertAlert();
    ObjectNode body = request(readyAudio(staffId));
    body.put("templateType", "FALL_FOLLOWUP");
    body.put("alertId", alertId.toString());
    body.put("visitId", arrival(staffId, alertId).toString());

    UUID captureId = captureIdOf(postCapture(body, nurseToken).andExpect(status().isAccepted()));

    Capture capture = captureRepository.findById(captureId).orElseThrow();
    assertThat(capture.getTemplateType()).isEqualTo(TemplateType.FALL_FOLLOWUP);
    assertThat(capture.getAlertId()).isEqualTo(alertId);
  }

  /** 한 경보에는 첫 후속 기록만 붙는다. 같은 태그의 다음 방문 구술은 일반 라운딩으로 받는다 */
  @Test
  void secondFollowupForTheSameAlertIsStoredAsRounding() throws Exception {
    UUID alertId = insertAlert();
    UUID visitId = arrival(staffId, alertId);
    ObjectNode first = request(readyAudio(staffId));
    first.put("templateType", "FALL_FOLLOWUP");
    first.put("alertId", alertId.toString());
    first.put("visitId", visitId.toString());
    UUID firstId = captureIdOf(postCapture(first, nurseToken).andExpect(status().isAccepted()));

    ObjectNode second = request(readyAudio(staffId));
    second.put("templateType", "FALL_FOLLOWUP");
    second.put("alertId", alertId.toString());
    second.put("visitId", visitId.toString());
    UUID secondId = captureIdOf(postCapture(second, nurseToken).andExpect(status().isAccepted()));

    assertThat(captureRepository.findById(firstId).orElseThrow().getAlertId()).isEqualTo(alertId);
    Capture rounding = captureRepository.findById(secondId).orElseThrow();
    assertThat(rounding.getTemplateType()).isEqualTo(TemplateType.ROUNDING);
    assertThat(rounding.getAlertId()).isNull();
  }

  /** 방문 ID 없는 구술(구 버전 앱)은 낙상에 대응한 방문인지 알 수 없어 일반 라운딩으로 받는다 */
  @Test
  void followupWithoutAVisitIsStoredAsRounding() throws Exception {
    UUID alertId = insertAlert();
    ObjectNode body = request(readyAudio(staffId));
    body.put("templateType", "FALL_FOLLOWUP");
    body.put("alertId", alertId.toString());

    Capture capture =
        captureRepository
            .findById(captureIdOf(postCapture(body, nurseToken).andExpect(status().isAccepted())))
            .orElseThrow();
    assertThat(capture.getTemplateType()).isEqualTo(TemplateType.ROUNDING);
    assertThat(capture.getAlertId()).isNull();
  }

  /** 경보가 열려 있어도 낙상 뒤 다른 방문이 먼저 왔으면 나중 방문 구술은 붙지 않는다 */
  @Test
  void laterVisitAfterAnotherArrivalIsStoredAsRounding() throws Exception {
    UUID alertId = insertAlert();
    Instant fell = occurredAt(alertId);
    insertVisit(newStaffId(), fell.plusSeconds(30), fell.plusSeconds(300));
    UUID later = insertVisit(staffId, fell.plusSeconds(3600), null);
    ObjectNode body = request(readyAudio(staffId));
    body.put("templateType", "FALL_FOLLOWUP");
    body.put("alertId", alertId.toString());
    body.put("visitId", later.toString());

    Capture capture =
        captureRepository
            .findById(captureIdOf(postCapture(body, nurseToken).andExpect(status().isAccepted())))
            .orElseThrow();
    assertThat(capture.getTemplateType()).isEqualTo(TemplateType.ROUNDING);
    assertThat(capture.getAlertId()).isNull();
  }

  /** 낙상 순간 곁에 있던 방문(낙상 전 시작)의 구술은 그 뒤 다른 방문이 있어도 후속 기록이다 */
  @Test
  void visitAlreadyThereWhenThePatientFellIsAFollowup() throws Exception {
    UUID alertId = insertAlert();
    Instant fell = occurredAt(alertId);
    UUID beside = insertVisit(staffId, fell.minusSeconds(60), fell.plusSeconds(120));
    insertVisit(newStaffId(), fell.plusSeconds(30), null);
    ObjectNode body = request(readyAudio(staffId));
    body.put("templateType", "FALL_FOLLOWUP");
    body.put("alertId", alertId.toString());
    body.put("visitId", beside.toString());

    Capture capture =
        captureRepository
            .findById(captureIdOf(postCapture(body, nurseToken).andExpect(status().isAccepted())))
            .orElseThrow();
    assertThat(capture.getTemplateType()).isEqualTo(TemplateType.FALL_FOLLOWUP);
    assertThat(capture.getAlertId()).isEqualTo(alertId);
  }

  /** 낙상 전에 이미 끝난 방문, 다른 간호사의 방문은 대응한 방문이 아니다 */
  @Test
  void endedBeforeTheFallOrAnotherNursesVisitIsStoredAsRounding() throws Exception {
    UUID alertId = insertAlert();
    Instant fell = occurredAt(alertId);
    UUID endedBefore = insertVisit(staffId, fell.minusSeconds(900), fell.minusSeconds(600));
    UUID othersArrival = insertVisit(newStaffId(), fell.plusSeconds(30), null);

    for (UUID visitId : List.of(endedBefore, othersArrival)) {
      ObjectNode body = request(readyAudio(staffId));
      body.put("templateType", "FALL_FOLLOWUP");
      body.put("alertId", alertId.toString());
      body.put("visitId", visitId.toString());
      Capture capture =
          captureRepository
              .findById(captureIdOf(postCapture(body, nurseToken).andExpect(status().isAccepted())))
              .orElseThrow();
      assertThat(capture.getTemplateType()).isEqualTo(TemplateType.ROUNDING);
    }
  }

  /** 이상행동 경보에 낙상 기록이 붙으면 확정 때 결과가 FALL 이 된다 */
  @Test
  void fallFollowupForABehaviorAlertIsRejected() throws Exception {
    UUID alertId = insertAlert("BEHAVIOR", null);
    ObjectNode body = request(readyAudio(staffId));
    body.put("templateType", "FALL_FOLLOWUP");
    body.put("alertId", alertId.toString());

    postCapture(body, nurseToken)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_ALERT_NOT_FALL_TYPE"));
    assertThat(captureCountOf(staffId)).isZero();
  }

  /** 환자 미확인 경보는 태그로만 맞출 수 있다. 다른 태그 곁의 구술은 붙이지 않는다 */
  @Test
  void fallFollowupForAnUnknownPatientAlertNeedsItsTag() throws Exception {
    UUID alertId = insertAlert("FALL_SUSPECT", "patient-tag-77");
    ObjectNode body = request(readyAudio(staffId));
    body.put("templateType", "FALL_FOLLOWUP");
    body.put("alertId", alertId.toString());

    postCapture(body, nurseToken)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_ALERT_TAG_MISMATCH"));
    assertThat(captureCountOf(staffId)).isZero();
  }

  /** 오경보로 닫힌 경보에 후처리 접수를 받으면 확정도 폐기도 못 하는 초안이 남는다 */
  @Test
  void fallFollowupForANotFallAlertIsRejected() throws Exception {
    UUID alertId = insertNotFallAlert();
    ObjectNode body = request(readyAudio(staffId));
    body.put("templateType", "FALL_FOLLOWUP");
    body.put("alertId", alertId.toString());

    postCapture(body, nurseToken)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_ALERT_NOT_FALL"));
    assertThat(captureCountOf(staffId)).isZero();
  }

  /** 현장 확인 전에 받은 접수는 그 뒤 NOT_FALL 로 닫혀도 재전송이 처음 접수를 돌려준다 */
  @Test
  void retransmissionAfterTheAlertBecameNotFallReturnsTheFirstCapture() throws Exception {
    UUID alertId = insertAlert();
    ObjectNode body = request(readyAudio(staffId));
    body.put("templateType", "FALL_FOLLOWUP");
    body.put("alertId", alertId.toString());
    body.put("visitId", arrival(staffId, alertId).toString());
    UUID first = captureIdOf(postCapture(body, nurseToken).andExpect(status().isAccepted()));

    jdbcTemplate.update(
        "UPDATE alert SET status = 'CLOSED', result = 'NOT_FALL', confirmed_at = now(),"
            + " closed_at = now() WHERE id = ?",
        alertId);

    UUID again = captureIdOf(postCapture(body, nurseToken).andExpect(status().isAccepted()));
    assertThat(again).isEqualTo(first);
    assertThat(captureCountOf(staffId)).isEqualTo(1);
  }

  // --- 재전송·동시 요청 ---

  @Test
  void retransmissionReturnsTheFirstCaptureWithoutStoringAgain() throws Exception {
    ObjectNode body = request(readyAudio(staffId));

    UUID first = captureIdOf(postCapture(body, nurseToken).andExpect(status().isAccepted()));
    UUID second = captureIdOf(postCapture(body, nurseToken).andExpect(status().isAccepted()));
    // 같은 멱등키면 본문이 달라도 처음 접수를 돌려준다
    ObjectNode changed = body.deepCopy();
    tags(changed, "patient-tag-09");
    UUID third = captureIdOf(postCapture(changed, nurseToken).andExpect(status().isAccepted()));
    // - 다른 병동 토큰으로 재전송해도 처음 병동 유지
    UUID fourth = captureService.accept(staffId, "ward-9", toRequest(body));

    assertThat(second).isEqualTo(first);
    assertThat(third).isEqualTo(first);
    assertThat(fourth).isEqualTo(first);
    assertThat(captureRepository.findById(first).orElseThrow().getWardId()).isEqualTo("ward-3");
    assertThat(captureCountOf(staffId)).isEqualTo(1);
    assertThat(candidateTagRepository.findByCaptureIdOrderByCandidateOrder(first))
        .extracting(CaptureCandidateTag::getTagId)
        .containsExactly("patient-tag-01", "patient-tag-02");
    assertThat(utteranceRepository.findByCaptureIdOrderBySequence(first)).hasSize(2);
    assertThat(acceptedCaptures.count(first)).isEqualTo(1);
  }

  /** 다른 직원이 같은 clientCaptureId 를 쓰면 별개 접수다(멱등키는 직원별). */
  @Test
  void sameClientCaptureIdFromAnotherStaffIsASeparateCapture() throws Exception {
    String otherStaff = newStaffId();
    ObjectNode mine = request(readyAudio(staffId));
    ObjectNode theirs = request(readyAudio(otherStaff));
    theirs.put("clientCaptureId", mine.get("clientCaptureId").asString());

    UUID first = captureIdOf(postCapture(mine, nurseToken).andExpect(status().isAccepted()));
    UUID second =
        captureIdOf(
            postCapture(theirs, tokenOf(otherStaff, "NURSE")).andExpect(status().isAccepted()));

    assertThat(second).isNotEqualTo(first);
  }

  @Test
  void concurrentRetransmissionsMakeOneCapture() throws Exception {
    CaptureCreateRequest request = toRequest(request(readyAudio(staffId)));

    List<Outcome> outcomes =
        runTogether(8, () -> captureService.accept(staffId, "ward-3", request));

    assertThat(outcomes).allSatisfy(o -> assertThat(o.error()).isNull());
    UUID captureId = outcomes.get(0).captureId();
    assertThat(outcomes).extracting(Outcome::captureId).containsOnly(captureId);
    assertThat(captureCountOf(staffId)).isEqualTo(1);
    assertThat(utteranceRepository.findByCaptureIdOrderBySequence(captureId)).hasSize(2);
    assertThat(acceptedCaptures.count(captureId)).isEqualTo(1);
  }

  // 포트폴리오 검증: 같은 clientCaptureId 로 20건이 동시에 들어와도 캡처는 하나
  @Test
  void twentyConcurrentRetransmissionsStillMakeOneCapture() throws Exception {
    CaptureCreateRequest request = toRequest(request(readyAudio(staffId)));

    List<Outcome> outcomes =
        runTogether(20, () -> captureService.accept(staffId, "ward-3", request));

    assertThat(outcomes).allSatisfy(o -> assertThat(o.error()).isNull());
    UUID captureId = outcomes.get(0).captureId();
    assertThat(outcomes).extracting(Outcome::captureId).containsOnly(captureId);
    assertThat(captureCountOf(staffId)).isEqualTo(1);
    assertThat(acceptedCaptures.count(captureId)).isEqualTo(1);
  }

  @Test
  void sameAudioWithAnotherKeyIsConflict() throws Exception {
    UUID audioId = readyAudio(staffId);
    postCapture(request(audioId), nurseToken).andExpect(status().isAccepted());

    postCapture(request(audioId), nurseToken)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_AUDIO_ALREADY_USED"));
    assertThat(captureCountOf(staffId)).isEqualTo(1);
  }

  @Test
  void sameAudioRacingWithDifferentKeysLetsOnlyOneThrough() throws Exception {
    UUID audioId = readyAudio(staffId);

    List<Outcome> outcomes =
        runTogether(8, () -> captureService.accept(staffId, "ward-3", toRequest(request(audioId))));

    assertThat(outcomes).filteredOn(o -> o.error() == null).hasSize(1);
    assertThat(outcomes)
        .filteredOn(o -> o.error() != null)
        .allSatisfy(
            o ->
                assertThat(o.error())
                    .isInstanceOfSatisfying(
                        BusinessException.class,
                        e ->
                            assertThat(e.getErrorCode())
                                .isEqualTo(ErrorCode.CHARTING_AUDIO_ALREADY_USED)));
    assertThat(captureCountOf(staffId)).isEqualTo(1);
  }

  /** 부모 Capture 를 flush 한 뒤 자식 제약조건에서 실패해도 전체가 롤백되고 접수 이벤트가 남지 않아야 한다. */
  @Test
  void childConstraintFailureRollsBackTheWholeCaptureAndEvent() throws Exception {
    ObjectNode body = request(readyAudio(staffId));
    // Controller 의 @Valid 를 우회해 DB 자식 제약조건 실패를 강제로 만든다.
    tags(body, "patient-tag-01", "patient-tag-01");
    int eventsBefore = acceptedCaptures.total();

    assertThatThrownBy(() -> captureService.accept(staffId, "ward-3", toRequest(body)))
        .isInstanceOf(DataIntegrityViolationException.class);

    assertThat(captureCountOf(staffId)).isZero();
    assertThat(acceptedCaptures.total()).isEqualTo(eventsBefore);
  }

  // --- 음성·경보 검증 ---

  @Test
  void audioOfAnotherStaffIsForbidden() throws Exception {
    UUID othersAudio = readyAudio(newStaffId());

    postCapture(request(othersAudio), nurseToken)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CHARTING_AUDIO_NOT_OWNED"));
    assertThat(captureCountOf(staffId)).isZero();
  }

  @Test
  void unknownAudioIsNotFound() throws Exception {
    postCapture(request(UUID.randomUUID()), nurseToken)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CHARTING_AUDIO_NOT_FOUND"));
  }

  @Test
  void audioStillUploadingIsConflict() throws Exception {
    UUID pending = insertAudio(UUID.randomUUID(), staffId, "UPLOAD_PENDING", null);

    postCapture(request(pending), nurseToken)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_AUDIO_NOT_READY"));
  }

  @Test
  void failedAudioIsConflict() throws Exception {
    UUID failed = insertAudio(UUID.randomUUID(), staffId, "FAILED", null);

    postCapture(request(failed), nurseToken)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_AUDIO_NOT_READY"));
  }

  @Test
  void unusedExpiredAudioTellsTheAppItMayReuploadWithANewId() throws Exception {
    UUID expired = readyAudio(staffId);
    jdbcTemplate.update(
        "UPDATE audio_asset SET status = 'DELETED', deleted_at = now(), deleted_by = ? WHERE id = ?",
        AudioAsset.UNUSED_DELETED_BY,
        expired);

    postCapture(request(expired), nurseToken)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_AUDIO_EXPIRED"));
  }

  @Test
  void discardedAudioCannotBeRecreatedByTheApp() throws Exception {
    UUID discarded = readyAudio(staffId);
    jdbcTemplate.update(
        "UPDATE audio_asset SET status = 'DELETED', deleted_at = now(), deleted_by = ? WHERE id = ?",
        staffId,
        discarded);

    postCapture(request(discarded), nurseToken)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_AUDIO_DELETED"));
  }

  @Test
  void utteranceBeyondTheAudioIsRejectedAndNothingIsStored() throws Exception {
    ObjectNode body =
        request(insertAudio(UUID.randomUUID(), staffId, "READY", FIXTURE_LAST_END_MS - 1));

    postCapture(body, nurseToken)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CHARTING_UTTERANCE_OUT_OF_AUDIO"))
        .andExpect(jsonPath("$.details.sequence").value(2))
        .andExpect(jsonPath("$.details.durationMs").value(FIXTURE_LAST_END_MS - 1));
    assertThat(captureCountOf(staffId)).isZero();
  }

  @Test
  void fallFollowupWithAnUnknownAlertIsNotFound() throws Exception {
    ObjectNode body = request(readyAudio(staffId));
    body.put("templateType", "FALL_FOLLOWUP");
    body.put("alertId", UUID.randomUUID().toString());

    postCapture(body, nurseToken)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("ALERT_NOT_FOUND"));
  }

  // --- 요청 본문 검증(400) ---

  @Test
  void duplicateCandidateTagsAreRejected() throws Exception {
    ObjectNode body = request(readyAudio(staffId));
    tags(body, "patient-tag-01", "patient-tag-01");

    expectInvalid(body);
  }

  @Test
  void roundingWithAnAlertIsRejected() throws Exception {
    ObjectNode body = request(readyAudio(staffId));
    body.put("alertId", UUID.randomUUID().toString());

    expectInvalid(body);
  }

  @Test
  void fallFollowupWithoutAnAlertIsRejected() throws Exception {
    ObjectNode body = request(readyAudio(staffId));
    body.put("templateType", "FALL_FOLLOWUP");

    expectInvalid(body);
  }

  @Test
  void captureWithoutUtterancesIsRejected() throws Exception {
    ObjectNode body = request(readyAudio(staffId));
    body.putArray("utterances");

    expectInvalid(body);
  }

  @Test
  void utteranceEndingBeforeItStartsIsRejected() throws Exception {
    ObjectNode body = request(readyAudio(staffId));
    utterance(body, 0).put("startMs", 8000).put("endMs", 7000);

    expectInvalid(body);
  }

  @Test
  void captureWithoutAnAudioAssetIdIsRejected() throws Exception {
    ObjectNode body = request(readyAudio(staffId));
    body.putObject("audio");

    expectInvalid(body);
  }

  @Test
  void sequencesNotStartingAtOneAreRejected() throws Exception {
    ObjectNode body = request(readyAudio(staffId));
    utterance(body, 0).put("sequence", 2);
    utterance(body, 1).put("sequence", 3);

    expectInvalid(body);
  }

  @Test
  void startTimesGoingBackAreRejected() throws Exception {
    ObjectNode body = request(readyAudio(staffId));
    utterance(body, 0).put("startMs", 5000).put("endMs", 6000);

    expectInvalid(body);
  }

  // --- 인증·역할 ---

  @Test
  void withoutATokenIsUnauthorized() throws Exception {
    mockMvc
        .perform(post("/api/captures").contentType(MediaType.APPLICATION_JSON).content(fixture()))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
  }

  /** 역할 검사가 본문 검증보다 먼저라, 잘못된 본문이어도 400 이 아니라 403 이다. */
  @Test
  void otherRolesAreForbiddenBeforeTheBodyIsChecked() throws Exception {
    mockMvc
        .perform(
            post("/api/captures")
                .header("Authorization", "Bearer " + tokenOf(newStaffId(), "HEAD_NURSE"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
  }

  // --- OpenAPI ---

  @Test
  void openApiHasAnExampleForEveryOutcome() throws Exception {
    String responses = "$.paths['/api/captures'].post.responses";
    String problem = "content['application/problem+json'].examples.";
    mockMvc
        .perform(get("/v3/api-docs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath(responses + "['202'].content['application/json'].examples").exists())
        .andExpect(jsonPath(responses + "['400']." + problem + "COMMON_INVALID_REQUEST").exists())
        .andExpect(
            jsonPath(responses + "['400']." + problem + "CHARTING_UTTERANCE_OUT_OF_AUDIO").exists())
        .andExpect(jsonPath(responses + "['401']." + problem + "COMMON_UNAUTHORIZED").exists())
        .andExpect(jsonPath(responses + "['403']." + problem + "COMMON_FORBIDDEN").exists())
        .andExpect(jsonPath(responses + "['403']." + problem + "CHARTING_AUDIO_NOT_OWNED").exists())
        .andExpect(jsonPath(responses + "['404']." + problem + "CHARTING_AUDIO_NOT_FOUND").exists())
        .andExpect(jsonPath(responses + "['404']." + problem + "ALERT_NOT_FOUND").exists())
        .andExpect(jsonPath(responses + "['409']." + problem + "CHARTING_AUDIO_NOT_READY").exists())
        .andExpect(jsonPath(responses + "['409']." + problem + "CHARTING_AUDIO_EXPIRED").exists())
        .andExpect(jsonPath(responses + "['409']." + problem + "CHARTING_AUDIO_DELETED").exists())
        .andExpect(jsonPath(responses + "['409']." + problem + "CHARTING_ALERT_NOT_FALL").exists())
        .andExpect(
            jsonPath(responses + "['409']." + problem + "CHARTING_AUDIO_ALREADY_USED").exists());
  }

  /** Android 에 주는 fixture 와 Swagger 요청 예제가 어긋나지 않게 한다. */
  @Test
  void openApiRequestExampleIsTheAndroidFixture() throws Exception {
    String docs =
        mockMvc
            .perform(get("/v3/api-docs"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);

    JsonNode example =
        JSON.readTree(docs)
            .at(
                "/paths/~1api~1captures/post/requestBody/content/application~1json/examples/rounding/value");
    if (example.isString()) {
      example = JSON.readTree(example.asString());
    }

    assertThat(withoutNulls(example)).isEqualTo(withoutNulls(JSON.readTree(fixture())));
  }

  @Test
  void validationHelpersAreHiddenFromOpenApi() throws Exception {
    String request = "$.components.schemas.CaptureCreateRequest.properties.";
    mockMvc
        .perform(get("/v3/api-docs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath(request + "utteranceSequenceValid").doesNotExist())
        .andExpect(jsonPath(request + "utteranceStartOrderValid").doesNotExist())
        .andExpect(jsonPath(request + "candidateTagIdsUnique").doesNotExist())
        .andExpect(jsonPath(request + "alertIdMatchingTemplate").doesNotExist())
        .andExpect(
            jsonPath("$.components.schemas.UtteranceDto.properties.timeRangeValid").doesNotExist());
  }

  // --- 도움 메서드 ---

  private ResultActions postCapture(Object body, String token) throws Exception {
    return mockMvc.perform(
        post("/api/captures")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body instanceof String text ? text : JSON.writeValueAsString(body)));
  }

  private void expectInvalid(ObjectNode body) throws Exception {
    postCapture(body, nurseToken)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    assertThat(captureCountOf(staffId)).isZero();
  }

  private static UUID captureIdOf(ResultActions result) throws Exception {
    String body = result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    return UUID.fromString(JSON.readTree(body).get("captureId").asString());
  }

  private static String fixture() throws Exception {
    return new ClassPathResource(FIXTURE).getContentAsString(StandardCharsets.UTF_8);
  }

  /** fixture 를 바탕으로 새 멱등키와 지정한 음성을 넣은 요청. */
  private static ObjectNode request(UUID audioAssetId) throws Exception {
    ObjectNode body = (ObjectNode) JSON.readTree(fixture());
    body.put("clientCaptureId", UUID.randomUUID().toString());
    body.putObject("audio").put("audioAssetId", audioAssetId.toString());
    return body;
  }

  private static void tags(ObjectNode body, String... tagIds) {
    ArrayNode tags = body.putArray("candidateTagIds");
    for (String tagId : tagIds) {
      tags.add(tagId);
    }
  }

  private static ObjectNode utterance(ObjectNode body, int index) {
    return (ObjectNode) body.get("utterances").get(index);
  }

  private static CaptureCreateRequest toRequest(ObjectNode body) {
    return JSON.treeToValue(body, CaptureCreateRequest.class);
  }

  private String tokenOf(String staff, String role) {
    return tokenService
        .issue(new NurseRef(staff, "테스트 간호사", role, "ward-3", Shift.DAY), Instant.now())
        .value();
  }

  private static String newStaffId() {
    return STAFF_PREFIX + UUID.randomUUID();
  }

  private UUID readyAudio(String owner) {
    return insertAudio(UUID.randomUUID(), owner, "READY", 15_000L);
  }

  private UUID insertAudio(UUID id, String owner, String status, Long durationMs) {
    jdbcTemplate.update(
        """
        INSERT INTO audio_asset
            (id, owner_staff_id, client_upload_id, object_key, mime_type, size_bytes, duration_ms,
             checksum, status)
        VALUES (?, ?, ?, ?, 'audio/mp4', 1024, ?, '47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=', ?)
        """,
        id,
        owner,
        UUID.randomUUID(),
        "recordings/" + id + ".m4a",
        durationMs,
        status);
    return id;
  }

  /** 환자 미확인 낙상 경보. 태그는 요청 기본 후보(patient-tag-01)와 같다 */
  private UUID insertAlert() {
    return insertAlert("FALL_SUSPECT", "patient-tag-01");
  }

  private UUID insertAlert(String type, String tagId) {
    return jdbcTemplate.queryForObject(
        """
        INSERT INTO alert (event_id, type, status, source, occurred_at, tag_id)
        VALUES (?, ?, 'OPEN', 'AUTO', now(), ?)
        RETURNING id
        """,
        UUID.class,
        ALERT_EVENT_PREFIX + UUID.randomUUID(),
        type,
        tagId);
  }

  private UUID insertNotFallAlert() {
    return jdbcTemplate.queryForObject(
        """
        INSERT INTO alert (event_id, type, status, source, occurred_at, result, confirmed_at, closed_at)
        VALUES (?, 'FALL', 'CLOSED', 'AUTO', now(), 'NOT_FALL', now(), now())
        RETURNING id
        """,
        UUID.class,
        ALERT_EVENT_PREFIX + UUID.randomUUID());
  }

  private Instant occurredAt(UUID alertId) {
    return jdbcTemplate
        .queryForObject("SELECT occurred_at FROM alert WHERE id = ?", Timestamp.class, alertId)
        .toInstant();
  }

  /** 낙상 뒤 그 태그에 처음 온 이 간호사의 열린 방문 */
  private UUID arrival(String staff, UUID alertId) {
    return insertVisit(staff, occurredAt(alertId).plusSeconds(30), null);
  }

  /** 테스트 경보 태그(patient-tag-01) 곁 방문. endedAt 이 null 이면 열린 방문 */
  private UUID insertVisit(String staff, Instant startedAt, Instant endedAt) {
    return jdbcTemplate.queryForObject(
        """
        INSERT INTO visit (staff_id, tag_id, started_at, ended_at, end_type, source)
        VALUES (?, 'patient-tag-01', ?, ?, ?, 'AUTO')
        RETURNING id
        """,
        UUID.class,
        staff,
        Timestamp.from(startedAt),
        endedAt == null ? null : Timestamp.from(endedAt),
        endedAt == null ? null : "REQUESTED");
  }

  private int captureCountOf(String staff) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM capture WHERE staff_id = ?", Integer.class, staff);
  }

  /** 문서 생성기가 null 필드를 빼더라도 같은 요청으로 본다. */
  private static JsonNode withoutNulls(JsonNode node) {
    if (node instanceof ObjectNode object) {
      ObjectNode copy = object.deepCopy();
      Iterator<Map.Entry<String, JsonNode>> fields = copy.properties().iterator();
      List<String> nulls = new ArrayList<>();
      while (fields.hasNext()) {
        Map.Entry<String, JsonNode> field = fields.next();
        if (field.getValue().isNull()) {
          nulls.add(field.getKey());
        } else {
          copy.set(field.getKey(), withoutNulls(field.getValue()));
        }
      }
      nulls.forEach(copy::remove);
      return copy;
    }
    if (node instanceof ArrayNode array) {
      ArrayNode copy = JSON.createArrayNode();
      array.forEach(element -> copy.add(withoutNulls(element)));
      return copy;
    }
    return node;
  }

  private record Outcome(UUID captureId, Throwable error) {}

  private static List<Outcome> runTogether(int callers, Callable<UUID> call) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(callers);
    try {
      List<Future<UUID>> futures = new ArrayList<>();
      for (int i = 0; i < callers; i++) {
        futures.add(
            pool.submit(
                () -> {
                  start.await();
                  return call.call();
                }));
      }
      start.countDown();
      List<Outcome> outcomes = new ArrayList<>();
      for (Future<UUID> future : futures) {
        try {
          outcomes.add(new Outcome(future.get(), null));
        } catch (ExecutionException e) {
          outcomes.add(new Outcome(null, e.getCause()));
        }
      }
      return outcomes;
    } finally {
      pool.shutdownNow();
    }
  }
}
