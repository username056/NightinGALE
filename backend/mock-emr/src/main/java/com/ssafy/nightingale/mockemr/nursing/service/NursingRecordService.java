package com.ssafy.nightingale.mockemr.nursing.service;

import com.ssafy.nightingale.mockemr.common.error.ErrorCode;
import com.ssafy.nightingale.mockemr.common.error.MockEmrException;
import com.ssafy.nightingale.mockemr.nursing.domain.NursingRecord;
import com.ssafy.nightingale.mockemr.nursing.domain.RecordField;
import com.ssafy.nightingale.mockemr.nursing.dto.NursingRecordRequest;
import com.ssafy.nightingale.mockemr.nursing.dto.NursingRecordResponse;
import com.ssafy.nightingale.mockemr.nursing.repository.NursingRecordRepository;
import com.ssafy.nightingale.mockemr.nursing.repository.NursingRecordRepository.Saved;
import com.ssafy.nightingale.mockemr.patient.repository.PatientRepository;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;

/** 간호기록 받기(MEMR-05)와 환자별 목록(MEMR-06). 퇴원 환자의 기록도 받는다. */
@Service
public class NursingRecordService {

  private final NursingRecordRepository nursingRecordRepository;
  private final PatientRepository patientRepository;

  public NursingRecordService(
      NursingRecordRepository nursingRecordRepository, PatientRepository patientRepository) {
    this.nursingRecordRepository = nursingRecordRepository;
    this.patientRepository = patientRepository;
  }

  /**
   * 처음 받은 externalId 면 저장한다. 이미 받은 externalId 면 내용이 달라도 저장하지 않고 처음 기록을 돌려준다(재전송 안전). 다만 처음 기록과 환자가
   * 다르면 보내는 쪽이 번호를 잘못 붙인 것이라 409 로 거절한다.
   */
  public Saved save(NursingRecordRequest request) {
    requirePatient(request.emrPatientId());
    Instant now = Instant.now();
    List<RecordField> fields =
        request.fields().stream()
            .map(field -> new RecordField(field.key(), field.value()))
            .toList();
    Saved saved =
        nursingRecordRepository.saveIfAbsent(
            request.externalId(),
            recordId ->
                new NursingRecord(
                    recordId,
                    request.externalId(),
                    request.emrPatientId(),
                    request.authorStaffId(),
                    request.recordedAt(),
                    request.templateType(),
                    fields,
                    request.source(),
                    now));
    if (!saved.created() && !saved.record().emrPatientId().equals(request.emrPatientId())) {
      throw new MockEmrException(
          ErrorCode.EXTERNAL_ID_CONFLICT,
          "externalId " + request.externalId() + " 는 다른 환자의 기록에 이미 쓰였습니다.");
    }
    return saved;
  }

  public List<NursingRecordResponse> listByPatient(String emrPatientId) {
    requirePatient(emrPatientId);
    return nursingRecordRepository.findByPatient(emrPatientId).stream()
        .map(NursingRecordResponse::from)
        .toList();
  }

  private void requirePatient(String emrPatientId) {
    if (patientRepository.findById(emrPatientId).isEmpty()) {
      throw new MockEmrException(ErrorCode.PATIENT_NOT_FOUND, "환자를 찾을 수 없습니다: " + emrPatientId);
    }
  }
}
