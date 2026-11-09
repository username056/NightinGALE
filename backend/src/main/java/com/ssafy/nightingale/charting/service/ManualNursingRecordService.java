package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.ChartingFieldLimits;
import com.ssafy.nightingale.charting.TemplateCatalog;
import com.ssafy.nightingale.charting.TemplateCatalog.FieldDefinition;
import com.ssafy.nightingale.charting.TemplateType;
import com.ssafy.nightingale.charting.dto.ManualNursingRecordRequest;
import com.ssafy.nightingale.charting.dto.ManualNursingRecordResponse;
import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.emr.client.EmrNursingRecord;
import com.ssafy.nightingale.emr.client.EmrNursingRecordClient;
import com.ssafy.nightingale.emr.client.NursingRecordSendError;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Certainty;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Failure;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Saved;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 초안과 DB 저장 없이 간호사가 직접 작성한 기록을 요청 스레드에서 EMR로 한 번 전달한다. */
@Slf4j
@Service
public class ManualNursingRecordService {

  static final String EXTERNAL_ID_PREFIX = "MANUAL-";
  static final String SOURCE = "NIGHTINGALE";
  static final Duration MAX_FUTURE = Duration.ofMinutes(5);

  private final TemplateCatalog templateCatalog;
  private final EmrNursingRecordClient emrClient;
  private final boolean sendEnabled;

  public ManualNursingRecordService(
      TemplateCatalog templateCatalog,
      EmrNursingRecordClient emrClient,
      NightingaleProperties properties) {
    this.templateCatalog = templateCatalog;
    this.emrClient = emrClient;
    this.sendEnabled = properties.emr().send().enabled();
  }

  public ManualNursingRecordResponse create(
      String authorStaffId, ManualNursingRecordRequest request) {
    if (!sendEnabled) {
      throw new BusinessException(ErrorCode.CHARTING_MANUAL_RECORD_SEND_DISABLED);
    }
    Instant now = Instant.now();
    Instant recordedAt = request.recordedAt() == null ? now : request.recordedAt();
    if (recordedAt.isAfter(now.plus(MAX_FUTURE))) {
      throw new BusinessException(
          ErrorCode.COMMON_INVALID_REQUEST, Map.of("recordedAt", "서버 시각보다 5분 넘게 미래일 수 없습니다."));
    }

    List<FieldDefinition> definitions = templateCatalog.get(TemplateType.ROUNDING).fields();
    Map<String, String> values = validateAndIndex(request, definitions);
    List<EmrNursingRecord.Field> fields =
        definitions.stream()
            .map(
                definition ->
                    new EmrNursingRecord.Field(
                        definition.key(),
                        Objects.requireNonNullElse(values.get(definition.key()), "")))
            .toList();
    String externalId = EXTERNAL_ID_PREFIX + request.clientRecordId();
    String emrPatientId = request.emrPatientId().trim();
    EmrNursingRecord record =
        new EmrNursingRecord(
            externalId,
            emrPatientId,
            authorStaffId,
            recordedAt.truncatedTo(ChronoUnit.MILLIS),
            TemplateType.ROUNDING.name(),
            fields,
            SOURCE);

    NursingRecordSendResult result = call(record);
    if (result instanceof Saved saved) {
      log.info(
          "manual nursing record saved externalId={} emrPatientId={} staffId={} recordId={}",
          externalId,
          emrPatientId,
          authorStaffId,
          saved.recordId());
      return new ManualNursingRecordResponse(saved.recordId());
    }
    if (result instanceof Failure failure) {
      throw mapFailure(failure);
    }
    throw new BusinessException(
        ErrorCode.CHARTING_MANUAL_RECORD_RESULT_UNKNOWN,
        Map.of("error", NursingRecordSendError.INVALID_RESPONSE.name(), "retryable", true));
  }

  private NursingRecordSendResult call(EmrNursingRecord record) {
    try {
      NursingRecordSendResult result = emrClient.send(record);
      return result != null
          ? result
          : new Failure(NursingRecordSendError.INVALID_RESPONSE, Certainty.UNKNOWN, true);
    } catch (RuntimeException e) {
      log.error(
          "EMR client threw instead of returning a result externalId={}", record.externalId(), e);
      return new Failure(NursingRecordSendError.UNEXPECTED, Certainty.UNKNOWN, true);
    }
  }

  private Map<String, String> validateAndIndex(
      ManualNursingRecordRequest request, List<FieldDefinition> definitions) {
    Set<String> catalogKeys = new HashSet<>();
    definitions.forEach(definition -> catalogKeys.add(definition.key()));
    Map<String, String> values = new HashMap<>();
    for (ManualNursingRecordRequest.FieldValue field : request.fields()) {
      if (values.containsKey(field.fieldKey())) {
        throw new BusinessException(
            ErrorCode.CHARTING_RECORD_FIELD_DUPLICATED, Map.of("fieldKey", field.fieldKey()));
      }
      if (!catalogKeys.contains(field.fieldKey())) {
        throw new BusinessException(
            ErrorCode.CHARTING_RECORD_FIELD_UNKNOWN, Map.of("fieldKey", field.fieldKey()));
      }
      String value = normalized(field.value());
      if (ChartingFieldLimits.exceeds(field.fieldKey(), value)) {
        throw new BusinessException(
            ErrorCode.CHARTING_FIELD_VALUE_TOO_LONG,
            Map.of(
                "fieldKey",
                field.fieldKey(),
                "maxLength",
                ChartingFieldLimits.maxLength(field.fieldKey())));
      }
      values.put(field.fieldKey(), value);
    }
    for (FieldDefinition definition : definitions) {
      String value = values.get(definition.key());
      if (definition.required() && (value == null || value.isBlank())) {
        throw new BusinessException(ErrorCode.CHARTING_FOCUS_REQUIRED);
      }
    }
    return values;
  }

  private static String normalized(String value) {
    return value == null || value.isBlank() ? "" : value;
  }

  private static BusinessException mapFailure(Failure failure) {
    Map<String, Object> details = failureDetails(failure);
    return switch (failure.error()) {
      case PATIENT_NOT_FOUND -> new BusinessException(ErrorCode.PATIENT_NOT_FOUND, details);
      case EXTERNAL_ID_CONFLICT ->
          new BusinessException(ErrorCode.CHARTING_MANUAL_RECORD_ID_CONFLICT, details);
      case VALIDATION_FAILED, CLIENT_ERROR ->
          new BusinessException(ErrorCode.CHARTING_MANUAL_RECORD_REJECTED, details);
      default ->
          failure.uncertain()
              ? new BusinessException(ErrorCode.CHARTING_MANUAL_RECORD_RESULT_UNKNOWN, details)
              : new BusinessException(ErrorCode.EMR_UNAVAILABLE, details);
    };
  }

  private static Map<String, Object> failureDetails(Failure failure) {
    Map<String, Object> details = new LinkedHashMap<>();
    details.put("error", failure.error().name());
    details.put("retryable", failure.retryable());
    if (failure.retryAfter() != null) {
      details.put("retryAfterSeconds", failure.retryAfter().toSeconds());
    }
    return Map.copyOf(details);
  }
}
