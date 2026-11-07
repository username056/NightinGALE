package com.ssafy.nightingale.emr.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Certainty;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Failure;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Saved;
import java.io.IOException;
import java.net.ConnectException;
import java.net.ServerSocket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import javax.net.ssl.SSLHandshakeException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

/** MEMR-05 응답·예외를 저장 확실성·재시도 가능성으로 나누는지(S15P31C101-332 분류 표). Docker 불필요 */
class MockEmrNursingRecordClientTest {

  private static final String BASE = "http://mock-emr.test";
  private static final String KEY = "test-key";
  private static final EmrNursingRecord RECORD =
      new EmrNursingRecord(
          "DRAFT-11111111-1111-1111-1111-111111111111",
          "P-0003",
          "N-001",
          Instant.parse("2026-11-06T05:00:00.123Z"),
          "ROUNDING",
          List.of(
              new EmrNursingRecord.Field("focus", "통증"), new EmrNursingRecord.Field("data", "")),
          "NIGHTINGALE");

  private MockRestServiceServer server;
  private MockEmrNursingRecordClient client;

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
    server = MockRestServiceServer.bindTo(builder).build();
    client = new MockEmrNursingRecordClient(builder.build(), KEY);
  }

  @Test
  void createdAndReplayedRecordsAreSavedAndTheRequestCarriesKeyAndBody() {
    server
        .expect(requestTo(BASE + MockEmrNursingRecordClient.PATH))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header(MockEmrNursingRecordClient.API_KEY_HEADER, KEY))
        .andExpect(jsonPath("$.externalId").value(RECORD.externalId()))
        .andExpect(jsonPath("$.emrPatientId").value("P-0003"))
        .andExpect(jsonPath("$.authorStaffId").value("N-001"))
        .andExpect(jsonPath("$.templateType").value("ROUNDING"))
        .andExpect(jsonPath("$.fields[0].key").value("focus"))
        .andExpect(jsonPath("$.fields[1].value").value(""))
        .andExpect(jsonPath("$.source").value("NIGHTINGALE"))
        .andRespond(
            json(
                HttpStatus.CREATED,
                "{\"recordId\":\"R-1\",\"createdAt\":\"2026-11-06T05:00:01Z\"}"));
    server
        .expect(requestTo(BASE + MockEmrNursingRecordClient.PATH))
        .andRespond(
            json(HttpStatus.OK, "{\"recordId\":\"R-1\",\"createdAt\":\"2026-11-06T05:00:01Z\"}"));

    assertThat(client.send(RECORD)).isEqualTo(new Saved("R-1"));
    assertThat(client.send(RECORD)).isEqualTo(new Saved("R-1"));
    server.verify();
  }

  static Stream<Arguments> statuses() {
    return Stream.of(
        Arguments.of(400, NursingRecordSendError.VALIDATION_FAILED, Certainty.NOT_SAVED, false),
        Arguments.of(401, NursingRecordSendError.AUTH_FAILED, Certainty.NOT_SAVED, false),
        Arguments.of(403, NursingRecordSendError.AUTH_FAILED, Certainty.NOT_SAVED, false),
        Arguments.of(404, NursingRecordSendError.PATIENT_NOT_FOUND, Certainty.NOT_SAVED, false),
        Arguments.of(408, NursingRecordSendError.REQUEST_TIMEOUT, Certainty.UNKNOWN, true),
        Arguments.of(409, NursingRecordSendError.EXTERNAL_ID_CONFLICT, Certainty.UNKNOWN, false),
        Arguments.of(418, NursingRecordSendError.CLIENT_ERROR, Certainty.NOT_SAVED, false),
        Arguments.of(429, NursingRecordSendError.RATE_LIMITED, Certainty.NOT_SAVED, true),
        Arguments.of(500, NursingRecordSendError.SERVER_ERROR, Certainty.UNKNOWN, true),
        Arguments.of(503, NursingRecordSendError.SERVER_ERROR, Certainty.UNKNOWN, true),
        Arguments.of(202, NursingRecordSendError.INVALID_RESPONSE, Certainty.UNKNOWN, true));
  }

  @ParameterizedTest
  @MethodSource("statuses")
  void responseCodesAreClassified(
      int status, NursingRecordSendError error, Certainty certainty, boolean retryable) {
    server
        .expect(requestTo(BASE + MockEmrNursingRecordClient.PATH))
        .andRespond(json(HttpStatus.valueOf(status), "{\"code\":\"X\"}"));

    assertThat(client.send(RECORD))
        .isInstanceOfSatisfying(
            Failure.class,
            failure -> {
              assertThat(failure.error()).isEqualTo(error);
              assertThat(failure.certainty()).isEqualTo(certainty);
              assertThat(failure.retryable()).isEqualTo(retryable);
            });
  }

  @Test
  void rateLimitCarriesRetryAfterSeconds() {
    server
        .expect(requestTo(BASE + MockEmrNursingRecordClient.PATH))
        .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header(HttpHeaders.RETRY_AFTER, "30"));

    assertThat(client.send(RECORD))
        .isInstanceOfSatisfying(
            Failure.class,
            failure -> assertThat(failure.retryAfter()).isEqualTo(Duration.ofSeconds(30)));
  }

  @Test
  void retryAfterIsReadAsSecondsOrHttpDateAndCapped() {
    assertThat(MockEmrNursingRecordClient.retryAfter("12")).isEqualTo(Duration.ofSeconds(12));
    assertThat(MockEmrNursingRecordClient.retryAfter("86400")).isEqualTo(Duration.ofMinutes(5));
    assertThat(MockEmrNursingRecordClient.retryAfter("Wed, 21 Oct 2015 07:28:00 GMT"))
        .isEqualTo(Duration.ZERO);
    assertThat(MockEmrNursingRecordClient.retryAfter("soon")).isNull();
    assertThat(MockEmrNursingRecordClient.retryAfter(null)).isNull();
  }

  static Stream<String> unreadableSuccessBodies() {
    return Stream.of("", "not json", "{}", "{\"recordId\":\"  \"}");
  }

  @ParameterizedTest
  @MethodSource("unreadableSuccessBodies")
  void successWithoutReadableRecordIdIsUnknownBecauseItMayBeSaved(String body) {
    server
        .expect(requestTo(BASE + MockEmrNursingRecordClient.PATH))
        .andRespond(json(HttpStatus.CREATED, body));

    assertThat(client.send(RECORD))
        .isEqualTo(new Failure(NursingRecordSendError.INVALID_RESPONSE, Certainty.UNKNOWN, true));
  }

  static Stream<Arguments> ioErrors() {
    return Stream.of(
        Arguments.of(
            new ConnectException("Connection refused"),
            NursingRecordSendError.CONNECTION_REFUSED,
            Certainty.NOT_SAVED,
            true),
        Arguments.of(
            new UnknownHostException("mock-emr"),
            NursingRecordSendError.DNS_FAILURE,
            Certainty.NOT_SAVED,
            true),
        Arguments.of(
            new SSLHandshakeException("bad certificate"),
            NursingRecordSendError.TLS_FAILURE,
            Certainty.NOT_SAVED,
            false),
        Arguments.of(
            new SocketTimeoutException("Read timed out"),
            NursingRecordSendError.TIMEOUT,
            Certainty.UNKNOWN,
            true),
        Arguments.of(
            new SocketException("Connection reset"),
            NursingRecordSendError.NETWORK_ERROR,
            Certainty.UNKNOWN,
            true),
        // - 원인이 감싸져 있어도 cause chain 으로 봄
        Arguments.of(
            new IOException("write failed", new ConnectException("Connection refused")),
            NursingRecordSendError.CONNECTION_REFUSED,
            Certainty.NOT_SAVED,
            true),
        Arguments.of(
            new IOException("broken pipe"),
            NursingRecordSendError.NETWORK_ERROR,
            Certainty.UNKNOWN,
            true));
  }

  @ParameterizedTest
  @MethodSource("ioErrors")
  void ioErrorsAreClassifiedByCauseChain(
      IOException thrown, NursingRecordSendError error, Certainty certainty, boolean retryable) {
    server.expect(requestTo(BASE + MockEmrNursingRecordClient.PATH)).andRespond(failWith(thrown));

    assertThat(client.send(RECORD)).isEqualTo(new Failure(error, certainty, retryable));
  }

  @Test
  void unexpectedRuntimeErrorIsUnknown() {
    assertThat(MockEmrNursingRecordClient.classify(new IllegalStateException("boom")))
        .isEqualTo(new Failure(NursingRecordSendError.UNEXPECTED, Certainty.UNKNOWN, true));
  }

  @Test
  void realConnectionRefusalIsNotSaved() throws IOException {
    int closedPort;
    try (ServerSocket socket = new ServerSocket(0)) {
      closedPort = socket.getLocalPort();
    }
    MockEmrNursingRecordClient real =
        new MockEmrNursingRecordClient(props("http://127.0.0.1:" + closedPort, KEY, true));

    assertThat(real.send(RECORD))
        .isEqualTo(
            new Failure(NursingRecordSendError.CONNECTION_REFUSED, Certainty.NOT_SAVED, true));
  }

  @Test
  void blankKeyStopsStartupOnlyWhenSendingIsEnabled() {
    assertThatThrownBy(() -> new MockEmrNursingRecordClient(props(BASE, " ", true)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("mock-api-key");
    assertThatThrownBy(() -> new MockEmrNursingRecordClient(props(BASE, null, true)))
        .isInstanceOf(IllegalStateException.class);
    // - 전송을 끄면 키 없이도 뜸
    new MockEmrNursingRecordClient(props(BASE, null, false));
  }

  private static ResponseCreator json(HttpStatus status, String body) {
    return withStatus(status).contentType(MediaType.APPLICATION_JSON).body(body);
  }

  private static ResponseCreator failWith(IOException error) {
    return request -> {
      throw error;
    };
  }

  private static NightingaleProperties props(String baseUrl, String key, boolean sendEnabled) {
    NightingaleProperties.Send send =
        new NightingaleProperties.Send(
            sendEnabled,
            Duration.ofSeconds(15),
            Duration.ofSeconds(30),
            5,
            5,
            Duration.ofSeconds(15),
            Duration.ofSeconds(10),
            20,
            1,
            1,
            10);
    return new NightingaleProperties(
        null,
        null,
        null,
        new NightingaleProperties.Emr(
            baseUrl, Duration.ofSeconds(1), key, Duration.ofSeconds(30), send),
        null,
        null,
        null,
        null);
  }
}
