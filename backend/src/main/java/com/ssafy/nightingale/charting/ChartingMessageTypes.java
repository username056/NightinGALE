package com.ssafy.nightingale.charting;

/**
 * 차팅 실시간 메시지 종류({@code realtime.Envelope#type()}). 웹 {@code frontend/src/realtime/envelope.ts} 와
 * 이름·필드 일치
 */
public final class ChartingMessageTypes {

  /** 환자가 매칭된 초안 저장 완료. payload {@code {draftId, emrPatientId}} */
  public static final String DRAFT_READY = "charting.draft.ready";

  /** 환자 미정(REVIEW_REQUIRED) 초안 저장 완료. payload {@code {dictationId(=captureId), draftId}} */
  public static final String BINDING_NEEDED = "charting.binding.needed";

  /** 미처리 목록 내용이 바뀜. payload {@code {}} */
  public static final String PENDING_CHANGED = "pending.changed";

  /**
   * 녹음 처리 단계(웹 "처리 중" 표시용). payload {@code CaptureProgressMessage}. 끝은 기존
   * draft.ready·binding.needed 이고, 실패·말소리 없음은 stage 로 알린다. 저장하지 않아 놓치면 다시 보내지 않는다
   */
  public static final String CAPTURE_PROGRESS = "charting.capture.progress";

  /** 방문 시작·종료. payload {@code VisitPayload}(웹 {@code Visit}) */
  public static final String VISIT_CHANGED = "visit.changed";

  private ChartingMessageTypes() {}
}
