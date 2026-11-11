package com.ssafy.nightingale.mockemr.nursing.repository;

import com.ssafy.nightingale.mockemr.nursing.domain.NursingRecord;
import com.ssafy.nightingale.mockemr.nursing.domain.RecordField;
import com.ssafy.nightingale.mockemr.nursing.domain.TemplateType;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 받은 간호기록을 DB(H2)에 둔다. 기록 ID 는 받은 순서대로 시퀀스({@code nursing_record_no}, EMR-REC-1001 부터)로 붙이고, 칸 목록은
 * 받은 순서 그대로 JSON 으로 둔다. 초기화로 기록을 지워도 번호는 이어진다. 실제 EMR 처럼 한 번 준 기록 ID 를 다른 기록에 다시 주지 않아야 받는 쪽(서버)이
 * 기록 ID 로 저장 여부를 믿을 수 있다.
 */
@Repository
public class JdbcNursingRecordRepository implements NursingRecordRepository {

  private static final String RECORD_ID = "EMR-REC-%04d";
  private static final TypeReference<List<RecordField>> FIELDS = new TypeReference<>() {};

  private final JdbcClient jdbcClient;
  private final ObjectMapper objectMapper;

  public JdbcNursingRecordRepository(JdbcClient jdbcClient, ObjectMapper objectMapper) {
    this.jdbcClient = jdbcClient;
    this.objectMapper = objectMapper;
  }

  // 같은 externalId 가 동시에 와도 한 번만 저장되게 저장은 한 번에 하나씩 한다.
  // 번호는 시퀀스에서 받아 초기화(deleteAll)와 상관없이 이어진다. 저장이 실패하면 그 번호는 비어도 된다(다시 쓰지만 않으면 된다).
  @Override
  public synchronized Saved saveIfAbsent(
      String externalId, Function<String, NursingRecord> create) {
    Optional<NursingRecord> existing =
        jdbcClient
            .sql("SELECT * FROM nursing_record WHERE external_id = ?")
            .param(externalId)
            .query(this::map)
            .optional();
    if (existing.isPresent()) {
      return new Saved(existing.get(), false);
    }
    long number =
        jdbcClient.sql("SELECT NEXT VALUE FOR nursing_record_no").query(Long.class).single();
    NursingRecord record = create.apply(RECORD_ID.formatted(number));
    jdbcClient
        .sql(
            """
            INSERT INTO nursing_record (record_no, external_id, emr_patient_id, author_staff_id,
                recorded_at, template_type, fields_json, source, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """)
        .params(
            number,
            record.externalId(),
            record.emrPatientId(),
            record.authorStaffId(),
            record.recordedAt(),
            record.templateType().name(),
            objectMapper.writeValueAsString(record.fields()),
            record.source(),
            record.createdAt())
        .update();
    return new Saved(record, true);
  }

  @Override
  public List<NursingRecord> findByPatient(String emrPatientId) {
    return jdbcClient
        .sql(
            "SELECT * FROM nursing_record WHERE emr_patient_id = ?"
                + " ORDER BY recorded_at DESC, record_no DESC")
        .param(emrPatientId)
        .query(this::map)
        .list();
  }

  @Override
  public synchronized void deleteAll() {
    jdbcClient.sql("DELETE FROM nursing_record").update();
  }

  private NursingRecord map(ResultSet rs, int rowNum) throws SQLException {
    return new NursingRecord(
        RECORD_ID.formatted(rs.getLong("record_no")),
        rs.getString("external_id"),
        rs.getString("emr_patient_id"),
        rs.getString("author_staff_id"),
        rs.getObject("recorded_at", Instant.class),
        TemplateType.valueOf(rs.getString("template_type")),
        objectMapper.readValue(rs.getString("fields_json"), FIELDS),
        rs.getString("source"),
        rs.getObject("created_at", Instant.class));
  }
}
