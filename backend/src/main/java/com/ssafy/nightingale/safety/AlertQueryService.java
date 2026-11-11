package com.ssafy.nightingale.safety;

import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.safety.dto.AlertPageResponse;
import com.ssafy.nightingale.safety.dto.AlertSummaryResponse;
import com.ssafy.nightingale.safety.dto.SafetyEventPayload;
import com.ssafy.nightingale.ward.service.WardService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 로그인 간호사의 병동 범위 안에서 경보 이력을 조회한다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AlertQueryService {

  private static final int MAX_PAGE_SIZE = 100;
  private static final Sort LATEST_FIRST =
      Sort.by(Sort.Order.desc("occurredAt"), Sort.Order.desc("id"));

  private final AlertRepository alertRepository;
  private final WardService wardService;

  public AlertPageResponse find(
      String wardCode, String emrPatientId, int pageNumber, int pageSize) {
    validate(emrPatientId, pageNumber, pageSize);
    UUID wardId =
        wardService
            .idOf(wardCode)
            .orElseThrow(() -> new BusinessException(ErrorCode.WARD_NOT_FOUND));
    PageRequest pageable = PageRequest.of(pageNumber, pageSize, LATEST_FIRST);
    Page<Alert> result =
        emrPatientId == null
            ? alertRepository.findByWardId(wardId, pageable)
            : alertRepository.findByWardIdAndEmrPatientId(wardId, emrPatientId.trim(), pageable);
    return new AlertPageResponse(
        result.getContent().stream().map(AlertSummaryResponse::from).toList(),
        result.getNumber(),
        result.getSize(),
        result.getTotalElements(),
        result.getTotalPages());
  }

  /**
   * 병동의 끝나지 않은(OPEN·CONFIRMED) 경보. 최신순. 스냅샷(API-04)의 {@code openEvents} 에 쓰고, 항목은 실시간 {@code
   * safety.event.*} payload 와 같다
   *
   * @throws BusinessException 없는 병동이면 {@code WARD_NOT_FOUND}
   */
  public List<SafetyEventPayload> activeInWard(String wardCode) {
    UUID wardId =
        wardService
            .idOf(wardCode)
            .orElseThrow(() -> new BusinessException(ErrorCode.WARD_NOT_FOUND));
    return alertRepository
        .findByWardIdAndStatusInOrderByOccurredAtDescIdDesc(
            wardId, List.of(AlertStatus.OPEN, AlertStatus.CONFIRMED))
        .stream()
        .map(SafetyEventPayload::from)
        .toList();
  }

  /**
   * 병동의 현장 확인 전(OPEN) 경보. 최신순
   *
   * <p>앱에는 "낙상 맞음"이 없어 낙상 경보는 후속 기록을 확정할 때까지 OPEN 이다. 간호사가 도착한(arrivedAt) 낙상 경보는 대응 중이라 빼고, 그 구술은
   * 후속 기록 초안(draft_review)으로 따로 온다
   *
   * @throws BusinessException 없는 병동이면 {@code WARD_NOT_FOUND}
   */
  public List<OpenAlertSummary> openInWard(String wardCode) {
    UUID wardId =
        wardService
            .idOf(wardCode)
            .orElseThrow(() -> new BusinessException(ErrorCode.WARD_NOT_FOUND));
    return alertRepository
        .findByWardIdAndStatusOrderByOccurredAtDescIdDesc(wardId, AlertStatus.OPEN)
        .stream()
        .filter(alert -> !(AlertType.isFall(alert.getType()) && alert.getArrivedAt() != null))
        .map(
            alert ->
                new OpenAlertSummary(
                    alert.getId(),
                    SafetyEventPayload.kindOf(alert.getType()),
                    alert.getEmrPatientId(),
                    alert.getOccurredAt()))
        .toList();
  }

  private static void validate(String emrPatientId, int pageNumber, int pageSize) {
    if (emrPatientId != null && emrPatientId.isBlank()) {
      throw invalid(Map.of("emrPatientId", "빈 값일 수 없습니다."));
    }
    if (pageNumber < 0) {
      throw invalid(Map.of("page", "0 이상이어야 합니다."));
    }
    if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
      throw invalid(Map.of("size", "1 이상 100 이하여야 합니다."));
    }
  }

  private static BusinessException invalid(Map<String, Object> details) {
    return new BusinessException(ErrorCode.COMMON_INVALID_REQUEST, details);
  }
}
