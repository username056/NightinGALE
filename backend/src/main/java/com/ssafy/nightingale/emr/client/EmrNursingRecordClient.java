package com.ssafy.nightingale.emr.client;

/**
 * EMR 간호기록 저장(MEMR-05)
 *
 * <p>예외를 던지지 않고 결과를 {@link NursingRecordSendResult} 로 반환. 응답·예외를 "저장 확실성"과 "재시도 가능성"으로만 나눔. 초안 상태를
 * 어떻게 바꿀지는 부르는 쪽({@code charting.send.DraftSender})이 정함
 */
public interface EmrNursingRecordClient {

  NursingRecordSendResult send(EmrNursingRecord record);
}
