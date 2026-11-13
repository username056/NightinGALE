package com.ssafy.nightingale.mockemr;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.mockemr.nursing.dto.NursingRecordResponse;
import com.ssafy.nightingale.mockemr.nursing.repository.NursingRecordSeed;
import com.ssafy.nightingale.mockemr.nursing.service.NursingRecordSeeder;
import com.ssafy.nightingale.mockemr.nursing.service.NursingRecordService;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * 간호기록 시드(seed/nursing-records.json). 켤 때 들어가고, 초기화하면 지금 기준 시각으로 다시 들어간다. 다른 테스트는 시드 없이 뜨므로(테스트
 * config/application.yaml) 여기서만 켠다.
 */
@SpringBootTest(
    properties = {
      "mock-emr.api-key=" + NursingRecordSeedTest.KEY,
      "mock-emr.seed.nursing-records=classpath:seed/nursing-records.json"
    })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class NursingRecordSeedTest {

  static final String KEY = "test-mock-emr-api-key";

  /** 시드가 있는 입원 환자. 퇴원(P-0005)·2병동(P-0006) 환자는 기록이 없다 */
  private static final List<String> SEEDED_PATIENTS =
      List.of("P-0001", "P-0002", "P-0003", "P-0004");

  private static final int SEED_COUNT = 16;

  @Autowired private WebApplicationContext context;
  @Autowired private NursingRecordService nursingRecordService;
  @Autowired private NursingRecordSeeder nursingRecordSeeder;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
  }

  @Test
  void startupAddsSeedRecordsAsDirectEmrRecords() throws Exception {
    mockMvc
        .perform(list("P-0001"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(4)))
        .andExpect(jsonPath("$[*].source", everyItem(is(NursingRecordSeeder.SOURCE))))
        .andExpect(jsonPath("$[0].fields[*].key", contains("focus", "data", "action", "response")));
    // 낙상 고위험 환자 한 명에게는 지난 낙상 후 관찰 기록이 있다
    mockMvc
        .perform(list("P-0002"))
        .andExpect(jsonPath("$[?(@.templateType == 'FALL_FOLLOWUP')]", hasSize(1)));
    mockMvc.perform(list("P-0005")).andExpect(jsonPath("$", hasSize(0)));
    mockMvc.perform(list("P-0006")).andExpect(jsonPath("$", hasSize(0)));
  }

  /** 시각은 넣은 때 기준 1~3일 전, 시드에 적은 한국 시간이다. 미래 기록은 없다 */
  @Test
  void seedTimesAreRecentPastInSeoulTime() {
    Instant now = Instant.now();
    List<NursingRecordResponse> records = allSeeded();

    assertThat(records).hasSize(SEED_COUNT);
    assertThat(records)
        .allSatisfy(
            r ->
                assertThat(r.recordedAt())
                    .isBefore(now)
                    .isAfter(now.minus(Duration.ofDays(4)))
                    .isEqualTo(r.createdAt()));
    // P-0001 의 가장 오래된 기록(SEED-P-0001-1)은 3일 전 10시 20분
    NursingRecordResponse oldest = nursingRecordService.listByPatient("P-0001").getLast();
    assertThat(oldest.recordedAt().atZone(NursingRecordSeed.HOSPITAL_ZONE).toLocalTime())
        .isEqualTo(LocalTime.of(10, 20));
  }

  /** 오래된 기록부터 번호를 받는다. 그 뒤 받은 기록은 다음 번호를 받는다 */
  @Test
  void recordIdsFollowRecordedAtAndReceivedRecordsContinue() throws Exception {
    List<NursingRecordResponse> byTime =
        allSeeded().stream()
            .sorted(Comparator.comparing(NursingRecordResponse::recordedAt))
            .toList();
    assertThat(byTime.getFirst().recordId()).isEqualTo("EMR-REC-1001");
    assertThat(byTime.getLast().recordId()).isEqualTo("EMR-REC-1016");
    assertThat(byTime)
        .extracting(NursingRecordResponse::recordId)
        .isSortedAccordingTo(Comparator.naturalOrder());

    mockMvc
        .perform(save("DRAFT-1"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.recordId").value("EMR-REC-1017"));
  }

  /** 다시 켜는 것과 같다. 이미 들어간 시드는 다시 넣지 않고 번호도 쓰지 않는다 */
  @Test
  void seedingAgainAddsNothing() throws Exception {
    assertThat(nursingRecordSeeder.seedMissing()).isZero();

    assertThat(allSeeded()).hasSize(SEED_COUNT);
    mockMvc.perform(save("DRAFT-1")).andExpect(jsonPath("$.recordId").value("EMR-REC-1017"));
  }

  /** 초기화하면 받은 기록은 지워지고 시드는 다시 들어간다. 번호는 이어서 새로 받는다(S15P31C101-742) */
  @Test
  void resetRemovesReceivedRecordsAndAddsSeedAgain() throws Exception {
    mockMvc.perform(save("DRAFT-1")).andExpect(jsonPath("$.recordId").value("EMR-REC-1017"));

    mockMvc.perform(post("/admin/reset")).andExpect(status().isNoContent());

    List<NursingRecordResponse> records = allSeeded();
    assertThat(records).hasSize(SEED_COUNT);
    assertThat(records)
        .extracting(NursingRecordResponse::source)
        .containsOnly(NursingRecordSeeder.SOURCE);
    assertThat(records)
        .extracting(NursingRecordResponse::recordId)
        .allSatisfy(id -> assertThat(id).isGreaterThan("EMR-REC-1017"));
  }

  private List<NursingRecordResponse> allSeeded() {
    return SEEDED_PATIENTS.stream()
        .flatMap(id -> nursingRecordService.listByPatient(id).stream())
        .toList();
  }

  private static RequestBuilder list(String emrPatientId) {
    return get("/emr/nursing-records").param("emrPatientId", emrPatientId);
  }

  private static RequestBuilder save(String externalId) {
    return post("/emr/nursing-records")
        .header("X-API-KEY", KEY)
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            """
            {"externalId":"%s","emrPatientId":"P-0003","authorStaffId":"N-002",
             "recordedAt":"2026-11-12T12:44:00Z","templateType":"FALL_FOLLOWUP",
             "fields":[{"key":"focus","value":"낙상"}],"source":"NIGHTINGALE"}
            """
                .formatted(externalId));
  }
}
