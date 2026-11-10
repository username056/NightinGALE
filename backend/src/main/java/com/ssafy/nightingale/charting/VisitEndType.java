package com.ssafy.nightingale.charting;

/** 방문이 끝난 방식. 앱이 아는 세부 사유(멀어짐 등)는 받지 않는다 */
public enum VisitEndType {
  /** 앱이 종료 API 를 불렀다(멀어짐·다른 환자로 이동·수동) */
  REQUESTED,
  /** 최대 방문 시간이 지나도 열려 있어 서버가 닫았다 */
  TIMEOUT
}
