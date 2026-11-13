package com.ssafy.nightingale.emr.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.ConnectException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** MEMR-06 응답 읽기. 모르는 환자는 empty, 그 밖의 실패는 EMR_UNAVAILABLE. Docker 불필요 */
class MockEmrNursingRecordReaderTest {

  private static final String BASE = "http://mock-emr.test";
  private static final String URL = BASE + MockEmrNursingRecordReader.PATH + "?emrPatientId=P-0003";

  private MockRestServiceServer server;
  private MockEmrNursingRecordReader reader;

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
    server = MockRestServiceServer.bindTo(builder).build();
    reader = new MockEmrNursingRecordReader(builder.build());
  }

  /** EMR 순서·칸 순서를 그대로 두고, 모르는 필드와 모르는 양식 이름도 읽는다 */
  @Test
  void readsRecordsInEmrOrder() {
    server
        .expect(requestTo(URL))
        .andExpect(method(HttpMethod.GET))
        .andRespond(
            withSuccess(
                """
                [
                  {"recordId":"EMR-REC-1017","templateType":"FALL_FOLLOWUP",
                   "fields":[{"key":"focus","value":"낙상"},{"key":"data","value":""}],
                   "authorStaffId":"N-002","recordedAt":"2026-11-12T12:44:00Z",
                   "createdAt":"2026-11-12T12:45:10Z","source":"NIGHTINGALE","extra":1},
                  {"recordId":"EMR-REC-1003","templateType":"SOAP",
                   "fields":[{"key":"focus","value":"야간 배회"}],
                   "authorStaffId":"N-001","recordedAt":"2026-11-10T17:10:00Z",
                   "createdAt":"2026-11-10T17:10:00Z","source":"EMR"}
                ]
                """,
                MediaType.APPLICATION_JSON));

    List<EmrSavedNursingRecord> records = reader.listByPatient("P-0003").orElseThrow();

    assertThat(records)
        .extracting(EmrSavedNursingRecord::recordId)
        .containsExactly("EMR-REC-1017", "EMR-REC-1003");
    EmrSavedNursingRecord first = records.getFirst();
    assertThat(first.templateType()).isEqualTo("FALL_FOLLOWUP");
    assertThat(first.fields())
        .containsExactly(
            new EmrSavedNursingRecord.Field("focus", "낙상"),
            new EmrSavedNursingRecord.Field("data", ""));
    assertThat(first.authorStaffId()).isEqualTo("N-002");
    assertThat(first.recordedAt()).isEqualTo(Instant.parse("2026-11-12T12:44:00Z"));
    assertThat(first.source()).isEqualTo("NIGHTINGALE");
    assertThat(records.getLast().templateType()).isEqualTo("SOAP");
    server.verify();
  }

  @Test
  void patientWithoutRecordsIsEmptyList() {
    server.expect(requestTo(URL)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

    assertThat(reader.listByPatient("P-0003")).hasValue(List.of());
  }

  @Test
  void unknownPatientIsEmpty() {
    server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));

    assertThat(reader.listByPatient("P-0003")).isEmpty();
  }

  @Test
  void serverErrorIsEmrUnavailable() {
    server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

    assertThatThrownBy(() -> reader.listByPatient("P-0003"))
        .isInstanceOf(EmrUnavailableException.class);
  }

  @Test
  void connectionFailureIsEmrUnavailable() {
    server
        .expect(requestTo(URL))
        .andRespond(withException(new ConnectException("Connection refused")));

    assertThatThrownBy(() -> reader.listByPatient("P-0003"))
        .isInstanceOf(EmrUnavailableException.class);
  }

  @Test
  void brokenBodyIsEmrUnavailable() {
    server.expect(requestTo(URL)).andRespond(withSuccess("{not json", MediaType.APPLICATION_JSON));

    assertThatThrownBy(() -> reader.listByPatient("P-0003"))
        .isInstanceOf(EmrUnavailableException.class);
  }
}
