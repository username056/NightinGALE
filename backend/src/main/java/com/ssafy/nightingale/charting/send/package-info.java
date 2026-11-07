/**
 * 확정 초안 → EMR 간호기록 자동 전송(S15P31C101-332)
 *
 * <ul>
 *   <li>{@link com.ssafy.nightingale.charting.send.DraftSendListener}: 확정·다시 보내기 커밋 뒤 draftId 만
 *       worker 큐에 넣음. 요청 스레드에서 HTTP 를 부르지 않음
 *   <li>{@link com.ssafy.nightingale.charting.send.DraftSendWorker}: 크기 제한 큐. 넘치면 버리고 DB
 *       상태(CONFIRMED·SENDING·다시 보내기 대기 요청)로 회수에 맡김
 *   <li>{@link com.ssafy.nightingale.charting.send.DraftSender}: HTTP 직전 조건부 UPDATE 로 선점, 받은
 *       attempt 번호로 결과 반영(attempt fencing). 본문 생성 실패는 HTTP attempt 와 따로 상한·다음 시각 저장
 *   <li>{@link com.ssafy.nightingale.charting.send.DraftSendRecovery}: 남은 건을 찾아 큐에 넣기만 함. HTTP·선점은
 *       worker 몫
 *   <li>{@link com.ssafy.nightingale.charting.send.DraftResendService}: 간호사의 SEND_UNKNOWN 다시 보내기
 *       요청을 DB 에 남김. 같은 externalId 라 EMR 중복 없음
 *   <li>안전 불변식: SEND_FAILED(수동 복사 허용)는 모든 시도가 미저장 확실할 때만. 한 번이라도 저장 여부를 몰랐으면({@code
 *       send_uncertain}) SEND_UNKNOWN
 *   <li>선점·lease·재시도·회수 시각은 DB {@code now()} 기준. 예외: {@code confirmed_at} 은 확정 시 앱 시각({@code
 *       Instant.now()})으로 저장. 확정 후 lease 판정(CONFIRMED 회수)만 앱–DB 시계 차이만큼 어긋날 수 있음(같은 호스트라 무시)
 * </ul>
 */
package com.ssafy.nightingale.charting.send;
