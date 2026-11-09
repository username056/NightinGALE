package com.ssafy.nightingale.emr.client;

import java.util.List;
import java.util.Optional;

/**
 * EMR 직원 계정 확인과 병동 직원 명단. 비밀번호는 EMR 만 알고 우리는 저장하지 않는다.
 *
 * <p>계정이 틀리면 empty. EMR 이 응답하지 않으면 {@code EMR_UNAVAILABLE} 로 던진다(로그인은 마지막 값으로 버틸 수 없다).
 */
public interface EmrStaffClient {

  Optional<EmrStaff> verify(String loginId, String password);

  /**
   * 병동 직원 명단. 직원 ID 순. 모르는 병동이면 빈 목록.
   *
   * @throws EmrUnavailableException EMR 이 응답하지 않을 때
   */
  List<EmrStaff> listByWard(String wardId);
}
