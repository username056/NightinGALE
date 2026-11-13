package com.ssafy.nightingale.mockemr.nursing.service;

import com.ssafy.nightingale.mockemr.nursing.domain.NursingRecord;
import com.ssafy.nightingale.mockemr.nursing.repository.NursingRecordRepository;
import com.ssafy.nightingale.mockemr.nursing.repository.NursingRecordSeed;
import com.ssafy.nightingale.mockemr.nursing.repository.NursingRecordSeed.Entry;
import com.ssafy.nightingale.mockemr.patient.repository.PatientRepository;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;

/**
 * 간호기록 시드를 넣는다. 켤 때(환자 시드가 들어간 뒤) 아직 없는 시드 기록만 넣고, 초기화({@code ResetService})는 기록을 지운 뒤 다시 부른다.
 *
 * <ul>
 *   <li>있는지는 externalId 로 본다. 이미 들어간 시드 기록은 시각·내용을 바꾸지 않는다. 고친 시드를 보려면 초기화(POST /admin/reset)를 부른다
 *   <li>오래된 기록부터 넣어 기록 ID 번호가 간호 일시 순서를 따르게 한다. 번호는 받은 기록과 같은 시퀀스에서 받는다
 *   <li>DB 에 없는 환자의 기록은 건너뛴다. 환자는 DB 가 비었을 때만 시드에서 들어가므로, 이미 띄운 DB 에 시드에만 있는 환자가 있을 수 있다
 * </ul>
 */
@Service
public class NursingRecordSeeder implements ApplicationRunner {

  /** 시드 기록의 출처. NightinGALE 이 보낸 기록({@code NIGHTINGALE})과 화면에서 구분된다 */
  public static final String SOURCE = "EMR";

  private static final Logger log = LoggerFactory.getLogger(NursingRecordSeeder.class);

  private final NursingRecordSeed seed;
  private final NursingRecordRepository nursingRecordRepository;
  private final PatientRepository patientRepository;

  public NursingRecordSeeder(
      NursingRecordSeed seed,
      NursingRecordRepository nursingRecordRepository,
      PatientRepository patientRepository) {
    this.seed = seed;
    this.nursingRecordRepository = nursingRecordRepository;
    this.patientRepository = patientRepository;
  }

  @Override
  public void run(ApplicationArguments args) {
    int added = seedMissing();
    if (added > 0) {
      log.info("Seeded {} nursing records", added);
    }
  }

  /**
   * 아직 없는 시드 기록을 넣는다. 시각은 지금 기준으로 계산한다.
   *
   * @return 새로 넣은 건수
   */
  public int seedMissing() {
    Instant now = Instant.now();
    List<Entry> entries =
        seed.read().stream()
            .sorted(Comparator.comparing((Entry entry) -> entry.recordedAt(now)))
            .toList();
    int added = 0;
    for (Entry entry : entries) {
      if (patientRepository.findById(entry.emrPatientId()).isEmpty()) {
        log.warn(
            "Skipping nursing record seed {}: patient {} is not in the DB",
            entry.externalId(),
            entry.emrPatientId());
        continue;
      }
      Instant recordedAt = entry.recordedAt(now);
      boolean created =
          nursingRecordRepository
              .saveIfAbsent(
                  entry.externalId(),
                  recordId ->
                      new NursingRecord(
                          recordId,
                          entry.externalId(),
                          entry.emrPatientId(),
                          entry.authorStaffId(),
                          recordedAt,
                          entry.templateType(),
                          entry.fields(),
                          SOURCE,
                          // EMR 에 바로 쓴 기록이라 받은 시각이 간호 일시와 같다
                          recordedAt))
              .created();
      if (created) {
        added++;
      }
    }
    return added;
  }
}
