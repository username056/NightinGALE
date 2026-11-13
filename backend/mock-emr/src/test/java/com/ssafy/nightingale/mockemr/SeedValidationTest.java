package com.ssafy.nightingale.mockemr;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.nightingale.mockemr.common.config.MockEmrProperties;
import com.ssafy.nightingale.mockemr.nursing.domain.RecordField;
import com.ssafy.nightingale.mockemr.nursing.repository.NursingRecordSeed;
import com.ssafy.nightingale.mockemr.nursing.repository.NursingRecordSeed.Entry;
import com.ssafy.nightingale.mockemr.patient.domain.Patient;
import com.ssafy.nightingale.mockemr.patient.domain.PatientStatus;
import com.ssafy.nightingale.mockemr.patient.repository.PatientSeed;
import com.ssafy.nightingale.mockemr.staff.domain.Staff;
import com.ssafy.nightingale.mockemr.staff.repository.InMemoryStaffRepository;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** 시드 실수는 기동 때 바로 드러나야 한다. 스프링 없이 시드와 저장소만 만든다. */
class SeedValidationTest {

  private final ObjectMapper objectMapper = JsonMapper.builder().build();

  @Test
  void duplicatePatientIdFailsStartup() {
    MockEmrProperties properties = properties(patients("P-0001", "P-0001"), staff("nurse01"));

    assertThatThrownBy(() -> new PatientSeed(properties, objectMapper))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("P-0001");
  }

  @Test
  void duplicateLoginIdFailsStartup() {
    MockEmrProperties properties = properties(patients("P-0001"), staff("nurse01", "nurse01"));

    assertThatThrownBy(() -> new InMemoryStaffRepository(properties, objectMapper))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("nurse01");
  }

  @Test
  void duplicateNursingRecordExternalIdFailsStartup() {
    MockEmrProperties properties =
        properties(
            patients("P-0001"),
            staff("nurse01"),
            records(record("SEED-1", 1), record("SEED-1", 2)));

    assertThatThrownBy(() -> new NursingRecordSeed(properties, objectMapper))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("SEED-1");
  }

  // 오늘 기록은 NightinGALE 이 보낸다. 0 이면 넣는 시각에 따라 미래 기록이 될 수 있다
  @Test
  void nursingRecordSeedOfTodayFailsStartup() {
    MockEmrProperties properties =
        properties(patients("P-0001"), staff("nurse01"), records(record("SEED-1", 0)));

    assertThatThrownBy(() -> new NursingRecordSeed(properties, objectMapper))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("SEED-1")
        .hasMessageContaining("daysAgo");
  }

  /** 날짜는 한국 시간으로 센다. UTC 로는 전날이어도 한국이 다음 날이면 그날부터 센다 */
  @Test
  void nursingRecordTimeIsDaysAgoInSeoulTime() {
    Entry entry = seedOf(record("SEED-1", 1, "23:50"));
    Entry night = seedOf(record("SEED-2", 1, "02:10"));

    // 한국 11/13 09:30 → 11/12 23:50(한국) = 11/12 14:50Z
    assertThat(entry.recordedAt(Instant.parse("2026-11-13T00:30:00Z")))
        .isEqualTo("2026-11-12T14:50:00Z");
    // UTC 11/12 16:00 은 한국 11/13 01:00 → 11/12 02:10(한국) = 11/11 17:10Z
    assertThat(night.recordedAt(Instant.parse("2026-11-12T16:00:00Z")))
        .isEqualTo("2026-11-11T17:10:00Z");
  }

  /**
   * 기본 시드끼리 맞아야 한다. 기록의 환자는 입원 환자, 작성자는 그 병동 직원이고, 칸은 서버 차팅 양식(FDAR)의 순서·길이 제한(focus 40자, 나머지
   * 1000자)을 따른다
   */
  @Test
  void defaultNursingRecordSeedMatchesPatientsStaffAndChartingTemplate() {
    MockEmrProperties properties =
        properties(
            new ClassPathResource("seed/patients.json"),
            new ClassPathResource("seed/staff.json"),
            new ClassPathResource("seed/nursing-records.json"));
    Map<String, Patient> patients =
        new PatientSeed(properties, objectMapper)
            .read().stream().collect(Collectors.toMap(Patient::emrPatientId, Function.identity()));
    InMemoryStaffRepository staff = new InMemoryStaffRepository(properties, objectMapper);
    List<Entry> entries = new NursingRecordSeed(properties, objectMapper).read();

    assertThat(entries).isNotEmpty();
    assertThat(entries)
        .allSatisfy(
            entry -> {
              assertThat(entry.externalId()).startsWith("SEED-");
              Patient patient = patients.get(entry.emrPatientId());
              assertThat(patient).as(entry.externalId() + " 환자").isNotNull();
              assertThat(patient.status()).isEqualTo(PatientStatus.ADMITTED);
              assertThat(staff.findByWardId(patient.wardId()))
                  .as(entry.externalId() + " 작성자")
                  .extracting(Staff::staffId)
                  .contains(entry.authorStaffId());
              assertThat(entry.fields())
                  .extracting(RecordField::key)
                  .containsExactly("focus", "data", "action", "response");
              assertThat(entry.fields().getFirst().value())
                  .isNotBlank()
                  .hasSizeLessThanOrEqualTo(40);
              assertThat(entry.fields())
                  .extracting(RecordField::value)
                  .allSatisfy(value -> assertThat(value).hasSizeLessThanOrEqualTo(1000));
            });
  }

  @Test
  void seedFromOtherResourceIsUsed() {
    MockEmrProperties properties = properties(patients("P-0100", "P-0101"), staff("nurse09"));

    assertThat(new PatientSeed(properties, objectMapper).read())
        .extracting(Patient::emrPatientId)
        .containsExactly("P-0100", "P-0101");
    assertThat(new InMemoryStaffRepository(properties, objectMapper).findByLoginId("nurse09"))
        .isPresent();
  }

  private static MockEmrProperties properties(Resource patients, Resource staff) {
    return properties(patients, staff, records());
  }

  private static MockEmrProperties properties(
      Resource patients, Resource staff, Resource nursingRecords) {
    return new MockEmrProperties(new MockEmrProperties.Seed(patients, staff, nursingRecords), null);
  }

  private Entry seedOf(String record) {
    return new NursingRecordSeed(
            properties(patients("P-0001"), staff("nurse01"), records(record)), objectMapper)
        .read()
        .getFirst();
  }

  private static String record(String externalId, int daysAgo) {
    return record(externalId, daysAgo, "10:00");
  }

  private static String record(String externalId, int daysAgo, String time) {
    return """
        {"externalId":"%s","emrPatientId":"P-0001","authorStaffId":"N-001","daysAgo":%d,
         "time":"%s","templateType":"ROUNDING","fields":[{"key":"focus","value":"테스트"}]}
        """
        .formatted(externalId, daysAgo, time);
  }

  private static Resource records(String... records) {
    return json("[" + String.join(",", records) + "]");
  }

  private static Resource patients(String... ids) {
    StringBuilder json = new StringBuilder("[");
    for (int i = 0; i < ids.length; i++) {
      json.append(i == 0 ? "" : ",")
          .append(
              """
              {"emrPatientId":"%s","wardId":"ward-3","name":"테스트","birthDate":"1940-01-01",
               "sex":"F","roomName":"305호","bedNo":%d,"fallHighRisk":false,"diagnosis":"-",
               "admittedAt":"2026-10-01","status":"ADMITTED","updatedAt":"2026-10-28T00:00:00Z"}
              """
                  .formatted(ids[i], i + 1));
    }
    return json(json.append("]").toString());
  }

  private static Resource staff(String... loginIds) {
    StringBuilder json = new StringBuilder("[");
    for (int i = 0; i < loginIds.length; i++) {
      json.append(i == 0 ? "" : ",")
          .append(
              """
              {"staffId":"N-%03d","loginId":"%s","password":"x","name":"테스트",
               "role":"NURSE","wardId":"ward-3"}
              """
                  .formatted(i + 1, loginIds[i]));
    }
    return json(json.append("]").toString());
  }

  private static Resource json(String json) {
    return new ByteArrayResource(json.getBytes(StandardCharsets.UTF_8));
  }
}
