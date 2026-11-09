package com.ssafy.nightingale.task.service;

import com.ssafy.nightingale.charting.dto.DraftReviewResponse.PatientCandidateView;
import com.ssafy.nightingale.charting.service.DraftPendingReader;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.safety.AlertQueryService;
import com.ssafy.nightingale.task.dto.PendingItemResponse;
import com.ssafy.nightingale.task.dto.PendingItemResponse.BindingCandidate;
import com.ssafy.nightingale.task.dto.PendingListResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 병동 미처리 목록(S15P31C101-593). 경보·차팅 서비스에서 모아 웹 모양으로
 *
 * <ul>
 *   <li>확인 전 경보: 경보 병동 기준
 *   <li>환자 미정 초안: 접수 간호사 병동 기준
 *   <li>검토 대기: 지정 환자가 그 병동 EMR 입원 명단에 있거나, 그 병동 간호사가 접수한 초안(접수 병동에도 {@code charting.draft.ready} 가
 *       가므로 받은 병동 목록에서 찾을 수 있게)
 *   <li>복사 필요: 지정 환자가 그 병동 EMR 입원 명단에 있는 초안
 *   <li>명단을 한 번도 못 읽은 병동이면 {@code EMR_UNAVAILABLE}(503). 읽은 적 있으면 마지막 명단으로
 *   <li>실시간 알림({@code charting.*}·경보)·재연결 뒤 웹이 다시 부르는 복구 경로
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class PendingService {

  private final AlertQueryService alertQueryService;
  private final DraftPendingReader draftPendingReader;
  private final EmrPatientService emrPatientService;

  public PendingListResponse find(String wardCode) {
    List<PendingItemResponse> items = new ArrayList<>();
    alertQueryService
        .openInWard(wardCode)
        .forEach(
            alert ->
                items.add(
                    PendingItemResponse.UnconfirmedEvent.of(
                        alert.alertId(), alert.kind(), alert.emrPatientId(), alert.occurredAt())));
    draftPendingReader
        .bindingNeeded(wardCode)
        .forEach(
            draft ->
                items.add(
                    PendingItemResponse.BindingNeeded.of(
                        draft.captureId(),
                        draft.textPreview(),
                        draft.staffId(),
                        candidates(draft.candidates()),
                        draft.createdAt())));
    Set<String> patientIds =
        emrPatientService.listAdmitted(wardCode).stream()
            .map(EmrPatient::emrPatientId)
            .collect(Collectors.toSet());
    draftPendingReader
        .reviewWaiting(wardCode, patientIds)
        .forEach(
            draft ->
                items.add(
                    PendingItemResponse.DraftReview.of(
                        draft.draftId(),
                        draft.emrPatientId(),
                        draft.staffId(),
                        draft.createdAt())));
    draftPendingReader
        .copyNeeded(patientIds)
        .forEach(
            draft ->
                items.add(
                    PendingItemResponse.UncopiedRecord.of(
                        draft.draftId(),
                        draft.emrPatientId(),
                        draft.staffId(),
                        draft.confirmedAt())));
    return new PendingListResponse(items);
  }

  /** 환자가 정해진 후보만(미등록·연결 없는 태그는 고를 수 없어 뺌) */
  private static List<BindingCandidate> candidates(List<PatientCandidateView> views) {
    return views.stream()
        .filter(view -> view.patientId() != null)
        .map(
            view ->
                new BindingCandidate(
                    view.patientId(),
                    view.displayName(),
                    view.roomName(),
                    view.bedNo() == null ? null : String.valueOf(view.bedNo())))
        .toList();
  }
}
