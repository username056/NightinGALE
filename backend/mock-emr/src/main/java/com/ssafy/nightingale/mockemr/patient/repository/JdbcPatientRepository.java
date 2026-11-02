package com.ssafy.nightingale.mockemr.patient.repository;

import com.ssafy.nightingale.mockemr.patient.domain.Patient;
import com.ssafy.nightingale.mockemr.patient.domain.PatientStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 환자를 DB(H2)에 둔다. DB 가 비었을 때만 시드를 넣으므로, 다시 켜도 화면·API 로 고친 값이 남는다. */
@Repository
public class JdbcPatientRepository implements PatientRepository {

  private final JdbcClient jdbcClient;
  private final PatientSeed seed;

  public JdbcPatientRepository(JdbcClient jdbcClient, PatientSeed seed) {
    this.jdbcClient = jdbcClient;
    this.seed = seed;
    if (jdbcClient.sql("SELECT COUNT(*) FROM patient").query(Long.class).single() == 0) {
      seed.read().forEach(this::insert);
    }
  }

  @Override
  public List<Patient> findAdmittedByWard(String wardId) {
    return jdbcClient
        .sql("SELECT * FROM patient WHERE ward_id = ? AND status = ? ORDER BY room_name, bed_no")
        .params(wardId, PatientStatus.ADMITTED.name())
        .query(JdbcPatientRepository::map)
        .list();
  }

  @Override
  public Optional<Patient> findById(String emrPatientId) {
    return jdbcClient
        .sql("SELECT * FROM patient WHERE emr_patient_id = ?")
        .param(emrPatientId)
        .query(JdbcPatientRepository::map)
        .optional();
  }

  // 읽고 바꿔 쓰는 사이에 다른 수정이 끼지 않게 한 번에 하나씩 한다.
  // 트랜잭션 없이 문장마다 바로 저장되므로 다음 수정은 앞 수정이 저장된 값을 읽는다.
  @Override
  public synchronized Optional<Patient> update(String emrPatientId, UnaryOperator<Patient> change) {
    return findById(emrPatientId)
        .map(
            current -> {
              Patient changed = change.apply(current);
              if (!changed.equals(current)) {
                jdbcClient
                    .sql(
                        """
                        UPDATE patient SET ward_id = ?, name = ?, birth_date = ?, sex = ?, room_name = ?,
                            bed_no = ?, fall_high_risk = ?, diagnosis = ?, admitted_at = ?, status = ?,
                            updated_at = ?
                        WHERE emr_patient_id = ?
                        """)
                    .params(values(changed))
                    .param(emrPatientId)
                    .update();
              }
              return changed;
            });
  }

  @Override
  public synchronized void resetToSeed() {
    // 시드가 틀렸으면 지우기 전에 멈춘다
    List<Patient> patients = seed.read();
    jdbcClient.sql("DELETE FROM patient").update();
    patients.forEach(this::insert);
  }

  private void insert(Patient patient) {
    jdbcClient
        .sql(
            """
            INSERT INTO patient (emr_patient_id, ward_id, name, birth_date, sex, room_name, bed_no,
                fall_high_risk, diagnosis, admitted_at, status, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """)
        .param(patient.emrPatientId())
        .params(values(patient))
        .update();
  }

  // ward_id 부터 updated_at 까지, 표의 열 순서
  private static Object[] values(Patient patient) {
    return new Object[] {
      patient.wardId(),
      patient.name(),
      patient.birthDate(),
      patient.sex(),
      patient.roomName(),
      patient.bedNo(),
      patient.fallHighRisk(),
      patient.diagnosis(),
      patient.admittedAt(),
      patient.status().name(),
      patient.updatedAt()
    };
  }

  private static Patient map(ResultSet rs, int rowNum) throws SQLException {
    return new Patient(
        rs.getString("emr_patient_id"),
        rs.getString("ward_id"),
        rs.getString("name"),
        rs.getObject("birth_date", LocalDate.class),
        rs.getString("sex"),
        rs.getString("room_name"),
        rs.getInt("bed_no"),
        rs.getBoolean("fall_high_risk"),
        rs.getString("diagnosis"),
        rs.getObject("admitted_at", LocalDate.class),
        PatientStatus.valueOf(rs.getString("status")),
        rs.getObject("updated_at", Instant.class));
  }
}
