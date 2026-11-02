package com.ssafy.nightingale.mockemr.nursing.repository;

import com.ssafy.nightingale.mockemr.nursing.domain.NursingRecord;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.springframework.stereotype.Repository;

/** 받은 간호기록을 메모리에 둔다. 기록 ID 는 받은 순서대로 EMR-REC-0001 부터 붙인다. */
@Repository
public class InMemoryNursingRecordRepository implements NursingRecordRepository {

  private static final Comparator<NursingRecord> NEWEST_FIRST =
      Comparator.comparing(NursingRecord::recordedAt)
          .thenComparing(NursingRecord::recordId)
          .reversed();

  private final Map<String, NursingRecord> byExternalId = new ConcurrentHashMap<>();
  private int lastNumber;

  // 같은 externalId 가 동시에 와도 한 번만 저장되고 번호가 비지 않게 저장은 한 번에 하나씩 한다
  @Override
  public synchronized Saved saveIfAbsent(
      String externalId, Function<String, NursingRecord> create) {
    NursingRecord existing = byExternalId.get(externalId);
    if (existing != null) {
      return new Saved(existing, false);
    }
    lastNumber++;
    NursingRecord record = create.apply("EMR-REC-%04d".formatted(lastNumber));
    byExternalId.put(externalId, record);
    return new Saved(record, true);
  }

  @Override
  public List<NursingRecord> findByPatient(String emrPatientId) {
    return byExternalId.values().stream()
        .filter(record -> record.emrPatientId().equals(emrPatientId))
        .sorted(NEWEST_FIRST)
        .toList();
  }
}
