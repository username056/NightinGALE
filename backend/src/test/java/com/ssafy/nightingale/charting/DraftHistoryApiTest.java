package com.ssafy.nightingale.charting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.charting.service.DraftQueryService;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 차팅 이력 목록
 *
 * <ul>
 *   <li>환자별·작성자별 조건, 확정·전송·복사 포함, Asia/Seoul 날짜 범위
 *   <li>커서 페이지(겹침·누락 없음, 같은 시각은 draftId 순)
 *   <li>항목의 필드 현재 값·음성 정보, 잘못된 요청 400, permit-all 체인 역할 검사
 * </ul>
 */
class DraftHistoryApiTest extends AbstractIntegrationTest {

  private static final String STAFF_PREFIX = "T617-";
  private static final String PATIENT_PREFIX = "P617-";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  /** 시드 날짜(Asia/Seoul) */
  private static final String DAY = "2026-11-05";

  /** DAY 의 Asia/Seoul 00:00 */
  private static final Instant SEOUL_DAY_START = Instant.parse("2026-11-04T15:00:00Z");

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TokenService tokenService;

  private MockMvc mockMvc;
  private String staffId;
  private String otherStaffId;
  private String patientId;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    staffId = STAFF_PREFIX + UUID.randomUUID();
    otherStaffId = STAFF_PREFIX + "other-" + UUID.randomUUID();
    patientId = PATIENT_PREFIX + UUID.randomUUID();
  }

  @AfterEach
  void cleanUp() {
    jdbcTemplate.update(
        "DELETE FROM draft_field WHERE draft_id IN "
            + "(SELECT d.id FROM draft d JOIN capture c ON c.id=d.capture_id WHERE c.staff_id LIKE ?)",
        STAFF_PREFIX + "%");
    jdbcTemplate.update(
        "DELETE FROM draft WHERE capture_id IN (SELECT id FROM capture WHERE staff_id LIKE ?)",
        STAFF_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM capture WHERE staff_id LIKE ?", STAFF_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM audio_asset WHERE owner_staff_id LIKE ?", STAFF_PREFIX + "%");
  }

  // ---- 조건·상태 ----

  @Test
  void patientHistoryIncludesSentAndCopiedButNotUnassigned() throws Exception {
    Instant at = SEOUL_DAY_START.plusSeconds(3600);
    UUID draft = insertMatchedDraft(insertCapture(staffId, at), "DRAFT", patientId);
    UUID sent = insertMatchedDraft(insertCapture(staffId, at.plusSeconds(60)), "SENT", patientId);
    UUID copied =
        insertMatchedDraft(insertCapture(otherStaffId, at.plusSeconds(120)), "COPIED", patientId);
    insertReviewRequiredDraft(insertCapture(staffId, at.plusSeconds(180)));

    history(params("emrPatientId", patientId, "from", DAY, "to", DAY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(3))
        .andExpect(jsonPath("$.items[0].draftId").value(copied.toString()))
        .andExpect(jsonPath("$.items[0].status").value("COPIED"))
        .andExpect(jsonPath("$.items[0].staffId").value(otherStaffId))
        .andExpect(jsonPath("$.items[1].draftId").value(sent.toString()))
        .andExpect(jsonPath("$.items[1].status").value("SENT"))
        .andExpect(jsonPath("$.items[2].draftId").value(draft.toString()))
        .andExpect(jsonPath("$.nextCursor").value((Object) null));
  }

  @Test
  void mineHasOnlyMyRecordingsIncludingUnassigned() throws Exception {
    Instant at = SEOUL_DAY_START.plusSeconds(3600);
    UUID matched = insertMatchedDraft(insertCapture(staffId, at), "CONFIRMED", patientId);
    UUID unassigned = insertReviewRequiredDraft(insertCapture(staffId, at.plusSeconds(60)));
    insertMatchedDraft(insertCapture(otherStaffId, at.plusSeconds(120)), "DRAFT", patientId);

    history(params("mine", "true", "from", DAY, "to", DAY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.items[0].draftId").value(unassigned.toString()))
        .andExpect(jsonPath("$.items[0].emrPatientId").value((Object) null))
        .andExpect(jsonPath("$.items[0].patientMatchStatus").value("REVIEW_REQUIRED"))
        .andExpect(jsonPath("$.items[1].draftId").value(matched.toString()));
  }

  @Test
  void patientAndMineTogetherAreBothApplied() throws Exception {
    Instant at = SEOUL_DAY_START.plusSeconds(3600);
    UUID mineForPatient = insertMatchedDraft(insertCapture(staffId, at), "DRAFT", patientId);
    insertMatchedDraft(insertCapture(otherStaffId, at.plusSeconds(60)), "DRAFT", patientId);
    insertMatchedDraft(
        insertCapture(staffId, at.plusSeconds(120)), "DRAFT", PATIENT_PREFIX + UUID.randomUUID());

    history(params("emrPatientId", patientId, "mine", "true", "from", DAY, "to", DAY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].draftId").value(mineForPatient.toString()));
  }

  // ---- 기간 ----

  @Test
  void dateRangeIsInclusiveSeoulDays() throws Exception {
    // Seoul 11-04 23:59:59 → 제외
    insertMatchedDraft(insertCapture(staffId, SEOUL_DAY_START.minusSeconds(1)), "DRAFT", patientId);
    UUID first = insertMatchedDraft(insertCapture(staffId, SEOUL_DAY_START), "DRAFT", patientId);
    // Seoul 11-06 23:59:59 → 포함(끝 날짜 포함)
    Instant lastSecond = SEOUL_DAY_START.plusSeconds(2 * 86_400 - 1);
    UUID last = insertMatchedDraft(insertCapture(staffId, lastSecond), "DRAFT", patientId);
    // Seoul 11-07 00:00:00 → 제외
    insertMatchedDraft(
        insertCapture(staffId, SEOUL_DAY_START.plusSeconds(2 * 86_400)), "DRAFT", patientId);

    history(params("emrPatientId", patientId, "from", "2026-11-05", "to", "2026-11-06"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.items[0].draftId").value(last.toString()))
        .andExpect(jsonPath("$.items[1].draftId").value(first.toString()));
  }

  @Test
  void omittedRangeMeansTheLastSevenDaysIncludingToday() throws Exception {
    LocalDate today = LocalDate.now(DraftQueryService.HOSPITAL_ZONE);
    UUID now = insertMatchedDraft(insertCapture(staffId, Instant.now()), "DRAFT", patientId);
    UUID sixDaysAgo =
        insertMatchedDraft(insertCapture(staffId, noonOf(today.minusDays(6))), "DRAFT", patientId);
    insertMatchedDraft(insertCapture(staffId, noonOf(today.minusDays(7))), "DRAFT", patientId);

    history(params("emrPatientId", patientId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.items[0].draftId").value(now.toString()))
        .andExpect(jsonPath("$.items[1].draftId").value(sixDaysAgo.toString()));
  }

  // ---- 커서 ----

  /** 같은 구술 시각 두 건이 페이지 경계에 걸쳐도 겹치거나 빠지지 않는지(같은 시각은 draftId 순) */
  @Test
  void cursorPagesWithoutOverlapOrGap() throws Exception {
    Instant at = SEOUL_DAY_START.plusSeconds(3600);
    List<UUID> inserted = new ArrayList<>();
    inserted.add(insertMatchedDraft(insertCapture(staffId, at), "DRAFT", patientId));
    inserted.add(insertMatchedDraft(insertCapture(staffId, at.plusSeconds(60)), "SENT", patientId));
    inserted.add(
        insertMatchedDraft(insertCapture(staffId, at.plusSeconds(120)), "DRAFT", patientId));
    inserted.add(
        insertMatchedDraft(insertCapture(staffId, at.plusSeconds(120)), "COPIED", patientId));
    inserted.add(
        insertMatchedDraft(insertCapture(staffId, at.plusSeconds(180)), "CONFIRMED", patientId));
    List<String> sameTime = inserted.subList(2, 4).stream().map(UUID::toString).sorted().toList();

    List<String> seen = new ArrayList<>();
    String cursor = null;
    int pages = 0;
    do {
      MockHttpServletRequestBuilder request =
          params("emrPatientId", patientId, "from", DAY, "to", DAY, "size", "2");
      if (cursor != null) {
        request.param("cursor", cursor);
      }
      JsonNode body = body(history(request).andExpect(status().isOk()));
      body.get("items").forEach(item -> seen.add(item.get("draftId").asString()));
      JsonNode next = body.get("nextCursor");
      cursor = next == null || next.isNull() ? null : next.asString();
      pages++;
    } while (cursor != null && pages < 10);

    assertThat(pages).isEqualTo(3);
    assertThat(seen).hasSize(5).doesNotHaveDuplicates();
    assertThat(seen)
        .containsExactly(
            inserted.get(4).toString(),
            sameTime.get(0),
            sameTime.get(1),
            inserted.get(1).toString(),
            inserted.get(0).toString());
  }

  /** 다음 페이지는 커서에 담긴 첫 페이지 기간을 씀. 넘기는 중 자정이 지나 기본 기간이 바뀌어도 그대로 */
  @Test
  void cursorKeepsTheFirstPageWindow() throws Exception {
    Instant at = SEOUL_DAY_START.plusSeconds(3600);
    UUID older = insertMatchedDraft(insertCapture(staffId, at), "DRAFT", patientId);
    UUID newer = insertMatchedDraft(insertCapture(staffId, at.plusSeconds(60)), "SENT", patientId);

    JsonNode first =
        body(
            history(params("emrPatientId", patientId, "from", DAY, "to", DAY, "size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value(DAY))
                .andExpect(jsonPath("$.to").value(DAY))
                .andExpect(jsonPath("$.items[0].draftId").value(newer.toString())));

    // - from·to 를 빼면 기본 기간(최근 7일)이지만 커서의 기간(DAY)이 우선
    history(params("emrPatientId", patientId, "cursor", first.get("nextCursor").asString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.from").value(DAY))
        .andExpect(jsonPath("$.to").value(DAY))
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].draftId").value(older.toString()))
        .andExpect(jsonPath("$.nextCursor").value((Object) null));
  }

  /** 첫 페이지와 다른 조건(환자·mine)으로 커서를 쓰면 중간부터 읽게 되므로 400 */
  @Test
  void cursorFromAnotherFilterIs400() throws Exception {
    Instant at = SEOUL_DAY_START.plusSeconds(3600);
    insertMatchedDraft(insertCapture(staffId, at), "DRAFT", patientId);
    insertMatchedDraft(insertCapture(staffId, at.plusSeconds(60)), "DRAFT", patientId);

    String cursor =
        body(history(params("emrPatientId", patientId, "from", DAY, "to", DAY, "size", "1"))
                .andExpect(status().isOk()))
            .get("nextCursor")
            .asString();

    List<MockHttpServletRequestBuilder> changed =
        List.of(
            params("emrPatientId", PATIENT_PREFIX + UUID.randomUUID(), "cursor", cursor),
            params("mine", "true", "cursor", cursor),
            params("emrPatientId", patientId, "mine", "true", "cursor", cursor));
    for (MockHttpServletRequestBuilder request : changed) {
      history(request)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    }
    history(params("emrPatientId", patientId, "cursor", cursor)).andExpect(status().isOk());
  }

  // ---- 항목 ----

  @Test
  void itemHasCurrentFieldValuesAndAudioWithoutUtterancesOrAiFields() throws Exception {
    UUID ready = insertCapture(staffId, SEOUL_DAY_START.plusSeconds(3600));
    UUID draftId = insertMatchedDraft(ready, "SENT", patientId);
    insertField(draftId, "focus", "오심");
    insertField(draftId, "response", "30분 후 호전");
    UUID failedAudio = insertCapture(staffId, SEOUL_DAY_START.plusSeconds(7200), "FAILED");
    insertMatchedDraft(failedAudio, "DRAFT", patientId);

    history(params("emrPatientId", patientId, "from", DAY, "to", DAY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].captureId").value(failedAudio.toString()))
        .andExpect(jsonPath("$.items[0].audio.available").value(false))
        .andExpect(jsonPath("$.items[1].captureId").value(ready.toString()))
        .andExpect(jsonPath("$.items[1].templateType").value("ROUNDING"))
        .andExpect(jsonPath("$.items[1].confirmedAt").exists())
        .andExpect(jsonPath("$.items[1].fields.length()").value(4))
        .andExpect(jsonPath("$.items[1].fields[0].fieldKey").value("focus"))
        .andExpect(jsonPath("$.items[1].fields[0].value").value("오심"))
        .andExpect(jsonPath("$.items[1].fields[2].value").value((Object) null))
        .andExpect(jsonPath("$.items[1].fields[3].value").value("30분 후 호전"))
        .andExpect(jsonPath("$.items[1].audio.audioAssetId").exists())
        .andExpect(jsonPath("$.items[1].audio.available").value(true))
        .andExpect(jsonPath("$.items[1].audio.durationMs").value(15000))
        .andExpect(jsonPath("$.items[1].utterances").doesNotExist())
        .andExpect(jsonPath("$.items[1].aiFields").doesNotExist());
  }

  @Test
  void unknownPatientIsEmpty() throws Exception {
    history(params("emrPatientId", PATIENT_PREFIX + "none-" + UUID.randomUUID()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(0))
        .andExpect(jsonPath("$.nextCursor").value((Object) null));
  }

  // ---- 잘못된 요청 ----

  @Test
  void invalidQueriesAre400() throws Exception {
    List<MockHttpServletRequestBuilder> invalid =
        List.of(
            params(),
            params("mine", "false"),
            params("mine", "maybe"),
            params("emrPatientId", patientId, "from", "2026-11-06", "to", "2026-11-05"),
            params("emrPatientId", patientId, "from", "2026-10-05", "to", "2026-11-05"),
            params("emrPatientId", patientId, "from", "today"),
            params("emrPatientId", patientId, "size", "0"),
            params("emrPatientId", patientId, "size", "101"),
            params("emrPatientId", patientId, "size", "many"),
            params("emrPatientId", patientId, "cursor", "not-a-cursor"),
            params("emrPatientId", patientId, "cursor", base64("2026-11-05T00:00:00Z|x")));
    for (MockHttpServletRequestBuilder request : invalid) {
      history(request)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    }
  }

  /** 31일(양끝 포함)까지는 허용 */
  @Test
  void thirtyOneDaysIsTheLongestRange() throws Exception {
    history(params("emrPatientId", patientId, "from", "2026-10-06", "to", "2026-11-05"))
        .andExpect(status().isOk());
  }

  // ---- 역할(permit-all 체인) ----

  @Test
  void historyNeedsANurse() throws Exception {
    mockMvc
        .perform(get("/api/drafts/history").param("emrPatientId", patientId))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
    mockMvc
        .perform(
            get("/api/drafts/history")
                .param("emrPatientId", patientId)
                .header("Authorization", "Bearer " + tokenOf("HEAD_NURSE")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
  }

  @Test
  void openApiContainsHistoryPath() throws Exception {
    mockMvc
        .perform(get("/v3/api-docs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paths['/api/drafts/history'].get").exists());
  }

  // ---- 도움 메서드 ----

  private ResultActions history(MockHttpServletRequestBuilder request) throws Exception {
    return mockMvc.perform(request.header("Authorization", "Bearer " + tokenOf("NURSE")));
  }

  private static MockHttpServletRequestBuilder params(String... pairs) {
    MockHttpServletRequestBuilder request = get("/api/drafts/history");
    for (int i = 0; i < pairs.length; i += 2) {
      request.param(pairs[i], pairs[i + 1]);
    }
    return request;
  }

  private static JsonNode body(ResultActions result) throws Exception {
    return JSON.readTree(
        result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
  }

  private static String base64(String raw) {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
  }

  private static Instant noonOf(LocalDate date) {
    return date.atTime(LocalTime.NOON).atZone(DraftQueryService.HOSPITAL_ZONE).toInstant();
  }

  /** 상태별 감사 컬럼(확정·복사·전송)은 check 제약에 맞춰 채움 */
  private UUID insertMatchedDraft(UUID captureId, String status, String patient) {
    UUID draftId = UUID.randomUUID();
    boolean confirmed = !"DRAFT".equals(status);
    boolean copied = "COPIED".equals(status);
    Timestamp now = Timestamp.from(Instant.now());
    jdbcTemplate.update(
        """
        INSERT INTO draft
            (id, capture_id, status, emr_patient_id, patient_match_status,
             patient_match_method, patient_match_reason, initial_match_status,
             initial_match_method, initial_emr_patient_id,
             confirmed_at, confirmed_by, copied_at, copied_by)
        VALUES (?, ?, ?, ?, 'MATCHED', 'TAG_PROXIMITY', '가장 가까운 환자 태그와 일치',
                'MATCHED', 'TAG_PROXIMITY', ?, ?, ?, ?, ?)
        """,
        draftId,
        captureId,
        confirmed ? "CONFIRMED" : "DRAFT",
        patient,
        patient,
        confirmed ? now : null,
        confirmed ? staffId : null,
        copied ? now : null,
        copied ? staffId : null);
    if (confirmed && !"CONFIRMED".equals(status)) {
      jdbcTemplate.update(
          """
          UPDATE draft
             SET status = ?,
                 sending_started_at = CASE WHEN ? = 'SENDING' THEN now() END,
                 sent_at = CASE WHEN ? = 'SENT' THEN now() END,
                 emr_record_id = CASE WHEN ? = 'SENT' THEN 'EMR-' || id END,
                 send_error = CASE WHEN ? IN ('SEND_FAILED', 'SEND_UNKNOWN') THEN 'CONNECTION_REFUSED' END
           WHERE id = ?
          """,
          status,
          status,
          status,
          status,
          status,
          draftId);
    }
    return draftId;
  }

  private UUID insertReviewRequiredDraft(UUID captureId) {
    UUID draftId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO draft
            (id, capture_id, status, patient_match_status, patient_match_reason,
             initial_match_status)
        VALUES (?, ?, 'DRAFT', 'REVIEW_REQUIRED', '후보 태그 없음', 'REVIEW_REQUIRED')
        """,
        draftId,
        captureId);
    return draftId;
  }

  private void insertField(UUID draftId, String fieldKey, String value) {
    jdbcTemplate.update(
        """
        INSERT INTO draft_field
            (id, draft_id, capture_id, field_key, value, source, initial_value, initial_source)
        SELECT ?, id, capture_id, ?, ?, 'LLM', ?, 'LLM' FROM draft WHERE id = ?
        """,
        UUID.randomUUID(),
        fieldKey,
        value,
        value,
        draftId);
  }

  private String tokenOf(String role) {
    return tokenService
        .issue(new NurseRef(staffId, "테스트 간호사", role, "ward-test", Shift.DAY), Instant.now())
        .value();
  }

  private UUID insertCapture(String staff, Instant capturedAt) {
    return insertCapture(staff, capturedAt, "READY");
  }

  private UUID insertCapture(String staff, Instant capturedAt, String audioStatus) {
    UUID audioId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO audio_asset
            (id, owner_staff_id, client_upload_id, object_key, mime_type, size_bytes,
             duration_ms, checksum, status)
        VALUES (?, ?, ?, ?, 'audio/mp4', 1024, 15000,
                '47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=', ?)
        """,
        audioId,
        staff,
        UUID.randomUUID(),
        "recordings/" + audioId + ".m4a",
        audioStatus);
    UUID captureId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO capture
            (id, staff_id, client_capture_id, audio_asset_id, template_type, captured_at)
        VALUES (?, ?, ?, ?, 'ROUNDING', ?)
        """,
        captureId,
        staff,
        UUID.randomUUID(),
        audioId,
        Timestamp.from(capturedAt));
    return captureId;
  }
}
