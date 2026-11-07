package com.ssafy.nightingale.charting.send;

import com.ssafy.nightingale.charting.TemplateCatalog;
import com.ssafy.nightingale.charting.TemplateType;
import com.ssafy.nightingale.emr.client.EmrNursingRecord;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 확정 초안 → EMR 간호기록 본문. 짧은 읽기 트랜잭션에서 만듦. HTTP 는 부르는 쪽이 트랜잭션 밖에서 호출
 *
 * <ul>
 *   <li>externalId: {@code DRAFT-{draftId}}(멱등 키). 같은 초안은 몇 번을 보내도 같은 본문
 *   <li>recordedAt: 구술 시각({@code capture.captured_at}). 정밀도는 밀리초로 고정
 *   <li>fields: {@link TemplateCatalog} 순서로 전부. 빈 칸은 빈 문자열
 * </ul>
 */
@Component
@RequiredArgsConstructor
class DraftSendPayloadReader {

  static final String EXTERNAL_ID_PREFIX = "DRAFT-";
  static final String SOURCE = "NIGHTINGALE";

  private final NamedParameterJdbcTemplate jdbc;
  private final TemplateCatalog templateCatalog;

  /** 초안이 없으면 empty */
  @Transactional(readOnly = true)
  public Optional<EmrNursingRecord> read(UUID draftId) {
    Map<String, Object> params = Map.of("id", draftId);
    List<Header> headers =
        jdbc.query(
            """
            SELECT d.emr_patient_id, d.confirmed_by, c.template_type, c.captured_at
              FROM draft d
              JOIN capture c ON c.id = d.capture_id
             WHERE d.id = :id
            """,
            params,
            (rs, row) ->
                new Header(
                    rs.getString("emr_patient_id"),
                    rs.getString("confirmed_by"),
                    TemplateType.valueOf(rs.getString("template_type")),
                    rs.getTimestamp("captured_at").toInstant()));
    if (headers.isEmpty()) {
      return Optional.empty();
    }
    Header header = headers.getFirst();
    Map<String, String> values = new HashMap<>();
    jdbc.query(
        "SELECT field_key, value FROM draft_field WHERE draft_id = :id",
        params,
        rs -> {
          values.put(rs.getString("field_key"), rs.getString("value"));
        });
    List<EmrNursingRecord.Field> fields =
        templateCatalog.get(header.templateType()).fields().stream()
            .map(
                definition ->
                    new EmrNursingRecord.Field(
                        definition.key(),
                        Objects.requireNonNullElse(values.get(definition.key()), "")))
            .toList();
    return Optional.of(
        new EmrNursingRecord(
            EXTERNAL_ID_PREFIX + draftId,
            header.emrPatientId(),
            header.confirmedBy(),
            header.capturedAt().truncatedTo(ChronoUnit.MILLIS),
            header.templateType().name(),
            fields,
            SOURCE));
  }

  private record Header(
      String emrPatientId, String confirmedBy, TemplateType templateType, Instant capturedAt) {}
}
