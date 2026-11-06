package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.AudioAssetStatus;
import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.FieldSource;
import com.ssafy.nightingale.charting.PatientMatchMethod;
import com.ssafy.nightingale.charting.PatientMatchStatus;
import com.ssafy.nightingale.charting.TemplateCatalog;
import com.ssafy.nightingale.charting.TemplateCatalog.FieldDefinition;
import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.domain.CaptureCandidateTag;
import com.ssafy.nightingale.charting.domain.Draft;
import com.ssafy.nightingale.charting.domain.DraftField;
import com.ssafy.nightingale.charting.domain.DraftFieldEvidence;
import com.ssafy.nightingale.charting.domain.Utterance;
import com.ssafy.nightingale.charting.dto.DraftFieldsUpdateRequest;
import com.ssafy.nightingale.charting.dto.DraftPatientAssignRequest;
import com.ssafy.nightingale.charting.dto.DraftReviewResponse;
import com.ssafy.nightingale.charting.dto.DraftReviewResponse.AudioView;
import com.ssafy.nightingale.charting.dto.DraftReviewResponse.FieldEvidenceView;
import com.ssafy.nightingale.charting.dto.DraftReviewResponse.FieldView;
import com.ssafy.nightingale.charting.dto.DraftReviewResponse.PatientCandidateView;
import com.ssafy.nightingale.charting.dto.DraftReviewResponse.PatientMatchView;
import com.ssafy.nightingale.charting.dto.DraftReviewResponse.UtteranceView;
import com.ssafy.nightingale.charting.dto.DraftUpdateResponse;
import com.ssafy.nightingale.charting.repository.AudioAssetRepository;
import com.ssafy.nightingale.charting.repository.CaptureCandidateTagRepository;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.charting.repository.DraftFieldEvidenceRepository;
import com.ssafy.nightingale.charting.repository.DraftFieldRepository;
import com.ssafy.nightingale.charting.repository.DraftRepository;
import com.ssafy.nightingale.charting.repository.UtteranceRepository;
import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 차팅 초안 조회와 확정 전 환자·필드 수정
 *
 * <ul>
 *   <li>권한: NURSE 전체(작성자 제한 없음). 웹 공용 PC 로그인으로 다른 간호사 초안도 검토
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DraftService {

  private static final String MANUAL_MATCH_REASON = "간호사 직접 지정";

  private final DraftRepository draftRepository;
  private final CaptureRepository captureRepository;
  private final AudioAssetRepository audioAssetRepository;
  private final UtteranceRepository utteranceRepository;
  private final CaptureCandidateTagRepository candidateTagRepository;
  private final DraftFieldRepository draftFieldRepository;
  private final DraftFieldEvidenceRepository evidenceRepository;
  private final DeviceService deviceService;
  private final PatientLinkService patientLinkService;
  private final EmrPatientService emrPatientService;
  private final TemplateCatalog templateCatalog;
  private final PatientNameChecker patientNameChecker;
  private final DraftCopyTextFormatter copyTextFormatter;

  /**
   * 초안 검토 조회
   *
   * <ul>
   *   <li>트랜잭션 없음: 후보 EMR 조회 동안 DB 커넥션 미점유(open-in-view 꺼짐 → 조회마다 짧은 트랜잭션)
   *   <li>초안을 가장 먼저 읽음: 도중에 PATCH 가 커밋돼도 응답 version 이 필드보다 앞서지 않아 다음 PATCH 는 409
   * </ul>
   */
  public DraftReviewResponse review(UUID draftId) {
    DraftContext context = load(draftId);
    Draft draft = context.draft();
    Capture capture = context.capture();
    List<DraftField> storedFields = draftFieldRepository.findByDraftId(draftId);
    Map<UUID, List<DraftFieldEvidence>> evidence = evidenceByField(storedFields);
    List<FieldView> fieldViews = fields(draftId, capture, storedFields, evidence);

    return new DraftReviewResponse(
        draft.getId(),
        draft.getCaptureId(),
        draft.getVersion(),
        draft.getStatus(),
        capture.getTemplateType(),
        draft.getConfirmedAt(),
        draft.getConfirmedBy(),
        draft.getCopiedAt(),
        draft.getCopiedBy(),
        new PatientMatchView(
            draft.getPatientMatchStatus(),
            draft.getPatientMatchMethod(),
            draft.getEmrPatientId(),
            draft.getPatientMatchReason(),
            patientCandidates(capture)),
        audio(capture),
        utterances(capture.getId()),
        fieldViews,
        patientNameChecker.warnings(draft, fieldViews),
        copyTextFormatter.format(capture.getTemplateType(), draft.getStatus(), storedFields));
  }

  public DraftUpdateResponse assignPatient(UUID draftId, DraftPatientAssignRequest request) {
    DraftContext context = load(draftId);
    requireEditable(context.draft(), request.version());
    if (emrPatientService.find(request.patientId()).isEmpty()) {
      throw new BusinessException(ErrorCode.PATIENT_NOT_FOUND);
    }

    Instant now = Instant.now();
    int updated =
        draftRepository.assignPatientIfEditable(
            draftId,
            request.version(),
            request.patientId(),
            PatientMatchStatus.MATCHED,
            PatientMatchMethod.MANUAL,
            MANUAL_MATCH_REASON,
            DraftStatus.DRAFT,
            now);
    if (updated == 0) {
      throwWriteConflict(draftId, request.version());
    }
    return updateResponse(draftId);
  }

  @Transactional
  public DraftUpdateResponse updateFields(UUID draftId, DraftFieldsUpdateRequest request) {
    DraftContext context = load(draftId);
    requireEditable(context.draft(), request.version());
    validateFields(context.capture(), request.fields());

    int updated =
        draftRepository.bumpVersionIfEditable(
            draftId, request.version(), DraftStatus.DRAFT, Instant.now());
    if (updated == 0) {
      throwWriteConflict(draftId, request.version());
    }

    Map<String, DraftField> stored = new HashMap<>();
    for (DraftField field : draftFieldRepository.findByDraftId(draftId)) {
      stored.put(field.getFieldKey(), field);
    }
    List<DraftField> created = new ArrayList<>();
    for (DraftFieldsUpdateRequest.FieldValue change : request.fields()) {
      String value = normalized(change.value());
      DraftField field = stored.get(change.fieldKey());
      if (field == null) {
        if (value != null) {
          field = DraftField.empty(context.draft(), change.fieldKey());
          field.editByNurse(value);
          created.add(field);
        }
        continue;
      }
      if (Objects.equals(field.getValue(), value)) {
        continue;
      }
      if (value == null) {
        field.clear();
      } else {
        field.editByNurse(value);
      }
    }
    if (!created.isEmpty()) {
      draftFieldRepository.saveAll(created);
    }
    draftFieldRepository.flush();
    return updateResponse(draftId);
  }

  private DraftContext load(UUID draftId) {
    Draft draft =
        draftRepository
            .findById(draftId)
            .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_FOUND));
    Capture capture =
        captureRepository
            .findById(draft.getCaptureId())
            .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_FOUND));
    return new DraftContext(draft, capture);
  }

  private void requireEditable(Draft draft, int expectedVersion) {
    if (draft.getStatus() != DraftStatus.DRAFT) {
      throw new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_EDITABLE);
    }
    if (draft.getVersion() != expectedVersion) {
      throw versionConflict(expectedVersion, draft.getVersion());
    }
  }

  private void throwWriteConflict(UUID draftId, int expectedVersion) {
    DraftContext latest = load(draftId);
    if (latest.draft().getStatus() != DraftStatus.DRAFT) {
      throw new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_EDITABLE);
    }
    throw versionConflict(expectedVersion, latest.draft().getVersion());
  }

  private static BusinessException versionConflict(int expectedVersion, int currentVersion) {
    return new BusinessException(
        ErrorCode.CHARTING_DRAFT_VERSION_CONFLICT,
        Map.of("expectedVersion", expectedVersion, "currentVersion", currentVersion));
  }

  private void validateFields(Capture capture, List<DraftFieldsUpdateRequest.FieldValue> fields) {
    Set<String> seen = new HashSet<>();
    for (DraftFieldsUpdateRequest.FieldValue field : fields) {
      if (!seen.add(field.fieldKey())) {
        throw new BusinessException(
            ErrorCode.CHARTING_DRAFT_FIELD_DUPLICATED, Map.of("fieldKey", field.fieldKey()));
      }
      if (!templateCatalog.contains(capture.getTemplateType(), field.fieldKey())) {
        throw new BusinessException(
            ErrorCode.CHARTING_DRAFT_FIELD_UNKNOWN, Map.of("fieldKey", field.fieldKey()));
      }
    }
  }

  private DraftUpdateResponse updateResponse(UUID draftId) {
    Draft updated =
        draftRepository
            .findById(draftId)
            .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_FOUND));
    return new DraftUpdateResponse(
        updated.getId(), updated.getVersion(), updated.getStatus(), updated.getUpdatedAt());
  }

  private AudioView audio(Capture capture) {
    return audioAssetRepository
        .findById(capture.getAudioAssetId())
        .map(
            asset ->
                new AudioView(
                    asset.getId(),
                    asset.getStatus() == AudioAssetStatus.READY,
                    asset.getDurationMs()))
        .orElse(null);
  }

  private List<UtteranceView> utterances(UUID captureId) {
    return utteranceRepository.findByCaptureIdOrderBySequence(captureId).stream()
        .map(DraftService::utteranceView)
        .toList();
  }

  private static UtteranceView utteranceView(Utterance utterance) {
    return new UtteranceView(
        utterance.getId(),
        utterance.getSequence(),
        utterance.getSpeakerLabel(),
        utterance.getSpeaker(),
        utterance.getStartMs(),
        utterance.getEndMs(),
        utterance.getText(),
        utterance.getConfidence(),
        List.of());
  }

  private List<PatientCandidateView> patientCandidates(Capture capture) {
    List<PatientCandidateView> result = new ArrayList<>();
    Set<String> seenPatients = new HashSet<>();
    boolean emrAvailable = true;
    for (CaptureCandidateTag candidate :
        candidateTagRepository.findByCaptureIdOrderByCandidateOrder(capture.getId())) {
      Optional<Device> device = deviceService.findByCode(candidate.getTagId());
      if (device.isEmpty()) {
        result.add(unresolvedCandidate(candidate.getTagId()));
        continue;
      }
      if (!device.get().isPatientTag()) {
        // 간호사 폰·앵커 등 등록된 다른 장치: 환자 후보 아님 → 제외
        continue;
      }
      Optional<String> patientId =
          patientLinkService.patientAt(device.get().getId(), capture.getCapturedAt());
      if (patientId.isEmpty()) {
        result.add(unresolvedCandidate(candidate.getTagId()));
        continue;
      }
      if (!seenPatients.add(patientId.get())) {
        continue;
      }
      if (!emrAvailable) {
        result.add(candidateWithoutEmrDetails(candidate.getTagId(), patientId.get()));
        continue;
      }
      try {
        result.add(resolvedCandidate(candidate.getTagId(), patientId.get()));
      } catch (EmrUnavailableException ignored) {
        // EMR 장애 시 나머지 후보 조회 생략
        emrAvailable = false;
        result.add(candidateWithoutEmrDetails(candidate.getTagId(), patientId.get()));
      }
    }
    return result;
  }

  private PatientCandidateView resolvedCandidate(String tagId, String patientId) {
    Optional<EmrPatient> patient = emrPatientService.find(patientId);
    if (patient.isPresent()) {
      EmrPatient found = patient.get();
      return new PatientCandidateView(
          tagId, patientId, found.name(), found.roomName(), found.bedNo());
    }
    return candidateWithoutEmrDetails(tagId, patientId);
  }

  private static PatientCandidateView candidateWithoutEmrDetails(String tagId, String patientId) {
    return new PatientCandidateView(tagId, patientId, null, null, null);
  }

  private static PatientCandidateView unresolvedCandidate(String tagId) {
    return new PatientCandidateView(tagId, null, null, null, null);
  }

  private List<FieldView> fields(
      UUID draftId,
      Capture capture,
      List<DraftField> storedFields,
      Map<UUID, List<DraftFieldEvidence>> evidenceByField) {
    Map<String, DraftField> storedByKey = new LinkedHashMap<>();
    for (DraftField field : storedFields) {
      storedByKey.put(field.getFieldKey(), field);
    }
    Set<String> catalogKeys = new HashSet<>();
    for (FieldDefinition definition : templateCatalog.get(capture.getTemplateType()).fields()) {
      catalogKeys.add(definition.key());
    }
    for (String fieldKey : storedByKey.keySet()) {
      if (!catalogKeys.contains(fieldKey)) {
        log.warn(
            "Ignoring draft field outside template catalog: draftId={}, fieldKey={}",
            draftId,
            fieldKey);
      }
    }
    List<FieldView> result = new ArrayList<>();
    for (FieldDefinition definition : templateCatalog.get(capture.getTemplateType()).fields()) {
      DraftField field = storedByKey.get(definition.key());
      result.add(fieldView(definition, field, evidenceByField));
    }
    return result;
  }

  private static FieldView fieldView(
      FieldDefinition definition,
      DraftField field,
      Map<UUID, List<DraftFieldEvidence>> evidenceByField) {
    if (field == null) {
      return new FieldView(
          definition.key(), definition.label(), null, definition.required(), null, List.of());
    }
    List<FieldEvidenceView> evidence =
        field.getSource() == null || field.getSource() == FieldSource.NURSE_EDIT
            ? List.of()
            : evidenceByField.getOrDefault(field.getId(), List.of()).stream()
                .sorted(
                    java.util.Comparator.comparingLong(DraftFieldEvidence::getStartMs)
                        .thenComparingLong(DraftFieldEvidence::getEndMs))
                .map(
                    item ->
                        new FieldEvidenceView(
                            item.getUtteranceId(), item.getStartMs(), item.getEndMs()))
                .toList();
    return new FieldView(
        definition.key(),
        definition.label(),
        field.getValue(),
        definition.required(),
        field.getSource(),
        evidence);
  }

  private Map<UUID, List<DraftFieldEvidence>> evidenceByField(List<DraftField> fields) {
    List<UUID> ids = fields.stream().map(DraftField::getId).filter(Objects::nonNull).toList();
    if (ids.isEmpty()) {
      return Map.of();
    }
    Map<UUID, List<DraftFieldEvidence>> grouped = new HashMap<>();
    for (DraftFieldEvidence evidence : evidenceRepository.findByDraftFieldIdIn(ids)) {
      grouped
          .computeIfAbsent(evidence.getDraftFieldId(), ignored -> new ArrayList<>())
          .add(evidence);
    }
    return grouped;
  }

  private static String normalized(String value) {
    return value == null || value.isBlank() ? null : value;
  }

  private record DraftContext(Draft draft, Capture capture) {}
}
