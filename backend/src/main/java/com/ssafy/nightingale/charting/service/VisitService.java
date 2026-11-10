package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.VisitEndType;
import com.ssafy.nightingale.charting.VisitProperties;
import com.ssafy.nightingale.charting.domain.Visit;
import com.ssafy.nightingale.charting.dto.VisitEndRequest;
import com.ssafy.nightingale.charting.dto.VisitEndResponse;
import com.ssafy.nightingale.charting.dto.VisitPayload;
import com.ssafy.nightingale.charting.dto.VisitStartRequest;
import com.ssafy.nightingale.charting.dto.VisitStartResponse;
import com.ssafy.nightingale.charting.repository.VisitRepository;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import com.ssafy.nightingale.safety.AlertService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 방문 시작·종료(VIS-01)와 경보 첫 도착 기록
 *
 * <ul>
 *   <li>같은 간호사가 여러 환자 방문을 동시에 열어 둘 수 있다(라운딩). 같은 환자는 열린 방문 하나라 다시 시작하면 그 방문을 돌려준다
 *   <li>시작하면 같은 트랜잭션에서 그 환자 경보에 첫 도착을 남기고, 방금 방문 기록 없이 확인한 경보에는 이 방문을 현장 확인 근거로 잇는다 ({@link
 *       AlertService#onVisitStarted})
 *   <li>태그에 연결된 환자가 없어도(미등록·미연결) 방문은 연다. 앱이 방문이 열려야 녹음하므로, 막으면 구술이 통째로 사라진다. 초안은 기존 흐름대로 환자 미정이 되어
 *       간호사가 지정한다. 이 방문은 도착 기록·현장 확인·{@code visit.changed}·lastVisits 에서 빠진다
 *   <li>최대 방문 시간이 지나도 열려 있으면 {@link #closeExpired} 가 TIMEOUT 으로 닫는다
 *   <li>시작·종료는 커밋 뒤 방문 간호사 병동으로 {@code visit.changed}
 * </ul>
 */
@Slf4j
@Service
public class VisitService {

  private final VisitRepository visitRepository;
  private final DeviceService deviceService;
  private final PatientLinkService patientLinkService;
  private final AlertService alertService;
  private final ApplicationEventPublisher eventPublisher;
  private final VisitProperties props;
  private final TransactionTemplate transaction;

  public VisitService(
      VisitRepository visitRepository,
      DeviceService deviceService,
      PatientLinkService patientLinkService,
      AlertService alertService,
      ApplicationEventPublisher eventPublisher,
      VisitProperties props,
      PlatformTransactionManager transactionManager) {
    this.visitRepository = visitRepository;
    this.deviceService = deviceService;
    this.patientLinkService = patientLinkService;
    this.alertService = alertService;
    this.eventPublisher = eventPublisher;
    this.props = props;
    this.transaction = new TransactionTemplate(transactionManager);
  }

  /**
   * 방문 시작. 같은 간호사·환자(환자를 모르면 같은 태그)의 열린 방문이 있으면 새로 만들지 않고 그 방문을 돌려준다(재전송·동시 요청). 태그에 연결된 환자가 없으면
   * 응답의 patientId 는 null 이다.
   */
  public VisitStartResponse start(NurseRef nurse, VisitStartRequest request) {
    String patientId = patientOf(request.tagId());
    try {
      return transaction.execute(status -> startInTransaction(nurse, request, patientId));
    } catch (DataIntegrityViolationException e) {
      // 같은 간호사·환자 동시 시작. 먼저 커밋한 방문을 돌려준다
      Visit open = transaction.execute(status -> findOpen(nurse, request, patientId));
      if (open == null) {
        throw e;
      }
      return new VisitStartResponse(open.getId(), patientId);
    }
  }

  private VisitStartResponse startInTransaction(
      NurseRef nurse, VisitStartRequest request, String patientId) {
    Visit open = findOpen(nurse, request, patientId);
    if (open != null) {
      return new VisitStartResponse(open.getId(), patientId);
    }
    Visit visit =
        visitRepository.saveAndFlush(
            Visit.start(
                nurse.staffId(),
                nurse.name(),
                nurse.wardId(),
                request.tagId(),
                patientId,
                request.startedAt(),
                request.source()));
    if (patientId != null) {
      alertService.onVisitStarted(patientId, nurse.staffId(), visit.getId());
    }
    publish(visit);
    return new VisitStartResponse(visit.getId(), patientId);
  }

  /**
   * 방문 종료. 이미 끝난 방문이면 그대로 돌려준다(재전송).
   *
   * @throws BusinessException 없는 방문이면 {@code VISIT_NOT_FOUND}, 다른 간호사의 방문이면 {@code VISIT_NOT_OWNED}
   */
  @Transactional
  public VisitEndResponse end(NurseRef nurse, UUID visitId, VisitEndRequest request) {
    Visit visit =
        visitRepository
            .lockById(visitId)
            .orElseThrow(() -> new BusinessException(ErrorCode.VISIT_NOT_FOUND));
    if (!visit.getStaffId().equals(nurse.staffId())) {
      throw new BusinessException(ErrorCode.VISIT_NOT_OWNED);
    }
    if (visit.end(request.endedAt(), VisitEndType.REQUESTED)) {
      publish(visit);
    }
    return new VisitEndResponse(visit.getId(), visit.durationSec());
  }

  /**
   * 최대 방문 시간이 지나도 열려 있는 방문을 TIMEOUT 으로 닫는다. 종료 시각은 시작 + 최대 방문 시간.
   *
   * @return 닫은 방문 수
   */
  @Transactional
  public int closeExpired(Instant now) {
    List<Visit> expired = visitRepository.lockOpenStartedBefore(now.minus(props.maxDuration()));
    for (Visit visit : expired) {
      visit.end(visit.getStartedAt().plus(props.maxDuration()), VisitEndType.TIMEOUT);
      publish(visit);
    }
    if (!expired.isEmpty()) {
      log.info("visits closed by timeout count={}", expired.size());
    }
    return expired.size();
  }

  /** 병동 환자별 마지막 방문. 스냅샷(API-04) {@code lastVisits} */
  @Transactional(readOnly = true)
  public List<VisitPayload> lastVisitsInWard(String wardId) {
    return visitRepository.findLastPerPatientInWard(wardId).stream()
        .map(VisitPayload::from)
        .toList();
  }

  private Visit findOpen(NurseRef nurse, VisitStartRequest request, String patientId) {
    return (patientId == null
            ? visitRepository.findOpenUnlinked(nurse.staffId(), request.tagId())
            : visitRepository.findOpen(nurse.staffId(), patientId))
        .orElse(null);
  }

  /** 태그에 지금 연결된 환자. 미등록·미연결 태그면 null(방문은 환자 없이 연다) */
  private String patientOf(String tagId) {
    String patientId = patientLinkService.resolveTag(tagId).orElse(null);
    if (patientId == null) {
      log.info(
          "visit without patient tag={} registered={}",
          tagId,
          deviceService.findByCode(tagId).isPresent());
    }
    return patientId;
  }

  /** 환자를 모르는 방문은 웹·앱 방문 목록(환자별)에 넣을 곳이 없어 알리지 않는다 */
  private void publish(Visit visit) {
    if (visit.getEmrPatientId() == null) {
      return;
    }
    eventPublisher.publishEvent(new VisitChangedEvent(visit.getWardId(), VisitPayload.from(visit)));
  }
}
