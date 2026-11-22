package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.ChartingMessageTypes;
import com.ssafy.nightingale.charting.dto.CaptureProgressMessage;
import com.ssafy.nightingale.charting.repository.VisitRepository;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 녹음 처리 단계를 접수 간호사 병동으로 알린다({@code charting.capture.progress}). 웹은 방문 시작부터 이 단계로 "처리 중" 줄을 보여 준다.
 *
 * <ul>
 *   <li>방문 ID 가 없거나(시험 녹음) 병동을 모르면 보내지 않는다
 *   <li>환자 ID 는 방문에서 읽는다. 없으면 null
 *   <li>알림 실패는 로그만. 처리 결과에 영향 없음
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CaptureProgressNotifier {

  public static final String UPLOADED = "UPLOADED";
  public static final String TRANSCRIBING = "TRANSCRIBING";
  public static final String ASSIGNING = "ASSIGNING";
  public static final String DRAFTING = "DRAFTING";
  public static final String NO_SPEECH = "NO_SPEECH";
  public static final String FAILED = "FAILED";

  private final RealtimePublisher realtimePublisher;
  private final VisitRepository visitRepository;

  public void progress(String wardId, UUID visitId, String stage) {
    progress(wardId, visitId, stage, null, null);
  }

  public void progress(String wardId, UUID visitId, String stage, UUID captureId, String message) {
    if (visitId == null || wardId == null || wardId.isBlank()) {
      return;
    }
    try {
      String emrPatientId =
          visitRepository.findById(visitId).map(v -> v.getEmrPatientId()).orElse(null);
      realtimePublisher.broadcast(
          wardId,
          ChartingMessageTypes.CAPTURE_PROGRESS,
          new CaptureProgressMessage(
              visitId, emrPatientId, stage, captureId, message, Instant.now()));
    } catch (RuntimeException e) {
      log.warn("capture progress publish failed visitId={} stage={}", visitId, stage, e);
    }
  }
}
