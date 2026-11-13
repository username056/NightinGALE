package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.TemplateCatalog;
import com.ssafy.nightingale.charting.TemplateCatalog.TemplateDefinition;
import com.ssafy.nightingale.charting.TemplateType;
import com.ssafy.nightingale.charting.dto.EmrNursingRecordResponse;
import com.ssafy.nightingale.emr.client.EmrNursingRecordReader;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrSavedNursingRecord;
import com.ssafy.nightingale.emr.client.EmrStaff;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.emr.service.EmrStaffService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 환자의 EMR 간호기록 목록(대시보드에서 환자를 눌러 보는 기록). EMR 을 어댑터({@link EmrNursingRecordReader})로 읽어, 우리 양식의 표시
 * 이름과 작성자 이름을 붙인다. 저장하지 않는다.
 *
 * <ul>
 *   <li>환자는 EMR 명단 캐시에서 먼저 찾는다(작성자 이름을 찾을 병동을 알기 위해). 없으면 404
 *   <li>작성자 이름은 환자 병동의 직원 명단(메모리)에서 찾는다. 없으면 null
 *   <li>우리 양식이 아닌 기록도 버리지 않는다. 양식 이름은 null, 칸 이름은 키 그대로
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class EmrNursingRecordQueryService {

  private final EmrPatientService emrPatientService;
  private final EmrStaffService emrStaffService;
  private final EmrNursingRecordReader emrNursingRecordReader;
  private final TemplateCatalog templateCatalog;

  /**
   * @return 간호 일시 최신순(EMR 이 준 순서)
   * @throws BusinessException 모르는 환자면 PATIENT_NOT_FOUND
   * @throws EmrUnavailableException EMR 이 응답하지 않을 때(명단 캐시에 없는 환자를 찾을 때 포함)
   */
  public List<EmrNursingRecordResponse> list(String emrPatientId) {
    EmrPatient patient =
        emrPatientService.find(emrPatientId).orElseThrow(EmrNursingRecordQueryService::notFound);
    List<EmrSavedNursingRecord> records =
        emrNursingRecordReader
            .listByPatient(emrPatientId)
            .orElseThrow(EmrNursingRecordQueryService::notFound);
    Map<String, String> authorNames = staffNames(patient.wardId());
    return records.stream().map(record -> toResponse(record, authorNames)).toList();
  }

  private EmrNursingRecordResponse toResponse(
      EmrSavedNursingRecord record, Map<String, String> authorNames) {
    Optional<TemplateDefinition> template = template(record.templateType());
    Map<String, String> labels = new HashMap<>();
    template.ifPresent(t -> t.fields().forEach(field -> labels.put(field.key(), field.label())));
    List<EmrNursingRecordResponse.Field> fields =
        record.fields().stream()
            .map(
                field ->
                    new EmrNursingRecordResponse.Field(
                        field.key(), labels.getOrDefault(field.key(), field.key()), field.value()))
            .toList();
    return new EmrNursingRecordResponse(
        record.recordId(),
        record.templateType(),
        template.map(TemplateDefinition::name).orElse(null),
        record.recordedAt(),
        record.authorStaffId(),
        authorNames.get(record.authorStaffId()),
        record.source(),
        fields);
  }

  /** 우리 양식이면 그 정의. EMR 이 다른 양식 이름을 주면 empty */
  private Optional<TemplateDefinition> template(String templateType) {
    return Arrays.stream(TemplateType.values())
        .filter(type -> type.name().equals(templateType))
        .findFirst()
        .map(templateCatalog::get);
  }

  /** 직원 ID → 이름. 병동을 모르면 빈 맵 */
  private Map<String, String> staffNames(String wardId) {
    Map<String, String> names = new HashMap<>();
    if (wardId != null) {
      for (EmrStaff staff : emrStaffService.listByWard(wardId)) {
        names.putIfAbsent(staff.staffId(), staff.name());
      }
    }
    return names;
  }

  private static BusinessException notFound() {
    return new BusinessException(ErrorCode.PATIENT_NOT_FOUND);
  }
}
