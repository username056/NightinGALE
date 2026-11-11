package com.ssafy.nightingale.safety;

import java.util.UUID;

/**
 * 경보가 현장 확인에서 낙상 아님(NOT_FALL)으로 닫혔다. 확인 트랜잭션 안에서 동기로 발행한다
 *
 * <ul>
 *   <li>차팅이 받아 그 경보에 붙은 낙상 후속 기록(초안·접수)을 같은 트랜잭션에서 지운다(오경보는 경보 행만 남김)
 *   <li>받는 쪽이 실패하면 확인도 롤백된다. 경보만 닫히고 후속 초안이 남는 중간 상태가 없다
 *   <li>경보 → 차팅 의존을 만들지 않으려고 이벤트로 넘긴다
 * </ul>
 *
 * @param alertId 닫힌 경보
 * @param staffId 낙상 아님으로 확인한 간호사. 지운 음성 자산의 삭제자로 남는다
 */
public record AlertDismissedEvent(UUID alertId, String staffId) {}
