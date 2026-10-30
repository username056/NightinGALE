package com.ssafy.nightingale.safety;

import java.util.Map;
import java.util.UUID;

/**
 * 경보 생성 입구. 낙상 백엔드와 백엔드 1(패턴 변화)이 같은 서버 안에서 직접 부른다(HTTP 아님).
 *
 * <p>구현(저장·eventId 중복 판정·실시간 알림)은 ERD 확정 후 별도 이슈에서 한다.
 */
public interface AlertService {

  /** 경보를 만든다. 같은 eventId 가 이미 있으면 새로 만들지 않고 기존 경보를 돌려준다. 생성 직후 상태는 OPEN. */
  CreatedAlert createAlert(AlertCreateCommand command);

  /**
   * 열린 경보의 payload 를 통째로 바꾼다. 낙상 반복 경보 묶기(ERD FL-12)용이다. 묶는 계산(최고 점수, 횟수 증가 등)은 부르는 쪽이 끝내고 결과를 넘긴다.
   */
  void updatePayload(UUID alertId, Map<String, Object> payload);
}
