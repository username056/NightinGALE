package com.ssafy.nightingale.mockemr.nursing.repository;

import com.ssafy.nightingale.mockemr.common.config.MockEmrProperties;
import com.ssafy.nightingale.mockemr.common.seed.SeedLoader;
import com.ssafy.nightingale.mockemr.nursing.domain.RecordField;
import com.ssafy.nightingale.mockemr.nursing.domain.TemplateType;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 간호기록 시드 JSON({@code mock-emr.seed.nursing-records}). 병동에서 EMR 에 직접 쓴 지난 기록 역할이다. externalId 가
 * 겹치거나 값이 빠졌으면 예외를 던져 기동이나 초기화를 멈춘다.
 *
 * <p>시각은 날짜를 고정하지 않고 "넣는 날 기준 며칠 전 몇 시(한국 시간)"로 적는다. 시연 날짜와 상관없이 최근 기록으로 보이게 하려는 것이다.
 */
@Component
public class NursingRecordSeed {

  /** 시드 시각을 읽는 기준. 병동이 쓰는 시간 */
  public static final ZoneId HOSPITAL_ZONE = ZoneId.of("Asia/Seoul");

  private final Resource resource;
  private final ObjectMapper objectMapper;

  public NursingRecordSeed(MockEmrProperties properties, ObjectMapper objectMapper) {
    this.resource = properties.seed().nursingRecords();
    this.objectMapper = objectMapper;
    // 시드 실수는 기동 때 드러나게 한 번 읽는다
    read();
  }

  /** 시드 파일 순서대로. 부를 때마다 파일을 다시 읽으므로 초기화하면 고친 시드가 들어간다. */
  public List<Entry> read() {
    List<Entry> entries =
        List.copyOf(
            SeedLoader.load(
                    resource,
                    objectMapper,
                    new TypeReference<List<Entry>>() {},
                    Entry::externalId,
                    "간호기록 시드")
                .values());
    entries.forEach(Entry::validate);
    return entries;
  }

  /**
   * 시드 기록 한 건. 보낸 쪽 키(externalId)는 {@code SEED-} 로 시작하게 적어 NightinGALE 의 {@code DRAFT-} 와 겹치지 않게
   * 한다.
   *
   * @param daysAgo 넣는 날 기준 며칠 전. 1 이상이라 미래 시각이 되지 않는다
   * @param time 그날 몇 시(한국 시간)
   * @param fields 칸 목록. 화면에 이 순서대로 보인다
   */
  public record Entry(
      String externalId,
      String emrPatientId,
      String authorStaffId,
      int daysAgo,
      LocalTime time,
      TemplateType templateType,
      List<RecordField> fields) {

    /** {@code now} 가 속한 날(한국 시간)에서 {@link #daysAgo} 를 뺀 날의 {@link #time} */
    public Instant recordedAt(Instant now) {
      return LocalDate.ofInstant(now, HOSPITAL_ZONE)
          .minusDays(daysAgo)
          .atTime(time)
          .atZone(HOSPITAL_ZONE)
          .toInstant();
    }

    private void validate() {
      if (blank(externalId)
          || blank(emrPatientId)
          || blank(authorStaffId)
          || time == null
          || templateType == null) {
        throw invalid("externalId·emrPatientId·authorStaffId·time·templateType 을 모두 넣으세요");
      }
      if (daysAgo < 1) {
        throw invalid("daysAgo 는 1 이상이어야 합니다(오늘 기록은 NightinGALE 이 보낸다)");
      }
      if (fields == null
          || fields.isEmpty()
          || fields.stream().anyMatch(f -> f == null || blank(f.key()) || f.value() == null)) {
        throw invalid("fields 에 key·value 를 가진 칸을 하나 이상 넣으세요");
      }
    }

    private IllegalStateException invalid(String reason) {
      return new IllegalStateException("간호기록 시드 " + externalId + ": " + reason);
    }

    private static boolean blank(String value) {
      return value == null || value.isBlank();
    }
  }
}
