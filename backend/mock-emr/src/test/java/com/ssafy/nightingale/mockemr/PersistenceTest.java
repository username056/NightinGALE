package com.ssafy.nightingale.mockemr;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.mockemr.nursing.domain.TemplateType;
import com.ssafy.nightingale.mockemr.nursing.dto.NursingRecordRequest;
import com.ssafy.nightingale.mockemr.nursing.dto.NursingRecordResponse;
import com.ssafy.nightingale.mockemr.nursing.service.NursingRecordService;
import com.ssafy.nightingale.mockemr.patient.dto.PatientUpdateRequest;
import com.ssafy.nightingale.mockemr.patient.service.PatientService;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * 파일 DB 면 껐다 켜도 고친 환자와 받은 기록이 남는다. Docker 이미지와 같은 설정(MOCK_EMR_DB_URL)으로 두 번 띄우고, 웹 서버 없이 서비스를 부른다.
 */
class PersistenceTest {

  @TempDir Path dir;

  @Test
  void patientChangesAndRecordsSurviveRestart() {
    try (ConfigurableApplicationContext app = start()) {
      app.getBean(PatientService.class)
          .update("P-0003", new PatientUpdateRequest(null, 2, true, null));
      app.getBean(NursingRecordService.class).save(record("DRAFT-1"));
    }

    try (ConfigurableApplicationContext app = start()) {
      // 환자가 이미 있으면 시드(1번 침상)를 다시 넣지 않는다
      assertThat(app.getBean(PatientService.class).get("P-0003").bedNo()).isEqualTo(2);
      NursingRecordService records = app.getBean(NursingRecordService.class);
      assertThat(records.listByPatient("P-0003"))
          .extracting(NursingRecordResponse::recordId)
          .containsExactly("EMR-REC-1001");
      // 번호는 이어서 붙는다
      assertThat(records.save(record("DRAFT-2")).record().recordId()).isEqualTo("EMR-REC-1002");
    }
  }

  private ConfigurableApplicationContext start() {
    String file = dir.resolve("mock-emr").toAbsolutePath().toString().replace('\\', '/');
    return new SpringApplicationBuilder(MockEmrApplication.class)
        .web(WebApplicationType.NONE)
        .properties(Map.of("MOCK_EMR_DB_URL", "jdbc:h2:file:" + file + ";DB_CLOSE_ON_EXIT=FALSE"))
        .run();
  }

  private static NursingRecordRequest record(String externalId) {
    return new NursingRecordRequest(
        externalId,
        "P-0003",
        "N-002",
        Instant.parse("2026-11-12T12:44:00Z"),
        TemplateType.FALL_FOLLOWUP,
        List.of(new NursingRecordRequest.Field("focus", "낙상")),
        "NIGHTINGALE");
  }
}
