package com.ssafy.nightingale.emr.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Certainty;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Failure;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Saved;
import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import javax.net.ssl.SSLHandshakeException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse;

/**
 * Mock EMR(mock-emr/, 기본 8091)의 {@code POST /emr/nursing-records}(MEMR-05) 호출
 *
 * <ul>
 *   <li>응답 코드와 예외를 저장 확실성·재시도 가능성으로 나눔(S15P31C101-332 응답·예외 분류 표)
 *   <li>예외는 최상위 타입이 아니라 cause chain 으로 봄. 요청을 보내기 전에 실패한 게 확실한 경우(연결 거부·DNS·TLS handshake)만 미저장 확실,
 *       나머지 입출력 오류는 저장 여부 불명
 *   <li>API 키는 로그에 남기지 않음
 * </ul>
 */
@Slf4j
@Component
public class MockEmrNursingRecordClient implements EmrNursingRecordClient {

  static final String PATH = "/emr/nursing-records";
  static final String API_KEY_HEADER = "X-API-KEY";

  /** Retry-After 를 이보다 길게 주면 이만큼만 대기 */
  private static final Duration MAX_RETRY_AFTER = Duration.ofMinutes(5);

  private final RestClient restClient;
  private final String apiKey;

  @Autowired
  public MockEmrNursingRecordClient(NightingaleProperties props) {
    this(MockEmrRestClients.create(props.emr()), requireApiKey(props.emr()));
  }

  MockEmrNursingRecordClient(RestClient restClient, String apiKey) {
    this.restClient = restClient;
    this.apiKey = apiKey;
  }

  /** 전송이 켜져 있는데 키가 없으면 모든 전송이 401 이 되므로 기동을 막음 */
  static String requireApiKey(NightingaleProperties.Emr emr) {
    boolean sendEnabled = emr.send() == null || emr.send().enabled();
    String key = emr.mockApiKey();
    if (sendEnabled && (key == null || key.isBlank())) {
      throw new IllegalStateException(
          "nightingale.emr.mock-api-key(MOCK_EMR_API_KEY) 가 비어 있다. EMR 자동 전송을 끄려면 nightingale.emr.send.enabled=false");
    }
    return key;
  }

  @Override
  public NursingRecordSendResult send(EmrNursingRecord record) {
    try {
      NursingRecordSendResult result =
          restClient
              .post()
              .uri(PATH)
              .header(API_KEY_HEADER, apiKey)
              .contentType(MediaType.APPLICATION_JSON)
              .body(record)
              .exchange((request, response) -> interpret(record, response));
      return result == null
          ? new Failure(NursingRecordSendError.INVALID_RESPONSE, Certainty.UNKNOWN, true)
          : result;
    } catch (RuntimeException e) {
      Failure failure = classify(e);
      log.warn(
          "EMR nursing record send failed externalId={} error={} certainty={}: {}",
          record.externalId(),
          failure.error(),
          failure.certainty(),
          e.toString());
      return failure;
    }
  }

  private static NursingRecordSendResult interpret(
      EmrNursingRecord record, ConvertibleClientHttpResponse response) throws IOException {
    int status = response.getStatusCode().value();
    if (status == 200 || status == 201) {
      return saved(response);
    }
    Failure failure =
        classifyStatus(status, retryAfter(response.getHeaders().getFirst("Retry-After")));
    if (failure.error() == NursingRecordSendError.AUTH_FAILED) {
      log.error(
          "EMR rejected the API key status={} externalId={}. nightingale.emr.mock-api-key 와 mock-emr 의 키가 같은지 확인한다",
          status,
          record.externalId());
    } else {
      log.warn(
          "EMR nursing record rejected externalId={} status={} error={}",
          record.externalId(),
          status,
          failure.error());
    }
    return failure;
  }

  /** 2xx 본문에서 recordId 를 읽음. 못 읽으면 저장됐을 수 있으므로 불명 */
  private static NursingRecordSendResult saved(ConvertibleClientHttpResponse response) {
    try {
      SavedBody body = response.bodyTo(SavedBody.class);
      if (body == null || body.recordId() == null || body.recordId().isBlank()) {
        return new Failure(NursingRecordSendError.INVALID_RESPONSE, Certainty.UNKNOWN, true);
      }
      return new Saved(body.recordId());
    } catch (RuntimeException e) {
      return new Failure(NursingRecordSendError.INVALID_RESPONSE, Certainty.UNKNOWN, true);
    }
  }

  /** 200·201 이 아닌 응답 코드 */
  static Failure classifyStatus(int status, Duration retryAfter) {
    return switch (status) {
      case 400 -> new Failure(NursingRecordSendError.VALIDATION_FAILED, Certainty.NOT_SAVED, false);
      case 401, 403 -> new Failure(NursingRecordSendError.AUTH_FAILED, Certainty.NOT_SAVED, false);
      case 404 -> new Failure(NursingRecordSendError.PATIENT_NOT_FOUND, Certainty.NOT_SAVED, false);
      case 408 -> new Failure(NursingRecordSendError.REQUEST_TIMEOUT, Certainty.UNKNOWN, true);
      // - 같은 키로 다른 환자 기록이 이미 있음. 다시 보내도 409, 수동 복사를 열면 중복 입력
      case 409 ->
          new Failure(NursingRecordSendError.EXTERNAL_ID_CONFLICT, Certainty.UNKNOWN, false);
      case 429 ->
          new Failure(NursingRecordSendError.RATE_LIMITED, Certainty.NOT_SAVED, true, retryAfter);
      default -> {
        if (status >= 400 && status < 500) {
          yield new Failure(NursingRecordSendError.CLIENT_ERROR, Certainty.NOT_SAVED, false);
        }
        if (status >= 500) {
          // - 저장한 뒤 응답을 만들다 실패했을 수 있음
          yield new Failure(NursingRecordSendError.SERVER_ERROR, Certainty.UNKNOWN, true);
        }
        // - 1xx·3xx·200·201 이 아닌 2xx
        yield new Failure(NursingRecordSendError.INVALID_RESPONSE, Certainty.UNKNOWN, true);
      }
    };
  }

  /**
   * 예외의 cause chain 을 보고 분류. 요청 바이트를 보내기 전에 실패했다고 증명할 수 있는 것만 미저장 확실
   *
   * <ul>
   *   <li>{@link ConnectException}·{@link NoRouteToHostException}: TCP 연결 전. 재시도(배포 중 재시작 같은 일시 장애)
   *   <li>{@link UnknownHostException}: 주소를 찾기 전. 재시도(컨테이너가 내려가면 compose DNS 부터 실패)
   *   <li>{@link SSLHandshakeException}: TLS 연결 전. 설정 문제라 재시도 안 함
   *   <li>{@link SocketTimeoutException}: 연결 중인지 응답 대기 중인지 확실하지 않아 불명
   *   <li>그 밖(connection reset 등): 불명
   * </ul>
   */
  static Failure classify(Throwable error) {
    int depth = 0;
    for (Throwable cause = error; cause != null && depth++ < MAX_CAUSE_DEPTH; cause = next(cause)) {
      if (cause instanceof UnknownHostException) {
        return new Failure(NursingRecordSendError.DNS_FAILURE, Certainty.NOT_SAVED, true);
      }
      if (cause instanceof SSLHandshakeException) {
        return new Failure(NursingRecordSendError.TLS_FAILURE, Certainty.NOT_SAVED, false);
      }
      if (cause instanceof ConnectException || cause instanceof NoRouteToHostException) {
        return new Failure(NursingRecordSendError.CONNECTION_REFUSED, Certainty.NOT_SAVED, true);
      }
      if (cause instanceof SocketTimeoutException) {
        return new Failure(NursingRecordSendError.TIMEOUT, Certainty.UNKNOWN, true);
      }
    }
    if (hasCause(error, IOException.class)) {
      return new Failure(NursingRecordSendError.NETWORK_ERROR, Certainty.UNKNOWN, true);
    }
    return new Failure(NursingRecordSendError.UNEXPECTED, Certainty.UNKNOWN, true);
  }

  /** Retry-After: 초 또는 HTTP 날짜. 못 읽으면 null */
  static Duration retryAfter(String header) {
    if (header == null || header.isBlank()) {
      return null;
    }
    Duration wait;
    try {
      wait = Duration.ofSeconds(Long.parseLong(header.trim()));
    } catch (NumberFormatException notSeconds) {
      try {
        Instant at =
            ZonedDateTime.parse(header.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        wait = Duration.between(Instant.now(), at);
      } catch (DateTimeParseException notDate) {
        return null;
      }
    }
    if (wait.isNegative()) {
      return Duration.ZERO;
    }
    return wait.compareTo(MAX_RETRY_AFTER) > 0 ? MAX_RETRY_AFTER : wait;
  }

  /** cause chain 이 자기 자신을 가리키거나 끝없이 이어져도 멈춤 */
  private static final int MAX_CAUSE_DEPTH = 16;

  private static Throwable next(Throwable cause) {
    Throwable next = cause.getCause();
    return next == cause ? null : next;
  }

  private static boolean hasCause(Throwable error, Class<? extends Throwable> type) {
    int depth = 0;
    for (Throwable cause = error; cause != null && depth++ < MAX_CAUSE_DEPTH; cause = next(cause)) {
      if (type.isInstance(cause)) {
        return true;
      }
    }
    return false;
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record SavedBody(String recordId) {}
}
